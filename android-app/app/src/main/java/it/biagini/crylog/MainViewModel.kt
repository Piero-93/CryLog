/*
 * CryLog — self-hosted baby monitor
 * Copyright (C) 2026 Piero Biagini
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <https://www.gnu.org/licenses/>.
 *
 * Additional permission under GNU GPL version 3 section 7
 *
 * If you modify this Program, or any covered work, by linking or combining it
 * with Google Play Services and the Firebase SDKs (or modified versions of
 * those libraries), the licensors of this Program grant you additional
 * permission to convey the resulting work. See LICENSE-EXCEPTION.txt.
 */

package it.biagini.crylog

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import it.biagini.crylog.core.AlertSnooze
import it.biagini.crylog.core.ConnectionState
import it.biagini.crylog.core.UpdateState
import it.biagini.crylog.core.DetectionSettings
import it.biagini.crylog.core.HubMessage
import it.biagini.crylog.core.HubProtocol
import it.biagini.crylog.core.NurseryChoice
import it.biagini.crylog.core.NurseryInfo
import it.biagini.crylog.core.Role
import it.biagini.crylog.core.StreamRequest
import it.biagini.crylog.core.StreamTransport
import it.biagini.crylog.core.TransportState
import it.biagini.crylog.transport.WebRtcTransport
import it.biagini.crylog.hub.DeviceStore
import it.biagini.crylog.hub.HubClient
import it.biagini.crylog.nursery.BootReceiver
import it.biagini.crylog.nursery.NoiseMonitor
import it.biagini.crylog.nursery.NoiseMonitorService
import it.biagini.crylog.hub.AppUpdater
import it.biagini.crylog.hub.InstallOutcome
import it.biagini.crylog.hub.InstallResultReceiver
import it.biagini.crylog.parent.AlertNotifier
import it.biagini.crylog.parent.Alerter
import it.biagini.crylog.parent.ContinuousListening
import it.biagini.crylog.parent.ListenService
import it.biagini.crylog.parent.PushToken
import it.biagini.crylog.parent.RemoteVideo
import it.biagini.crylog.parent.SeenEvents
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.ZoneId
import it.biagini.crylog.parent.AlertState

sealed interface UiState {

    /**
     * Dove sta l'Hub e con quale codice presentarsi.
     *
     * Le due cose si chiedono insieme perché si leggono dalla stessa pagina:
     * chi sta configurando ha davanti l'indirizzo e il codice appena generato.
     */
    data class Connect(
        val hubUrl: String = "",
        val checking: Boolean = false,
        val error: String? = null,
    ) : UiState

    /**
     * La scelta del ruolo, che è anche il momento in cui il pairing parte.
     *
     * Il ruolo viene per ultimo perché il nome predefinito dipende da lui, e
     * perché così questa schermata è la stessa che si riapre per cambiarlo:
     * l'Hub accetta il ruolo nella richiesta di pairing, quindi basta mandargli
     * tutto insieme alla fine invece di deciderlo all'inizio.
     */
    data class ChoosingRole(
        val hubUrl: String,
        val code: String,
        val inProgress: Boolean = false,
        val error: String? = null,
    ) : UiState

    /** Cambio di ruolo su un dispositivo gia accoppiato: niente codice. */
    data class ChangingRole(
        val current: Role,
        val name: String,
        val inProgress: Boolean = false,
        val error: String? = null,
    ) : UiState

    data class Session(
        val role: Role,
        val deviceName: String,
        val connection: ConnectionState,
        val events: List<HubMessage> = emptyList(),
        /** Il Nursery Node attualmente in ascolto, se ce n'è uno. */
        val nurseryId: String? = null,
        val nurseryName: String? = null,
        /** Tutti i Nursery Node accoppiati: serve solo a poterne scegliere uno. */
        val nurseries: List<NurseryInfo> = emptyList(),
        /**
         * Quello scelto, che non è quello vivo: se è spento, [nurseryId] è
         * nullo ma la scelta resta questa. Tenerli separati è l'unico modo
         * perché il menu non evidenzi qualcosa che nessuno ha scelto.
         */
        val preferredNurseryId: String? = null,
        val stream: TransportState = TransportState.Idle,
        /** Le impostazioni di rilevamento annunciate da ciascun Nursery Node collegato. */
        val detections: Map<String, DetectionSettings> = emptyMap(),
    ) : UiState
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val store = DeviceStore(application)
    private val client = HubClient(viewModelScope)
    private val alerter = Alerter(application, viewModelScope)

    /**
     * Il trasporto vive nel ViewModel solo per il Parent Node: sul Nursery
     * appartiene al servizio, che deve poter rispondere anche con l'app chiusa.
     */
    /**
     * Il trasporto del Parent Node.
     *
     * Non e' piu' deciso una volta per tutte alla costruzione: da quando il
     * ruolo si puo' cambiare senza rifare il pairing, un `val` avrebbe lasciato
     * un Parent appena diventato tale senza trasporto, e l'ascolto a richiesta
     * avrebbe taciuto senza dire perche'.
     */
    private var transport: StreamTransport? = null

    /** Distingue le richieste di ascolto, per non far scadere quella sbagliata. */
    private var listenAttempt = 0

    /** La regola sta in [NurseryChoice]; qui si applica e si ricorda la scelta. */
    private fun adopt(nurseryId: String, nurseryName: String): Boolean {
        val preferred = store.preferredNurseryId
        val live = (_uiState.value as? UiState.Session)?.nurseryId != null

        if (!NurseryChoice.shouldAdopt(preferred, nurseryId, live)) {
            Log.i(TAG, "altro Nursery Node online, ignorato: $nurseryName")
            return false
        }

        if (preferred != null && preferred != nurseryId) {
            Log.i(TAG, "il Nursery Node preferito non c'è, passo a $nurseryName")
        }
        store.preferredNurseryId = nurseryId
        _uiState.update { current ->
            if (current !is UiState.Session) return@update current
            current.copy(preferredNurseryId = nurseryId)
        }
        return true
    }
    private var transportJob: Job? = null

    private fun rebuildTransport() {
        transportJob?.cancel()
        transportJob = null
        val previous = transport
        transport = null
        viewModelScope.launch { previous?.stop() }

        if (store.role != Role.PARENT) return

        val stream = WebRtcTransport(
            context = getApplication(),
            role = Role.PARENT,
            sendSignal = { peerId, payload -> client.send(HubProtocol.signal(peerId, payload)) },
            onRemoteVideo = { track -> RemoteVideo.set(track) },
        )
        transport = stream
        transportJob = viewModelScope.launch {
            stream.state.collect { streamState ->
                _uiState.update { current ->
                    if (current is UiState.Session) current.copy(stream = streamState) else current
                }
            }
        }
    }

    private val _uiState = MutableStateFlow<UiState>(initialState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    init {
        // Due sorgenti per la stessa schermata: la connessione propria quando
        // l'ascolto continuo e spento, quella del servizio quando e acceso.
        // L'Hub tiene una sessione sola per dispositivo, quindi non possono
        // essere aperte insieme.
        viewModelScope.launch {
            client.state.collect {
                Log.i(TAG, "Hub (UI): $it, continuo=${store.continuousListening}")
                if (!store.continuousListening) onConnection(it)
            }
        }
        viewModelScope.launch {
            ContinuousListening.connection.collect { if (store.continuousListening) onConnection(it) }
        }
        viewModelScope.launch {
            client.messages.collect {
                if (store.continuousListening) return@collect
                // Dopo il welcome e non all'apertura del socket: e' l'Hub a dire
                // che ruolo ha questo telefono, e il token serve solo al Parent.
                if (it is HubMessage.Welcome && it.role == Role.PARENT) {
                    PushToken.deliver(store, client)
                }
                onMessage(it, alerts = true)
            }
        }
        viewModelScope.launch {
            PushToken.renewed.collect { token ->
                if (!store.continuousListening && store.role == Role.PARENT &&
                    client.state.value is ConnectionState.Connected
                ) {
                    PushToken.send(client, token)
                }
            }
        }
        viewModelScope.launch {
            // Gli avvisi li ha gia dati il servizio: rifarli qui li sdoppierebbe
            // ogni volta che l'app e aperta.
            ContinuousListening.messages.collect {
                if (store.continuousListening) onMessage(it, alerts = false)
            }
        }

        if (store.isPaired && store.role == Role.PARENT) {
            // Con l'ascolto continuo acceso la connessione appartiene al
            // servizio: aprirne una seconda qui scollegherebbe proprio quella
            // che deve restare in piedi.
            if (!store.continuousListening) connect()
            rebuildTransport()
        }

        resumeIfInterrupted()
    }

    private fun onConnection(connection: ConnectionState) {
        _uiState.update { current ->
            if (current is UiState.Session) current.copy(connection = connection) else current
        }
        // Un token rifiutato non si risolve da solo: si torna al pairing.
        if (connection is ConnectionState.Failed && connection.unauthorized) resetPairing()

        if (connection is ConnectionState.Connected) {
            loadHistory()
        } else {
            // Persa la connessione non sappiamo più se qualcuno stia
            // sorvegliando: meglio nessuna informazione che una vecchia.
            AlertNotifier(getApplication()).clearWatching()
        }
    }

    private fun onMessage(message: HubMessage, alerts: Boolean) {
        handleAlert(message, alerts)

        // Uno stato, non un evento: aggiorna i cursori e non va in cronologia.
        if (message is HubMessage.Detection) {
            _uiState.update { current ->
                if (current !is UiState.Session) return@update current
                current.copy(detections = current.detections + (message.nurseryId to message.settings))
            }
            return
        }

        // Il signaling è traffico tecnico fra i due telefoni: non ha nulla da
        // dire a chi guarda la cronologia.
        if (message is HubMessage.Signal || message is HubMessage.SignalUndelivered) return

        _uiState.update { current ->
            if (current !is UiState.Session) return@update current
            current.copy(events = (listOf(message) + current.events).take(MAX_EVENTS))
        }
    }

    private fun initialState(): UiState = when {
        store.isPaired -> UiState.Session(
            role = store.role ?: Role.PARENT,
            deviceName = store.deviceName.orEmpty(),
            connection = ConnectionState.Disconnected,
        )
        else -> UiState.Connect(store.hubUrl.orEmpty())
    }

    /**
     * Indirizzo e codice raccolti: manca solo sapere che telefono e' questo.
     *
     * Il codice viene verificato prima di andare avanti — l'Hub lo controlla
     * senza consumarlo — cosi' un codice sbagliato si scopre qui, dove c'e' il
     * campo per correggerlo, invece che a scelta del ruolo gia' fatta.
     */
    fun submitConnection(hubUrl: String, code: String) {
        val url = hubUrl.trim().trimEnd('/')
        _uiState.value = UiState.Connect(url, checking = true)

        viewModelScope.launch {
            client.verifyCode(url, code.trim())
                .onSuccess { _uiState.value = UiState.ChoosingRole(url, code) }
                .onFailure { failure ->
                    _uiState.value = UiState.Connect(
                        url,
                        error = failure.message ?: "unreachable",
                    )
                }
        }
    }

    /** Torna a indirizzo e codice, per esempio perche' il codice era sbagliato. */
    fun backToConnect(error: String? = null) {
        val current = _uiState.value
        val url = when (current) {
            is UiState.ChoosingRole -> current.hubUrl
            else -> store.hubUrl.orEmpty()
        }
        _uiState.value = UiState.Connect(url, error = error)
    }



    fun pair(role: Role, name: String) {
        val current = _uiState.value as? UiState.ChoosingRole ?: return
        val hubUrl = current.hubUrl
        val code = current.code
        _uiState.value = current.copy(inProgress = true)

        viewModelScope.launch {
            client.pair(hubUrl.trim(), code.trim(), role, name.trim())
                .onSuccess { device ->
                    store.hubUrl = hubUrl.trim()
                    store.role = device.role
                    store.deviceId = device.deviceId
                    store.deviceToken = device.token
                    store.deviceName = device.name
                    // Il trasporto si costruisce qui, non solo all'avvio del
                    // ViewModel: un Parent appena accoppiato non passa da quel
                    // ramo, e senza questo "Ascolta" non aveva niente da avviare.
                    rebuildTransport()
                    _uiState.value = UiState.Session(
                        role = device.role,
                        deviceName = device.name,
                        connection = ConnectionState.Disconnected,
                    )
                    // Solo il Parent: la connessione del Nursery Node e' del suo
                    // servizio. Aprirne una anche qui dava all'Hub due socket
                    // dello stesso telefono, e con il monitoraggio fermo quello
                    // della UI lo teneva "online" per tutti i Parent Node.
                    if (device.role == Role.PARENT) connect()
                }
                .onFailure { failure ->
                    val reason = failure.message ?: "pairing fallito"
                    // Un codice sbagliato va corretto dove il codice si scrive:
                    // lasciare l'errore qui, su una schermata che il campo non
                    // ce l'ha, obbligherebbe a tornare indietro a indovinare.
                    if (reason in CODE_ERRORS) {
                        backToConnect(reason)
                    } else {
                        _uiState.value = UiState.ChoosingRole(hubUrl, code, error = reason)
                    }
                }
        }
    }

    // --- Nursery Node ---

    val noiseThresholdDb: Double get() = store.noiseThresholdDb
    val noiseMinDurationMs: Long get() = store.noiseMinDurationMs

    fun arm() {
        store.armed = true
        NoiseMonitorService.start(getApplication())
        BootReceiver.clearNotification(getApplication())
    }

    /**
     * Riprende il monitoraggio se risultava armato ma non sta girando.
     *
     * È il caso del telefono riavviato: il servizio non può ripartire da solo
     * da BOOT_COMPLETED, ma qui l'app è in primo piano e il permesso microfono
     * è già stato concesso, quindi la piattaforma lo consente.
     */
    fun resumeIfInterrupted() {
        // L'ascolto continuo puo essere sopravvissuto a un riavvio solo come
        // preferenza: il servizio no. Riaprire l'app e il momento in cui se ne
        // accorge qualcuno.
        if (store.role == Role.PARENT && store.continuousListening &&
            !ContinuousListening.active.value
        ) {
            Log.i(TAG, "ascolto continuo interrotto: riprendo")
            ListenService.start(getApplication())
        }

        if (store.role != Role.NURSERY) return
        if (!store.armed || NoiseMonitor.armed.value) return

        Log.i(TAG, "monitoraggio interrotto da un riavvio: riprendo")
        arm()
    }

    fun disarm() {
        store.armed = false
        NoiseMonitorService.stop(getApplication())
    }

    /**
     * Il rilevatore legge le soglie all'avvio, quindi cambiarle mentre il
     * monitoraggio è attivo richiede di farlo ripartire.
     */
    fun setThreshold(db: Double) {
        store.noiseThresholdDb = db
        restartIfArmed()
    }

    fun setMinDuration(ms: Long) {
        store.noiseMinDurationMs = ms
        restartIfArmed()
    }

    val noiseCooldownMs: Long get() = store.noiseCooldownMs

    fun setCooldown(ms: Long) {
        store.noiseCooldownMs = ms
        restartIfArmed()
    }

    /**
     * Applica le regolazioni al servizio, senza fermarlo.
     *
     * Prima si fermava e si riavviava, il che faceva cadere la connessione
     * all'Hub: per tutti i Parent Node il Nursery spariva e tornava, cioe' un
     * falso "nessuno sta sorvegliando" a ogni tocco sulla sensibilita'.
     */
    private fun restartIfArmed() {
        if (!store.armed) return
        NoiseMonitorService.reload(getApplication())
    }

    /**
     * Avvisi per gli eventi che arrivano dal WebSocket.
     *
     * Produce la stessa notifica del percorso push, di proposito: una
     * vibrazione senza nulla in tendina lascia chi è su un'altra schermata a
     * chiedersi perché il telefono si sia mosso. Quale dei due canali abbia
     * portato l'evento non deve fare differenza.
     */
    private fun handleAlert(message: HubMessage, alerts: Boolean = true) {
        val notifier = AlertNotifier(getApplication())

        when (message) {
            is HubMessage.Noise -> {
                if (!alerts) return
                // Prima di segnare l'evento come visto: la sospensione vale per
                // ogni percorso, e la push dello stesso evento non deve poterla
                // aggirare.
                if (store.alertsMuted) {
                    Log.d(TAG, "avviso sospeso, scartato")
                    return
                }
                if (!SeenEvents.markSeen(message.id)) return
                notifier.notifyNoise(message.id, untilDismissed = store.insistOnAlert)
                alerter.alert(
                    vibrate = store.vibrateOnAlert,
                    flash = store.flashOnAlert,
                    untilDismissed = store.insistOnAlert,
                )
            }

            is HubMessage.NurseryOffline -> {
                loadNurseries()
                // Riguarda un altro Nursery Node: non e' quello che ascoltiamo.
                if (!NurseryChoice.concerns(store.preferredNurseryId, message.nurseryId)) return

                // Prima di qualunque avviso: sapere chi c'e' non e' un avviso, e
                // con questo aggiornamento dopo la guardia la schermata ha
                // continuato a offrire "Ascolta" verso un Nursery Node sparito.
                _uiState.update { current ->
                    if (current !is UiState.Session) return@update current
                    // Sparito il Nursery, le sue impostazioni non si possono
                    // piu' cambiare: i cursori non devono restare li' a fingere.
                    val detections = current.detections - message.nurseryId
                    if (current.nurseryId != message.nurseryId) return@update current.copy(detections = detections)
                    current.copy(nurseryId = null, nurseryName = null, detections = detections)
                }

                if (!alerts) return
                notifier.clearWatching()
                if (!SeenEvents.markSeen("offline:${message.nurseryId}")) return
                if (message.reason == HubProtocol.REASON_STOPPED) {
                    notifier.notifyNurseryStopped()
                    return
                }
                notifier.notifyNurseryGone(message.reason)
                alerter.alert(vibrate = store.vibrateOnAlert, flash = store.flashOnAlert)
            }

            // Il Nursery Node è tornato: l'allarme non descrive più la realtà,
            // e al suo posto va lo stato di chi sorveglia.
            is HubMessage.NurseryOnline -> {
                // Il menu mostra chi e' collegato: senza rileggere qui, quelle
                // etichette resterebbero ferme all'ultima riconnessione.
                loadNurseries()
                if (!adopt(message.nurseryId, message.nurseryName)) return

                if (alerts) {
                    SeenEvents.forgetOffline(message.nurseryId)
                    notifier.clearNurseryGone()
                    notifier.notifyWatching(message.nurseryName, message.at)
                }
                _uiState.update { current ->
                    if (current !is UiState.Session) return@update current
                    current.copy(nurseryId = message.nurseryId, nurseryName = message.nurseryName)
                }
            }

            // Con l'ascolto continuo acceso il trasporto e del servizio: una
            // busta consegnata anche qui aprirebbe una seconda sessione.
            is HubMessage.Signal -> if (alerts) viewModelScope.launch {
                transport?.onSignal(message.from, message.payload)
            }

            is HubMessage.SignalUndelivered -> {
                Log.w(TAG, "signaling non consegnato: ${message.reason}")
                // Fermarsi e basta riportava allo stato iniziale senza una
                // parola, e sembrava che il tocco non fosse arrivato.
                val why = when (message.reason) {
                    "offline" -> "Il Nursery Node non è collegato"
                    "unknown_device" -> "Il Nursery Node non risulta più accoppiato"
                    else -> "Il Nursery Node non è raggiungibile"
                }
                viewModelScope.launch { transport?.fail(why) }
            }

            else -> Unit
        }
    }

    /**
     * Carica dall'Hub gli eventi già registrati.
     *
     * Gli eventi arrivati in tempo reale restano in cima: sono gli stessi, ma
     * la cronologia è ordinata e potrebbe non contenere ancora l'ultimo.
     */
    /**
     * L'elenco dei Nursery Node, per il menu che compare quando ce n'e' piu' di uno.
     *
     * Un fallimento non si racconta: senza elenco il menu non compare e resta
     * la regola di adozione, che e' il comportamento di sempre.
     */
    private fun loadNurseries() {
        val url = store.hubUrl ?: return
        val token = store.deviceToken ?: return

        viewModelScope.launch {
            client.nurseries(url, token).onSuccess { list ->
                _uiState.update { current ->
                    if (current !is UiState.Session) return@update current
                    current.copy(nurseries = list, preferredNurseryId = store.preferredNurseryId)
                }
            }
        }
    }

    /**
     * Sceglie quale Nursery Node ascoltare, quando ce n'e' piu' di uno.
     *
     * La regola di [NurseryChoice] impedisce che si cambi stanza da soli; questa
     * e' la strada per cambiarla apposta.
     */
    fun chooseNursery(id: String) {
        if (store.preferredNurseryId == id) return
        val chosen = (_uiState.value as? UiState.Session)?.nurseries?.find { it.id == id } ?: return

        store.preferredNurseryId = id
        viewModelScope.launch { transport?.stop() }

        _uiState.update { current ->
            if (current !is UiState.Session) return@update current
            current.copy(
                preferredNurseryId = id,
                nurseryId = if (chosen.online) chosen.id else null,
                nurseryName = if (chosen.online) chosen.name else null,
            )
        }

        // Il servizio dell'ascolto continuo conosce il suo Nursery Node dagli
        // annunci, e l'Hub li rimanda tutti a chi si ricollega: spegnerlo e
        // riaccenderlo e' il modo piu' semplice di fargli rileggere la scelta.
        if (store.continuousListening) {
            setContinuousListening(false)
            setContinuousListening(true)
        }
    }

    private fun loadHistory() {
        val url = store.hubUrl ?: return
        val token = store.deviceToken ?: return

        viewModelScope.launch {
            loadNurseries()
            client.recentEvents(url, token)
                .onSuccess { history ->
                    _uiState.update { current ->
                        if (current !is UiState.Session) return@update current
                        val liveIds = current.events.mapNotNull { (it as? HubMessage.Noise)?.id }.toSet()
                        current.copy(
                            events = (current.events + history.filter { it.id !in liveIds })
                                .take(MAX_EVENTS),
                        )
                    }
                }
                .onFailure { Log.w(TAG, "cronologia non caricata: ${it.message}") }
        }
    }

    // --- Ascolto dello stream (Parent Node) ---

    /**
     * Apre l'ascolto verso il Nursery Node.
     *
     * Lo stream parte solo su richiesta: finché nessuno ascolta, il Nursery non
     * spende nulla per trasmettere e continua soltanto a sorvegliare.
     */
    fun startListening(video: Boolean = false, talkBack: Boolean = false) {
        val session = _uiState.value as? UiState.Session ?: return
        val nurseryId = session.nurseryId ?: return

        // Ogni richiesta ha il suo numero: senza, il timeout di una sessione
        // abbandonata chiuderebbe quella aperta subito dopo.
        val attempt = ++listenAttempt

        viewModelScope.launch {
            val started = transport?.start(
                StreamRequest(peerId = nurseryId, video = video, talkBack = talkBack),
            )
            started?.onFailure {
                Log.e(TAG, "avvio stream fallito: ${it.message}")
                // Senza questo lo stato restava su Connecting e la schermata
                // girava all'infinito su una sessione che non era mai partita.
                transport?.fail("Non è stato possibile aprire la sessione")
                return@launch
            }

            // Il Nursery Node puo' essere collegato all'Hub e non rispondere
            // comunque: la richiesta arriva e l'offerta non torna. Senza un
            // limite lo spinner resta li' per sempre, che e' il silenzio
            // ambiguo che questo progetto esiste per evitare.
            delay(OFFER_TIMEOUT_MS)
            if (attempt == listenAttempt && transport?.state?.value is TransportState.Connecting) {
                transport?.fail("Il Nursery Node non ha risposto")
            }
        }
    }

    // --- Video (Nursery Node) ---

    val audioOnly: Boolean get() = store.audioOnly

    /**
     * Spegne il video per tutti.
     *
     * È il primo dei due interruttori: qualunque cosa chieda un Parent Node,
     * da qui non esce immagine. Il secondo è la scelta di ciascun Parent, che
     * può ricevere solo audio anche quando il video sarebbe disponibile.
     */
    fun setAudioOnly(enabled: Boolean) {
        store.audioOnly = enabled
    }

    /** Accende o spegne il microfono verso la cameretta. */
    fun setTalking(talking: Boolean) {
        viewModelScope.launch { transport?.setTalkBackEnabled(talking) }
    }

    fun stopListening() {
        viewModelScope.launch { transport?.stop() }
    }

    // --- Parent Node ---

    val vibrateOnAlert: Boolean get() = store.vibrateOnAlert
    val flashOnAlert: Boolean get() = store.flashOnAlert

    fun setVibrate(enabled: Boolean) { store.vibrateOnAlert = enabled }

    // --- Ascolto continuo (Parent Node) ---

    val continuousListening: Boolean get() = store.continuousListening

    /**
     * Accende o spegne l'ascolto continuo.
     *
     * Il passaggio non e solo un interruttore: cambia chi possiede la
     * connessione all'Hub. Acceso, e del servizio, che deve reggere con l'app
     * chiusa; spento, torna qui. L'Hub ne accetta una sola per dispositivo,
     * quindi la vecchia va chiusa prima di aprire la nuova.
     */
    fun setContinuousListening(enabled: Boolean) {
        if (store.continuousListening == enabled) return
        store.continuousListening = enabled
        val app = getApplication<Application>()

        if (enabled) {
            viewModelScope.launch { transport?.stop() }
            client.disconnect()
            ListenService.start(app)
        } else {
            ListenService.stop(app)
            if (store.isPaired && store.role == Role.PARENT) connect()
        }
    }

    fun setFlash(enabled: Boolean) { store.flashOnAlert = enabled }

    /**
     * Chiede al Nursery Node che si ascolta di regolare il rilevamento.
     *
     * Passa dalla connessione di chi la possiede: con l'ascolto continuo acceso
     * e' del servizio, e aprirne un'altra qui lo scollegherebbe.
     */
    fun configureDetection(settings: DetectionSettings) {
        val nurseryId = (_uiState.value as? UiState.Session)?.nurseryId ?: return
        val payload = HubProtocol.configure(nurseryId, settings)
        val sent = if (store.continuousListening) ContinuousListening.send(payload) else client.send(payload)
        if (!sent) Log.w(TAG, "regolazione del rilevamento non inviata: connessione chiusa")
    }

    val insistOnAlert: Boolean get() = store.insistOnAlert

    /**
     * Zittisce l'avviso in corso.
     *
     * Aprire l'app non basta piu' a scartare la notifica: toccarla la fa
     * sparire senza passare dall'intento di cancellazione, e l'avviso restava
     * a vibrare senza piu' niente che lo fermasse.
     */
    fun silenceAlert() {
        AlertState.dismiss()
        alerter.stop()
    }

    fun setInsist(enabled: Boolean) { store.insistOnAlert = enabled }

    private val _alertsMutedUntil = MutableStateFlow(store.alertsMutedUntil)

    /** Fino a quando gli avvisi di rumore sono sospesi (0 = mai). */
    val alertsMutedUntil: StateFlow<Long> = _alertsMutedUntil.asStateFlow()

    fun snoozeAlerts(option: AlertSnooze.Option) {
        val until = AlertSnooze.until(option, System.currentTimeMillis(), ZoneId.systemDefault())
        store.alertsMutedUntil = until
        _alertsMutedUntil.value = until
    }

    fun resumeAlerts() {
        store.alertsMutedUntil = 0L
        _alertsMutedUntil.value = 0L
    }

    /** Fa sentire al genitore com'è l'avviso, prima che serva davvero. */
    fun testAlert() = alerter.alert(vibrate = store.vibrateOnAlert, flash = store.flashOnAlert)

    // --- Aggiornamento dell'app ---

    private val updater = AppUpdater(application)
    private val _update = MutableStateFlow<UpdateState>(UpdateState.None)

    /** Se l'Hub offre una versione più nuova, e a che punto è l'installazione. */
    val update: StateFlow<UpdateState> = _update.asStateFlow()

    init {
        // Un'installazione riuscita termina il processo prima di poter pulire.
        updater.cleanup()

        viewModelScope.launch {
            InstallResultReceiver.outcomes.collect { outcome ->
                val release = when (val current = _update.value) {
                    is UpdateState.Installing -> current.release
                    is UpdateState.Failed -> current.release
                    else -> return@collect
                }
                updater.cleanup()
                _update.value = when (outcome) {
                    // L'utente ha cambiato idea: la card resta, non è un errore.
                    InstallOutcome.Cancelled -> release?.let { UpdateState.Available(it) } ?: UpdateState.None
                    is InstallOutcome.Failed -> UpdateState.Failed(release, outcome.message)
                }
            }
        }
    }

    /**
     * Chiede all'Hub se ha un APK più nuovo di questo.
     *
     * Parte all'apertura dell'app e non blocca nulla: un Hub che non risponde,
     * o che non porta nessun APK, non deve farsi notare. Non c'è un limite di
     * frequenza: è una richiesta di poche righe al proprio Hub, e un limite
     * nascondeva la card per minuti proprio dopo aver aggiornato l'Hub.
     */
    fun checkForUpdate() {
        val url = store.hubUrl ?: return
        val token = store.deviceToken ?: return
        if (!store.isPaired) return
        // Non si disturba un download o un'installazione in corso.
        if (_update.value !is UpdateState.None) return

        viewModelScope.launch {
            client.latestApp(url, token)
                .onSuccess { release ->
                    if (release != null && release.isNewerThan(updater.installedVersionCode) &&
                        _update.value is UpdateState.None
                    ) {
                        _update.value = UpdateState.Available(release)
                    }
                }
                .onFailure { Log.d(TAG, "controllo aggiornamenti: ${it.message}") }
        }
    }

    /** Scarica l'APK, lo controlla e lo consegna al sistema. */
    fun installUpdate() {
        val release = when (val current = _update.value) {
            is UpdateState.Available -> current.release
            is UpdateState.Failed -> current.release ?: return
            else -> return
        }
        val url = store.hubUrl ?: return
        val token = store.deviceToken ?: return

        if (!updater.canInstall()) {
            _update.value = UpdateState.Failed(
                release,
                "Per installare serve il permesso «Installa app sconosciute» per CryLog. " +
                    "Concedilo e tocca di nuovo.",
            )
            updater.openInstallPermissionSettings()
            return
        }

        viewModelScope.launch {
            _update.value = UpdateState.Downloading(release, 0)
            val file = updater.prepare()

            var lastPercent = 0
            val downloaded = client.downloadApp(url, token, file) { received ->
                val percent = (received * 100 / release.size).toInt().coerceIn(0, 100)
                if (percent != lastPercent) {
                    lastPercent = percent
                    _update.value = UpdateState.Downloading(release, percent)
                }
            }
            if (downloaded.isFailure) {
                updater.cleanup()
                _update.value = UpdateState.Failed(release, "Download non riuscito: ${downloaded.exceptionOrNull()?.message}.")
                return@launch
            }

            val problem = updater.verify(release)
            if (problem != null) {
                updater.cleanup()
                _update.value = UpdateState.Failed(release, problem)
                return@launch
            }

            _update.value = UpdateState.Installing(release)
            runCatching { updater.install() }.onFailure {
                Log.e(TAG, "installazione non avviata", it)
                updater.cleanup()
                _update.value = UpdateState.Failed(release, "Non riesco ad avviare l'installazione: ${it.message}.")
            }
        }
    }

    fun connect() {
        val url = store.hubUrl ?: return
        val token = store.deviceToken ?: return
        client.connect(url, token)
    }

    fun disconnect() = client.disconnect()

    fun resetPairing() {
        stopEverything()
        store.clearPairing()
        _uiState.value = UiState.Connect(store.hubUrl.orEmpty(), error = "unauthorized")
    }

    /**
     * Scollega davvero: il token viene buttato e servira un codice nuovo.
     *
     * L'indirizzo dell'Hub resta: e' una proprieta dell'impianto, non del
     * dispositivo che ci sta attaccato.
     */
    fun unpair() {
        stopEverything()
        store.clearPairing()
        store.role = null
        _uiState.value = UiState.Connect(store.hubUrl.orEmpty())
    }

    /** Torna alla sessione lasciando il ruolo com era. */
    fun cancelRoleChange() {
        _uiState.value = UiState.Session(
            role = store.role ?: Role.PARENT,
            deviceName = store.deviceName.orEmpty(),
            connection = client.state.value,
        )
    }

    /** Apre la schermata di cambio ruolo, che non richiede un nuovo codice. */
    fun changeRole() {
        val role = store.role ?: return
        _uiState.value = UiState.ChangingRole(role, store.deviceName.orEmpty())
    }

    /**
     * Cambia ruolo su un dispositivo gia accoppiato.
     *
     * Prima si ferma tutto: il servizio del Nursery e l'ascolto continuo
     * appartengono a un ruolo che sta per non esistere piu, e lasciarli vivi
     * significherebbe un microfono acceso per conto di nessuno.
     */
    fun applyRoleChange(role: Role, name: String) {
        val url = store.hubUrl ?: return
        val token = store.deviceToken ?: return
        _uiState.value = UiState.ChangingRole(role, name, inProgress = true)

        viewModelScope.launch {
            // Un Nursery Node che sorveglia si ferma prima, e per bene: se fosse
            // l'Hub a cambiare il ruolo, chiuderebbe di colpo la sua connessione e
            // i Parent Node riceverebbero l'allarme di Nursery sparito invece
            // dell'avviso calmo di un monitoraggio fermato a mano.
            val wasArmed = store.role == Role.NURSERY && store.armed
            if (wasArmed) {
                disarm()
                delay(STOP_ANNOUNCE_MS)
            }

            client.changeRole(url, token, role, name)
                .onSuccess {
                    stopEverything()
                    store.role = role
                    store.deviceName = name
                    rebuildTransport()
                    _uiState.value = UiState.Session(
                        role = role,
                        deviceName = name,
                        connection = ConnectionState.Disconnected,
                    )
                    if (role == Role.PARENT) connect()
                }
                .onFailure { failure ->
                    Log.e(TAG, "cambio ruolo fallito: ${failure.message}")
                    // Il ruolo non è cambiato, quindi la sorveglianza deve
                    // continuare: lasciarla ferma per un errore di rete
                    // sarebbe una cameretta senza nessuno in ascolto.
                    if (wasArmed) arm()
                    _uiState.value = UiState.ChangingRole(
                        role,
                        name,
                        error = failure.message ?: "unknown",
                    )
                }
        }
    }

    /**
     * Il servizio sopravvive alla UI per costruzione, quindi va fermato
     * esplicitamente: senza questo resterebbe ad ascoltare con il microfono
     * acceso per un dispositivo che l'app considera ormai scollegato.
     */
    private fun stopEverything() {
        disarm()
        setContinuousListening(false)
        client.disconnect()
    }

    override fun onCleared() {
        // In modo bloccante: viewModelScope è già cancellato, e una coroutine
        // lanciata qui non partirebbe mai. Lo Stop deve uscire prima che la
        // connessione all'Hub si chiuda, o il Nursery Node resterebbe a
        // trasmettere verso un Parent Node che non c'è più.
        //
        // Solo se c'è qualcosa da fermare: stop() azzera StreamLevel e
        // DetectorLevel, che sono globali e li legge anche ListenService.
        if (transport?.state?.value !is TransportState.Idle) runBlocking { transport?.stop() }
        client.disconnect()
        super.onCleared()
    }

    private companion object {
        /** Errori dell'Hub che riguardano il codice, non il ruolo. */
        val CODE_ERRORS = setOf("unknown_code", "already_used", "expired", "invalid_code_format")

        const val MAX_EVENTS = 50

        /** Il tempo perche' la chiusura "fermato a mano" arrivi all'Hub prima del cambio di ruolo. */
        const val STOP_ANNOUNCE_MS = 1_500L

        /**
         * Quanto si aspetta l'offerta prima di dire che non arrivera'.
         *
         * Lo stesso valore che `ListenService` usa per l'ascolto continuo: e'
         * il tempo oltre il quale una sessione che non si e' aperta non si
         * aprira' piu'.
         */
        const val OFFER_TIMEOUT_MS = 20_000L
        const val TAG = "CryLogViewModel"
    }
}
