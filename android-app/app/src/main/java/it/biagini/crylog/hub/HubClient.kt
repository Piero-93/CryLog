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

package it.biagini.crylog.hub

import android.util.Log
import it.biagini.crylog.core.AppRelease
import it.biagini.crylog.core.NurseryInfo
import it.biagini.crylog.core.ConnectionState
import it.biagini.crylog.core.HubMessage
import it.biagini.crylog.core.HubProtocol
import it.biagini.crylog.core.Role
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class PairedDevice(val deviceId: String, val role: Role, val name: String, val token: String)

/**
 * Unico punto di contatto con l'Hub: pairing via REST e sessione WebSocket.
 *
 * La riconnessione automatica è qui e non nella UI perché una connessione che
 * cade non è un errore da mostrare, è una condizione normale su un telefono
 * che cambia rete o si sveglia dal sonno.
 */
class HubClient(private val scope: CoroutineScope) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        // Rileva un socket morto senza aspettare che sia il sistema operativo a dirlo.
        .pingInterval(30, TimeUnit.SECONDS)
        .build()

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<HubMessage>(extraBufferCapacity = 64)
    val messages: SharedFlow<HubMessage> = _messages.asSharedFlow()

    /**
     * Dal thread di OkHttp ai ricevitori, in ordine.
     *
     * Un `scope.launch { emit }` per messaggio, su un dispatcher a più thread,
     * poteva consegnarli scambiati: un'offerta dopo i suoi candidati ICE, o un
     * "offline" prima del "online" che lo precede. Il canale tiene l'ordine di
     * arrivo e non perde niente (è illimitato, e i messaggi sono pochi e
     * piccoli); una sola coroutine lo svuota nel flusso condiviso.
     */
    private val inbox = Channel<HubMessage>(Channel.UNLIMITED)

    init {
        scope.launch { for (message in inbox) _messages.emit(message) }
    }

    /**
     * Connessione, riconnessione e chiusura arrivano da thread diversi: la UI,
     * il job di riconnessione e i thread di OkHttp. Senza un lock solo, un
     * disconnect() a meta' di un tentativo lasciava vivo un socket orfano.
     */
    private val lock = Any()

    private var socket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var attempt = 0

    // Chiudere un socket fa scattare onClosed, che senza questo flag
    // programmerebbe una riconnessione: chiudi, riapri, chiudi, all'infinito.
    private var closedByUs = false

    /** Cresce a ogni tentativo: i callback di un tentativo superato vanno ignorati. */
    private var sessionId = 0

    /**
     * Chiede all'Hub se il codice va bene, senza consumarlo.
     *
     * Serve a far scoprire un codice sbagliato dove il codice si scrive: senza,
     * l'errore arrivava due schermate piu' avanti, su una pagina che il campo
     * da correggere non ce l'ha.
     */
    suspend fun verifyCode(hubUrl: String, code: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("code", code)
                .toString()
                .toRequestBody("application/json".toMediaType())

            val request = Request.Builder()
                .url("${hubUrl.trimEnd('/')}/pairing-codes/verify")
                .post(body)
                .build()

            runCatching {
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val payload = JSONObject(response.body?.string().orEmpty())
                        error(payload.optString("error", "http_${response.code}"))
                    }
                }
            }
        }

    /**
     * Cambia il ruolo di un dispositivo gia accoppiato.
     *
     * Il token che si ha in mano e' gia' la prova di essere quel dispositivo:
     * obbligare a ricominciare da un codice nuovo aggiungeva passaggi, non
     * sicurezza. L'Hub chiude le connessioni aperte, che portano ancora il
     * ruolo vecchio, e il client si riconnette da solo.
     */
    suspend fun changeRole(hubUrl: String, token: String, role: Role, name: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("role", role.wireName)
                .put("name", name)
                .toString()
                .toRequestBody("application/json".toMediaType())

            val request = Request.Builder()
                .url("${hubUrl.trimEnd('/')}/device/role")
                .header("Authorization", "Bearer $token")
                .post(body)
                .build()

            runCatching {
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val payload = JSONObject(response.body?.string().orEmpty())
                        error(payload.optString("error", "http_${response.code}"))
                    }
                }
            }
        }

    suspend fun pair(hubUrl: String, code: String, role: Role, name: String): Result<PairedDevice> =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("code", code)
                .put("role", role.wireName)
                .put("name", name)
                .toString()
                .toRequestBody("application/json".toMediaType())

            val request = Request.Builder()
                .url("${hubUrl.trimEnd('/')}/pair")
                .post(body)
                .build()

            runCatching {
                http.newCall(request).execute().use { response ->
                    val payload = JSONObject(response.body?.string().orEmpty())
                    if (!response.isSuccessful) {
                        error(payload.optString("error", "http_${response.code}"))
                    }
                    PairedDevice(
                        deviceId = payload.getString("deviceId"),
                        role = Role.fromWireName(payload.optString("role")) ?: role,
                        name = payload.optString("name", name),
                        token = payload.getString("token"),
                    )
                }
            }
        }

    /**
     * I Nursery Node accoppiati, per poter scegliere quale ascoltare.
     *
     * `/devices` accetta anche un token di dispositivo, non solo quello di
     * amministrazione: un Parent Node puo' chiedere la lista con il proprio,
     * senza endpoint nuovi e senza conoscere segreti che non gli servono.
     */
    suspend fun nurseries(hubUrl: String, token: String): Result<List<NurseryInfo>> =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url("${hubUrl.trimEnd('/')}/devices")
                .header("Authorization", "Bearer $token")
                .build()

            runCatching {
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("http_${response.code}")
                    val devices = JSONObject(response.body?.string().orEmpty()).getJSONArray("devices")

                    (0 until devices.length())
                        .map { devices.getJSONObject(it) }
                        .filter { it.optString("role") == "nursery" }
                        .map {
                            NurseryInfo(
                                id = it.getString("id"),
                                name = it.optString("name").ifBlank { "?" },
                                online = it.optBoolean("online"),
                            )
                        }
                }
            }
        }

    /**
     * L'APK che l'Hub offre, o null se l'immagine non ne porta nessuno (404).
     *
     * Come [nurseries], si autentica col token di dispositivo.
     */
    suspend fun latestApp(hubUrl: String, token: String): Result<AppRelease?> =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url("${hubUrl.trimEnd('/')}/app/latest")
                .header("Authorization", "Bearer $token")
                .build()

            runCatching {
                http.newCall(request).execute().use { response ->
                    if (response.code == 404) return@use null
                    if (!response.isSuccessful) error("http_${response.code}")
                    AppRelease.parse(response.body?.string().orEmpty()) ?: error("risposta non valida")
                }
            }
        }

    /**
     * Scarica l'APK in [target], riportando i byte ricevuti.
     *
     * Un client a parte: quello del WebSocket non ha timeout di lettura e
     * manda i ping, giusto per un socket e sbagliato per un file, dove un
     * Hub che smette di rispondere deve far fallire il download invece di
     * lasciarlo appeso.
     */
    suspend fun downloadApp(
        hubUrl: String,
        token: String,
        target: File,
        onProgress: (Long) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val client = http.newBuilder()
            .readTimeout(30, TimeUnit.SECONDS)
            .pingInterval(0, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url("${hubUrl.trimEnd('/')}/app/crylog.apk")
            .header("Authorization", "Bearer $token")
            .build()

        runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("http_${response.code}")
                val body = response.body ?: error("risposta vuota")
                // Quanto l'Hub dice di mandare, o -1 se non lo dice. Un flusso
                // che ne manda di più è un errore, non un file più grande: il
                // disco del telefono non deve riempirsi per colpa di un proxy
                // impazzito.
                val declared = body.contentLength()
                body.byteStream().use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            total += read
                            if (declared >= 0 && total > declared) {
                                error("download oltre la dimensione dichiarata ($declared byte)")
                            }
                            onProgress(total)
                        }
                    }
                }
            }
        }
    }

    /**
     * Cronologia dall'Hub.
     *
     * La lista in memoria si svuota a ogni riavvio dell'app: senza questa, la
     * notifica prometterebbe dettagli che non esistono, e un progetto chiamato
     * CryLog non avrebbe alcun registro.
     */
    suspend fun recentEvents(hubUrl: String, token: String, limit: Int = 50): Result<List<HubMessage.Noise>> =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url("${hubUrl.trimEnd('/')}/events?limit=$limit")
                .header("Authorization", "Bearer $token")
                .build()

            runCatching {
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("http_${response.code}")
                    val events = JSONObject(response.body?.string().orEmpty()).getJSONArray("events")

                    List(events.length()) { index ->
                        val item = events.getJSONObject(index)
                        HubMessage.Noise(
                            id = item.getString("id"),
                            nurseryId = item.getString("nurseryId"),
                            nurseryName = item.optString("nurseryName").ifBlank { "?" },
                            startedAt = item.getLong("startedAt"),
                            endedAt = if (item.isNull("endedAt")) null else item.getLong("endedAt"),
                            peakDb = if (item.isNull("peakDb")) null else item.getDouble("peakDb"),
                        )
                    }
                }
            }
        }

    fun connect(hubUrl: String, token: String) = synchronized(lock) {
        disconnectLocked()
        attempt = 0
        openSocketLocked(hubUrl, token)
    }

    private fun openSocketLocked(hubUrl: String, token: String) {
        // Identifica questo tentativo. Confrontare il WebSocket con il campo
        // "socket" non funzionerebbe: l'assegnazione avviene dopo che
        // newWebSocket ritorna, e i callback possono arrivare prima.
        val session = ++sessionId
        closedByUs = false
        _state.value = ConnectionState.Connecting

        // Chi arriva qui crede che il socket precedente sia morto, ma non e'
        // detto: lasciarlo aperto voleva dire due connessioni dello stesso
        // dispositivo, e per l'Hub la caduta di una non era piu' una caduta.
        socket?.cancel()

        val url = hubUrl.trimEnd('/')
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")

        val request = Request.Builder()
            .url("$url/ws")
            .header("Authorization", "Bearer $token")
            .build()

        socket = http.newWebSocket(request, object : WebSocketListener() {

            override fun onOpen(webSocket: WebSocket, response: Response) {
                synchronized(lock) {
                    if (session != sessionId) {
                        webSocket.close(1000, "sessione superata")
                        return
                    }
                    attempt = 0
                    _state.value = ConnectionState.Connected
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val message = HubProtocol.parse(text) ?: return
                // Qui e non in chi ascolta: un rifiuto dell'Hub riguarda un
                // messaggio che qualcuno ha mandato credendolo buono, e senza
                // una riga nel log restava invisibile a chiunque.
                if (message is HubMessage.Failure) Log.w(TAG, "l'Hub ha rifiutato un messaggio: ${message.code}")
                inbox.trySend(message)
            }

            // OkHttp non risponde da solo alla chiusura chiesta dall'Hub, e
            // senza risposta onClosed non arriva: la riconnessione aspettava
            // che fallisse il ping successivo, fino a un minuto dopo. 1000 e
            // non il codice ricevuto: 1005, "nessun codice", e' riservato e
            // OkHttp rifiuterebbe di rimandarlo.
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                synchronized(lock) {
                    if (closedByUs || session != sessionId) return
                    _state.value = ConnectionState.Disconnected
                    scheduleReconnectLocked(hubUrl, token)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                synchronized(lock) {
                    if (closedByUs || session != sessionId) return
                    // 401 significa token non valido: riprovare all'infinito non lo
                    // farebbe diventare valido, serve un nuovo pairing.
                    val unauthorized = response?.code == 401
                    _state.value = ConnectionState.Failed(
                        reason = t.message ?: response?.message ?: "connessione fallita",
                        unauthorized = unauthorized,
                    )
                    if (!unauthorized) scheduleReconnectLocked(hubUrl, token)
                }
            }
        })
    }

    private fun scheduleReconnectLocked(hubUrl: String, token: String) {
        reconnectJob?.cancel()
        val backoff = minOf(MAX_BACKOFF_MS, BASE_BACKOFF_MS shl minOf(attempt, 5))
        attempt++
        val session = sessionId
        reconnectJob = scope.launch {
            delay(backoff)
            synchronized(lock) {
                // Cancellare il job non basta: se l'attesa e' gia' finita, il
                // tentativo partirebbe lo stesso dopo un disconnect(), con un
                // socket che poi nessuno chiude piu'.
                if (closedByUs || session != sessionId) return@launch
                openSocketLocked(hubUrl, token)
            }
        }
    }

    fun send(payload: String): Boolean = synchronized(lock) { socket }?.send(payload) ?: false

    fun disconnect(code: Int = NORMAL_CLOSURE) = synchronized(lock) { disconnectLocked(code) }

    private fun disconnectLocked(code: Int = NORMAL_CLOSURE) {
        closedByUs = true
        // I callback ancora in viaggio del socket che si chiude non devono
        // poter programmare una riconnessione.
        sessionId++
        reconnectJob?.cancel()
        reconnectJob = null
        socket?.close(code, "chiusura richiesta")
        socket = null
        // I messaggi della connessione che si chiude, ancora in coda, non
        // devono arrivare a chi ascolta come se fossero della prossima.
        while (inbox.tryReceive().isSuccess) { /* si scartano */ }
        _state.value = ConnectionState.Disconnected
    }

    private companion object {
        const val TAG = "CryLogHub"
        const val NORMAL_CLOSURE = 1000
        const val BASE_BACKOFF_MS = 1_000L
        const val MAX_BACKOFF_MS = 30_000L
    }
}
