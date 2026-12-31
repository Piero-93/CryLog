package it.biagini.crylog.transport

import android.content.Context
import android.util.Log
import it.biagini.crylog.core.Role
import it.biagini.crylog.core.StreamRequest
import it.biagini.crylog.core.StreamTransport
import it.biagini.crylog.core.TransportState
import it.biagini.crylog.parent.DetectorLevel
import it.biagini.crylog.parent.StreamLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONException
import org.json.JSONObject
import java.nio.ByteBuffer
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.AudioTrackSink
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoTrack

/**
 * Trasporto WebRTC fra un Nursery Node e i Parent Node che lo ascoltano.
 *
 * Chi ha il media fa l'offerta: il Nursery Node. Il Parent chiede e risponde.
 * L'alternativa — Parent che offre — costringerebbe a rinegoziare ogni volta
 * che cambia cosa il Nursery può dare.
 *
 * **Un Nursery serve più ascoltatori insieme.** WebRTC non sa mandare lo stesso
 * flusso a più destinatari da una connessione sola: serve una `PeerConnection`
 * per ascoltatore, ognuna con la sua negoziazione e i suoi candidati. Il
 * microfono e la fotocamera però restano uno solo, condivisi da tutte: la
 * fotocamera non si apre due volte, e aprire due volte il microfono sarebbe
 * comunque uno spreco visto che il suono è lo stesso.
 *
 * Il costo è la banda in salita del telefono in cameretta, che si moltiplica
 * per il numero di ascoltatori: oltre [MAX_LISTENERS] non se ne accettano
 * altri, perché un video a scatti per quattro è peggio di un video pulito per
 * tre e un rifiuto onesto al quarto.
 *
 * Nessun server ICE configurato: i telefoni si vedono sulla tailnet, quindi i
 * candidati locali bastano. Perché quelli della tailnet compaiano davvero serve
 * però la configurazione in [WebRtcFactory].
 */
class WebRtcTransport(
    private val context: Context,
    private val role: Role,
    private val sendSignal: (peerId: String, payload: String) -> Unit,
    private val onRemoteAudio: (AudioTrack?) -> Unit = {},
    private val onRemoteVideo: (VideoTrack?) -> Unit = {},
    /** Interruttore globale del Nursery Node: se chiuso non si offre video. */
    private val audioOnly: () -> Boolean = { false },
    /** Avvisa quando la fotocamera si apre o si chiude, per il tipo del servizio. */
    private val onCameraInUse: (Boolean) -> Unit = {},
    /** Avvisa il Nursery Node che qualcuno sta parlando. */
    private val onTalkBack: (Boolean) -> Unit = {},
    /** Quanti Parent Node stanno ascoltando in questo momento. */
    private val onListeners: (Int) -> Unit = {},
) : StreamTransport {

    private val camera = CameraSource(context)

    private val _state = MutableStateFlow<TransportState>(TransportState.Idle)
    override val state: StateFlow<TransportState> = _state.asStateFlow()

    /**
     * Una sessione verso un capo, con tutto quello che le appartiene.
     *
     * I candidati stanno qui e non in un campo unico: arrivano intrecciati da
     * ascoltatori diversi, e applicare quelli di uno alla connessione di un
     * altro darebbe un guasto difficilissimo da leggere.
     */
    private class Listener(val id: String) {
        @Volatile var connection: PeerConnection? = null

        /**
         * I candidati arrivati prima della descrizione remota.
         *
         * WebRTC li rifiuta se applicati troppo presto, e l'ordine di arrivo
         * non è garantito: vanno tenuti da parte e versati dopo.
         */
        val pending = mutableListOf<IceCandidate>()

        @Volatile var talking = false
        @Volatile var wantsVideo = false
    }

    /**
     * In ordine di arrivo: il primo che ha chiesto è il primo della lista.
     *
     * Lo toccano le coroutine del segnalamento e i thread di WebRTC (una
     * connessione che cade chiude il suo ascoltatore da lì), quindi ogni
     * operazione è sincronizzata. Chi deve scorrerla lavora su una copia, da
     * [listenersSnapshot]: tenere il lock mentre si fa `dispose()` di una
     * connessione rischia di bloccare il thread di WebRTC che lo sta aspettando.
     */
    private val listeners: MutableMap<String, Listener> =
        Collections.synchronizedMap(LinkedHashMap())

    private fun listenersSnapshot(): List<Listener> = synchronized(listeners) { listeners.values.toList() }

    // I campi dei media sono scritti dalle coroutine e letti dai thread di
    // WebRTC e della cattura audio: @Volatile basta, perché ogni campo è
    // indipendente dagli altri e si assegna per intero.

    // --- Media del Nursery Node: uno solo, per tutti gli ascoltatori ---
    private val roomLock = Any()
    @Volatile private var roomAudio: AudioTrack? = null
    @Volatile private var roomAudioSource: AudioSource? = null
    @Volatile private var roomVideo: VideoTrack? = null

    // --- Media del Parent Node, che di sessioni ne ha sempre una ---
    @Volatile private var talkBackAudio: AudioTrack? = null
    @Volatile private var talkBackSource: AudioSource? = null
    @Volatile private var remoteAudio: AudioTrack? = null

    /**
     * Il sink attaccato a [remoteAudio], tenuto per poterlo staccare.
     *
     * Senza questo riferimento `removeSink` non e' chiamabile, e il sink di una
     * sessione chiusa continua a consegnare blocchi di silenzio dentro
     * [StreamLevel] insieme a quello vivo: il grafico si svuota e, molto
     * peggio, `lastFrameAtMs` resta fresco, quindi il watchdog crede che
     * l'audio scorra quando non scorre piu'.
     */
    @Volatile private var remoteAudioSink: AudioTrackSink? = null

    /**
     * I canali del livello, uno per ascoltatore.
     *
     * Fuori da [listeners] perche' li legge il thread della cattura audio,
     * mentre le sessioni si aprono e chiudono dalle coroutine.
     */
    private val levelChannels = ConcurrentHashMap<String, DataChannel>()

    /** Sul Parent: il canale del livello ricevuto, per poterlo chiudere. */
    @Volatile private var remoteLevelChannel: DataChannel? = null

    /** Ricordato dalla richiesta: serve quando arriva l offerta, non prima. */
    @Volatile private var wantTalkBack = false

    override suspend fun start(request: StreamRequest): Result<Unit> = runCatching {
        stop()
        _state.value = TransportState.Connecting

        when (role) {
            // Il Parent chiede e aspetta: sarà il Nursery a proporre.
            Role.PARENT -> {
                wantTalkBack = request.talkBack
                listeners[request.peerId] = Listener(request.peerId)
                Log.i(TAG, "richiesta: video=${request.video} talkBack=${request.talkBack}")
                send(request.peerId, SignalPayload.Request(request.video, request.talkBack))
            }

            // Un Nursery non apre sessioni di sua iniziativa: trasmette solo a
            // chi ha chiesto, così non consuma nulla quando nessuno guarda.
            Role.NURSERY -> error("il Nursery Node non avvia lo stream, risponde soltanto")
        }
    }

    override suspend fun onSignal(fromPeerId: String, payload: String) {
        val parsed = SignalPayload.parse(payload) ?: run {
            Log.w(TAG, "signaling non riconosciuto, ignorato")
            return
        }

        when (parsed) {
            is SignalPayload.Request -> if (role == Role.NURSERY) {
                // Chi rifà la richiesta sta riaprendo la sua sessione, non ne
                // apre una seconda: la vecchia va chiusa, o resterebbe a
                // consumare banda verso un capo che non ascolta più.
                if (listeners.containsKey(fromPeerId)) {
                    closeListener(fromPeerId, notify = false)
                } else if (listeners.size >= MAX_LISTENERS) {
                    Log.i(TAG, "richiesta rifiutata: gia $MAX_LISTENERS ascoltatori")
                    sendSignal(fromPeerId, SignalPayload.Busy.encode())
                    return
                }
                answerRequest(fromPeerId, parsed)
            }

            SignalPayload.Busy -> {
                _state.value = TransportState.Failed(BUSY_REASON)
                listeners.clear()
            }

            is SignalPayload.Offer -> if (role == Role.PARENT) {
                acceptOffer(fromPeerId, parsed)
            }

            is SignalPayload.Answer -> applyAnswer(fromPeerId, parsed)

            is SignalPayload.Ice -> addCandidate(fromPeerId, parsed)

            is SignalPayload.Talk -> if (role == Role.NURSERY) {
                Log.i(TAG, "$fromPeerId ${if (parsed.on) "sta parlando" else "ha chiuso"}")
                listeners[fromPeerId]?.talking = parsed.on
                refreshTalkBack()
            }

            // Chiude solo chi ha salutato: gli altri stanno ancora ascoltando.
            SignalPayload.Stop -> closeListener(fromPeerId, notify = false)
        }
    }

    /** Il Nursery Node prepara la sessione per un ascoltatore e propone quello che ha. */
    private fun answerRequest(peerId: String, request: SignalPayload.Request) {
        val factory = WebRtcFactory.get(context)
        val listener = Listener(peerId)
        val pc = createConnection(listener) ?: return

        // Il microfono si apre una volta sola e la sua traccia va a tutti: una
        // seconda cattura sullo stesso microfono è fragile, e comunque inutile
        // visto che il suono sarebbe identico.
        //
        // Registrazione dell'ascoltatore e lettura della traccia stanno sotto lo
        // stesso lock di [releaseRoomAudio]: altrimenti l'ultimo che se ne va
        // poteva liberare la traccia un attimo dopo che questo l'aveva presa.
        //
        // Sorgente e traccia si creano però fuori dal lock: passano dal thread
        // di segnalazione di WebRTC, lo stesso che esegue gli Observer, e questi
        // chiamano closeListener e quindi prendono il lock. Dentro si pubblicano
        // solo se nessuno l'ha fatto prima; altrimenti si liberano.
        var newSource: AudioSource? = null
        var newTrack: AudioTrack? = null
        if (roomAudio == null) {
            newSource = factory.createAudioSource(MediaConstraints())
            newTrack = factory.createAudioTrack("audio", newSource)
        }
        val audio = synchronized(roomLock) {
            listeners[peerId] = listener
            val existing = roomAudio
            if (existing != null) {
                existing
            } else {
                roomAudioSource = newSource
                roomAudio = newTrack
                newTrack
            }
        }
        // Un'altra richiesta aveva già pubblicato la sua: le nostre non servono.
        if (audio !== newTrack) {
            newTrack?.dispose()
            newSource?.dispose()
        }
        if (audio == null) {
            // Non dovrebbe succedere: roomAudio era nullo, quindi le abbiamo create.
            Log.e(TAG, "traccia audio della stanza non disponibile")
            closeListener(peerId, notify = false, only = listener)
            return
        }
        pc.addTrack(audio, listOf(STREAM_ID))

        // Il video ha due interruttori indipendenti: quello del Parent Node che
        // chiede, e quello globale del Nursery. Se il secondo è chiuso, non si
        // offre video a nessuno, qualunque cosa arrivi dall'altro capo.
        listener.wantsVideo = request.video && !audioOnly()
        val video = if (listener.wantsVideo) openCamera(factory) else null
        video?.let { pc.addTrack(it, listOf(STREAM_ID)) }

        // Prima dell'offerta, cosi' entra nella negoziazione. Senza ritrasmissioni
        // e senza ordine: un livello vecchio di un secondo non serve a nessuno,
        // e aspettarlo farebbe solo ritardare quelli nuovi.
        pc.createDataChannel(
            LEVEL_CHANNEL,
            DataChannel.Init().apply {
                ordered = false
                maxRetransmits = 0
            },
        )?.let { levelChannels[peerId] = it }

        pc.createOffer(
            object : SdpAdapter("createOffer") {
                override fun onCreateSuccess(description: SessionDescription) {
                    Log.i(TAG, "offerta a $peerId, audio ${audioDirection(description.description)}")
                    pc.setLocalDescription(SdpAdapter("setLocal"), description)
                    send(
                        peerId,
                        SignalPayload.Offer(description.description, hasVideo = video != null),
                    )
                }
            },
            MediaConstraints(),
        )

        refreshListeners()
    }

    /**
     * Accende la fotocamera, o riusa quella già accesa.
     *
     * Una sola per tutti: il secondo ascoltatore che chiede il video riceve la
     * stessa traccia del primo, perché la fotocamera non si apre due volte.
     */
    private fun openCamera(factory: PeerConnectionFactory): VideoTrack? {
        roomVideo?.let { return it }

        // Prima si dichiara l'uso della fotocamera, poi la si apre: al
        // contrario Android troverebbe una fotocamera attiva su un servizio
        // che non l'ha dichiarata, e chiuderebbe tutto.
        onCameraInUse(true)
        val track = camera.start(factory, WebRtcFactory.eglBase.eglBaseContext)
        if (track == null) onCameraInUse(false)
        roomVideo = track
        return track
    }

    /** Il Parent Node accetta la proposta e risponde. */
    private fun acceptOffer(peerId: String, offer: SignalPayload.Offer) {
        val listener = listeners[peerId] ?: Listener(peerId).also { listeners[peerId] = it }
        val pc = createConnection(listener) ?: return

        // Un'offerta spontanea del Nursery Node su una sessione già aperta (il
        // watchdog passa invece da stop()): la sorgente di prima non ha più
        // nessuno che la liberi.
        releaseTalkBack()

        // La traccia per il talk-back si aggiunge qui, prima della risposta:
        // aggiungerla dopo costringerebbe a rinegoziare la sessione. Parte
        // silenziata, e il pulsante "Parla" si limita ad accenderla.
        if (wantTalkBack) {
            Log.i(TAG, "aggiungo la traccia per il talk-back")
            val factory = WebRtcFactory.get(context)
            val source = factory.createAudioSource(MediaConstraints())
            talkBackSource = source
            talkBackAudio = factory.createAudioTrack("talkback", source).also {
                it.setEnabled(false)
                pc.addTrack(it, listOf(STREAM_ID))
            }
        }

        pc.setRemoteDescription(
            object : SdpAdapter("setRemote") {
                override fun onSetSuccess() {
                    drainCandidates(listener)
                    pc.createAnswer(
                        object : SdpAdapter("createAnswer") {
                            override fun onCreateSuccess(description: SessionDescription) {
                                Log.i(
                                    TAG,
                                    "risposta, audio ${audioDirection(description.description)}",
                                )
                                pc.setLocalDescription(SdpAdapter("setLocal"), description)
                                send(peerId, SignalPayload.Answer(description.description))
                            }
                        },
                        MediaConstraints(),
                    )
                }
            },
            SessionDescription(SessionDescription.Type.OFFER, offer.sdp),
        )
    }

    private fun applyAnswer(peerId: String, answer: SignalPayload.Answer) {
        val listener = listeners[peerId] ?: return
        Log.i(TAG, "risposta da $peerId, audio ${audioDirection(answer.sdp)}")
        listener.connection?.setRemoteDescription(
            object : SdpAdapter("setRemote") {
                override fun onSetSuccess() = drainCandidates(listener)
            },
            SessionDescription(SessionDescription.Type.ANSWER, answer.sdp),
        )
    }

    private fun addCandidate(peerId: String, ice: SignalPayload.Ice) {
        val listener = listeners[peerId] ?: return
        val candidate = IceCandidate(ice.sdpMid, ice.sdpMLineIndex, ice.candidate)
        val pc = listener.connection

        if (pc?.remoteDescription == null) {
            listener.pending += candidate
            return
        }
        pc.addIceCandidate(candidate)
    }

    private fun drainCandidates(listener: Listener) {
        val pc = listener.connection ?: return
        listener.pending.forEach(pc::addIceCandidate)
        listener.pending.clear()
    }

    private fun createConnection(listener: Listener): PeerConnection? {
        val configuration = PeerConnection.RTCConfiguration(emptyList()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            // Su una tailnet i due capi si raggiungono direttamente: raccogliere
            // candidati oltre a quelli locali sarebbe tempo perso.
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        val pc = WebRtcFactory.get(context)
            .createPeerConnection(configuration, Observer(listener))
        if (pc == null) {
            _state.value = TransportState.Failed("connessione non creata")
            return null
        }
        // Una connessione già presente (sessione rifatta con lo stesso ascoltatore)
        // si libera prima, così le tracce che usa non restano in mano a nessuno.
        listener.connection?.dispose()
        listener.connection = pc
        return pc
    }

    override suspend fun setVideoEnabled(enabled: Boolean) {
        // Il video si decide alla richiesta: cambiarlo a sessione aperta
        // vorrebbe dire rinegoziare con ogni ascoltatore.
    }

    override suspend fun setPlaybackEnabled(enabled: Boolean) {
        remoteAudio?.setEnabled(enabled)
    }

    override suspend fun setTalkBackEnabled(enabled: Boolean) {
        Log.i(TAG, "talk-back $enabled, traccia=${talkBackAudio != null}")
        talkBackAudio?.setEnabled(enabled)
        // Il Nursery sospende il rilevamento mentre parli: altrimenti il suo
        // microfono risentirebbe la tua voce dallo speaker e la segnalerebbe
        // come rumore in cameretta.
        synchronized(listeners) { listeners.keys.toList() }.forEach { send(it, SignalPayload.Talk(enabled)) }
    }

    override suspend fun stop() {
        if (listeners.isNotEmpty()) Log.i(TAG, "chiusura di ${listeners.size} sessioni")
        synchronized(listeners) { listeners.keys.toList() }.forEach { closeListener(it, notify = true) }

        wantTalkBack = false
        releaseTalkBack()
        detachRemoteAudioSink()
        remoteAudio = null
        releaseRoomAudio()
        onRemoteVideo(null)
        onRemoteAudio(null)
        remoteLevelChannel?.let { channel ->
            channel.unregisterObserver()
            channel.dispose()
        }
        remoteLevelChannel = null
        StreamLevel.reset()
        DetectorLevel.reset()
        _state.value = TransportState.Idle
    }

    override suspend fun fail(reason: String) {
        stop()
        _state.value = TransportState.Failed(reason)
    }

    /**
     * Chiude una sessione sola, lasciando in piedi le altre.
     *
     * [notify] distingue chi se ne va da chi viene mandato via: a chi ha già
     * salutato non serve rispondere, a chi non lo sa ancora sì.
     */
    private fun closeListener(peerId: String, notify: Boolean, only: Listener? = null) {
        // [only] serve ai callback di una connessione: quando arrivano la
        // sessione può essere già stata rifatta con lo stesso id, e chiudere
        // per id butterebbe giù quella nuova.
        val listener = synchronized(listeners) {
            if (only != null && listeners[peerId] !== only) return
            listeners.remove(peerId)
        } ?: return
        if (notify) send(peerId, SignalPayload.Stop)

        // Il canale va liberato a mano: la connessione non lo fa per noi, e
        // lasciarlo vuol dire perdere memoria nativa a ogni ascoltatore.
        levelChannels.remove(peerId)?.let { channel ->
            channel.close()
            channel.dispose()
        }

        listener.connection?.dispose()
        listener.connection = null
        listener.pending.clear()

        refreshTalkBack()
        releaseCameraIfUnused()
        // L'ultimo che se ne va spegne anche il microfono: senza dispose la
        // traccia e la sua sorgente restavano vive nel codice nativo, e il
        // microfono aperto, anche con la cameretta senza nessuno in ascolto.
        if (role == Role.NURSERY) releaseRoomAudio(onlyIfEmpty = true)
        refreshListeners()
    }

    /** Libera la traccia del microfono della stanza e la sua sorgente. */
    private fun releaseRoomAudio(onlyIfEmpty: Boolean = false) {
        // Si scollegano le tracce sotto il lock, ricontrollando che nessuno sia
        // arrivato nel frattempo; il dispose, che è una chiamata nativa, fuori.
        val track: AudioTrack?
        val source: AudioSource?
        synchronized(roomLock) {
            if (onlyIfEmpty && listeners.isNotEmpty()) return
            track = roomAudio
            source = roomAudioSource
            roomAudio = null
            roomAudioSource = null
        }
        track?.dispose()
        source?.dispose()
    }

    /** Libera la traccia del talk-back e la sua sorgente. */
    private fun releaseTalkBack() {
        val track = talkBackAudio
        val source = talkBackSource
        talkBackAudio = null
        talkBackSource = null
        track?.dispose()
        source?.dispose()
    }

    override fun publishLevel(levelDb: Double, thresholdDb: Double) {
        if (levelChannels.isEmpty()) return
        val text = JSONObject().put("levelDb", levelDb).put("thresholdDb", thresholdDb).toString()

        for (channel in levelChannels.values) {
            if (channel.state() != DataChannel.State.OPEN) continue
            // Un canale chiuso dalle coroutine mentre questo ciclo lo stava
            // usando: il livello successivo andra' agli altri, e questo e' tutto.
            runCatching {
                channel.send(DataChannel.Buffer(ByteBuffer.wrap(text.toByteArray()), false))
            }
        }
    }

    /** Il Parent legge il livello del rilevatore dal canale che il Nursery ha aperto. */
    private fun receiveLevel(channel: DataChannel) {
        remoteLevelChannel?.let { old ->
            old.unregisterObserver()
            old.dispose()
        }
        remoteLevelChannel = channel

        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) = Unit
            override fun onStateChange() = Unit

            override fun onMessage(buffer: DataChannel.Buffer) {
                val bytes = ByteArray(buffer.data.remaining())
                buffer.data.get(bytes)
                try {
                    val json = JSONObject(String(bytes))
                    DetectorLevel.push(json.getDouble("levelDb"), json.getDouble("thresholdDb"))
                } catch (e: JSONException) {
                    Log.w(TAG, "livello non leggibile: ${e.message}")
                }
            }
        })
    }

    /** Stacca il sink dalla traccia remota, se ce n'e' uno attaccato. */
    private fun detachRemoteAudioSink() {
        val sink = remoteAudioSink ?: return
        remoteAudio?.removeSink(sink)
        remoteAudioSink = null
    }

    /** Il rilevamento tace se **almeno uno** sta parlando, non solo l'ultimo. */
    private fun refreshTalkBack() {
        onTalkBack(listenersSnapshot().any { it.talking })
    }

    /** La fotocamera resta accesa finché almeno un ascoltatore vuole il video. */
    private fun releaseCameraIfUnused() {
        if (listenersSnapshot().any { it.wantsVideo }) return
        if (!camera.isRunning) return

        camera.stop()
        roomVideo = null
        onCameraInUse(false)
    }

    private fun refreshListeners() {
        onListeners(listeners.size)
        if (role != Role.NURSERY) return

        // Sul Nursery lo stato è la somma degli ascoltatori: finché ne resta
        // uno la trasmissione è in corso, e quando esce l'ultimo si torna in
        // attesa. Con una sessione sola questa distinzione non serviva.
        _state.value = if (listeners.isEmpty()) {
            TransportState.Idle
        } else {
            TransportState.Streaming(video = roomVideo != null)
        }
    }

    /**
     * La direzione della sezione audio dell SDP.
     *
     * Distingue un talk-back che non e stato negoziato da uno negoziato che non
     * si sente: sono due guasti diversi e dai log sembrano identici.
     */
    private fun audioDirection(sdp: String): String {
        var inAudio = false
        for (line in sdp.lineSequence()) {
            if (line.startsWith("m=")) inAudio = line.startsWith("m=audio")
            if (inAudio && line.startsWith("a=") && line.drop(2).trimEnd() in DIRECTIONS) {
                return line.drop(2).trimEnd()
            }
        }
        return "?"
    }

    private fun send(peerId: String, payload: SignalPayload) {
        sendSignal(peerId, payload.encode())
    }

    private inner class Observer(private val listener: Listener) : PeerConnection.Observer {

        override fun onIceCandidate(candidate: IceCandidate) {
            // Quali interfacce WebRTC offre davvero: distingue una tailnet che
            // non viene enumerata da una che c e ma non instrada.
            //
            // Spento salvo richiesta esplicita: e l unica riga che stampa
            // indirizzi — quello della LAN e i due della tailnet — e parte
            // quattro o otto volte per sessione. Serve mentre si indaga il
            // routing, non mentre si sorveglia un bambino. Per accenderlo:
            //     adb shell setprop log.tag.CryLogStream DEBUG
            if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "candidato: ${candidate.sdp}")
            send(
                listener.id,
                SignalPayload.Ice(candidate.sdp, candidate.sdpMid, candidate.sdpMLineIndex),
            )
        }

        override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
            Log.i(TAG, "connessione con ${listener.id}: $newState")

            if (role == Role.NURSERY) {
                when (newState) {
                    // Un ascoltatore che cade libera il suo posto: tenerlo
                    // occupato impedirebbe a un altro di entrare, e il suo
                    // "sto parlando" non arriverebbe mai a spegnersi.
                    PeerConnection.PeerConnectionState.FAILED,
                    PeerConnection.PeerConnectionState.DISCONNECTED,
                    -> {
                        listener.talking = false
                        listener.wantsVideo = false
                        closeListener(listener.id, notify = false, only = listener)
                    }

                    else -> refreshListeners()
                }
                return
            }

            _state.value = when (newState) {
                PeerConnection.PeerConnectionState.CONNECTED ->
                    TransportState.Streaming(video = false)

                PeerConnection.PeerConnectionState.CONNECTING -> TransportState.Connecting

                // Caduta la connessione il "sto parlando" non arriverebbe mai:
                // senza questo il Nursery resterebbe sordo a tempo indeterminato.
                PeerConnection.PeerConnectionState.FAILED -> {
                    onTalkBack(false)
                    TransportState.Failed("connessione fallita")
                }

                PeerConnection.PeerConnectionState.DISCONNECTED -> {
                    onTalkBack(false)
                    TransportState.Failed("connessione persa")
                }

                else -> _state.value
            }
        }

        override fun onTrack(transceiver: org.webrtc.RtpTransceiver) {
            val track = transceiver.receiver?.track()
            if (track is VideoTrack) {
                onRemoteVideo(track)
                _state.value = TransportState.Streaming(video = true)
                return
            }
            if (track !is AudioTrack) return
            Log.i(TAG, "traccia audio remota ricevuta")

            // I campioni servono solo a misurare quanto sta arrivando: la
            // riproduzione la fa WebRTC per conto suo.
            val sink = AudioTrackSink { audioData, bitsPerSample, _, channels, frames, _ ->
                if (bitsPerSample == 16) {
                    val samples = ShortArray(frames * channels)
                    audioData.order(java.nio.ByteOrder.LITTLE_ENDIAN)
                        .asShortBuffer()
                        .get(samples, 0, minOf(samples.size, audioData.remaining() / 2))
                    StreamLevel.push(samples, samples.size)
                }
            }

            // Una traccia nuova senza che la vecchia sia passata da stop():
            // succede quando il watchdog riapre la sessione, ed e' il modo in
            // cui i sink si accumulavano.
            detachRemoteAudioSink()
            track.addSink(sink)
            remoteAudioSink = sink

            remoteAudio = track
            onRemoteAudio(track)
        }

        override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) = Unit
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
        override fun onAddStream(stream: MediaStream) = Unit
        override fun onRemoveStream(stream: MediaStream) = Unit
        override fun onDataChannel(channel: DataChannel) {
            if (role == Role.PARENT && channel.label() == LEVEL_CHANNEL) receiveLevel(channel)
        }
        override fun onRenegotiationNeeded() = Unit
        override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) = Unit
    }

    /** WebRTC pretende quattro callback anche quando ne interessa una. */
    private open inner class SdpAdapter(private val what: String) : SdpObserver {
        override fun onCreateSuccess(description: SessionDescription) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String) {
            Log.e(TAG, "$what fallito: $error")
            _state.value = TransportState.Failed(error)
        }
        override fun onSetFailure(error: String) {
            Log.e(TAG, "$what fallito: $error")
            _state.value = TransportState.Failed(error)
        }
    }

    private companion object {
        val DIRECTIONS = setOf("sendrecv", "sendonly", "recvonly", "inactive")
        const val TAG = "CryLogStream"
        const val STREAM_ID = "crylog"
        const val LEVEL_CHANNEL = "level"
        const val BUSY_REASON = "Il Nursery Node sta già trasmettendo al massimo dei dispositivi"

        /**
         * Quanti ascoltatori insieme.
         *
         * Senza un SFU ogni ascoltatore è un flusso in salita in più dal
         * telefono in cameretta. Oltre questo numero l'upload satura e la
         * qualità peggiora per tutti: meglio un rifiuto onesto al quarto che un
         * video a scatti per tre.
         */
        const val MAX_LISTENERS = 3
    }
}
