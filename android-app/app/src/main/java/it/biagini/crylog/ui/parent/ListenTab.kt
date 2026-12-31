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


package it.biagini.crylog.ui.parent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ColumnScope
import it.biagini.crylog.core.NurseryInfo
import it.biagini.crylog.ui.AppHeader
import it.biagini.crylog.ui.PillShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.HearingDisabled
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.AllInclusive
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.biagini.crylog.MainViewModel
import it.biagini.crylog.UiState
import it.biagini.crylog.core.ConnectionState
import it.biagini.crylog.core.DetectionSettings
import it.biagini.crylog.core.HubMessage
import it.biagini.crylog.core.NoiseSensitivity
import it.biagini.crylog.core.Role
import it.biagini.crylog.core.TransportState
import it.biagini.crylog.parent.ContinuousListening
import it.biagini.crylog.parent.DetectorLevel
import it.biagini.crylog.parent.RemoteVideo
import it.biagini.crylog.parent.StreamLevel
import it.biagini.crylog.ui.CollapsibleSection
import it.biagini.crylog.ui.ConnectionBanner
import it.biagini.crylog.ui.DetectionControls
import it.biagini.crylog.ui.HeroCard
import it.biagini.crylog.ui.HeroTone
import it.biagini.crylog.ui.LevelChart
import it.biagini.crylog.ui.SettingSwitch
import it.biagini.crylog.ui.SettingsCard
import it.biagini.crylog.ui.Space
import it.biagini.crylog.ui.StickyNotice
import it.biagini.crylog.ui.StopButton
import it.biagini.crylog.ui.TabPage
import it.biagini.crylog.ui.VideoView
import it.biagini.crylog.ui.formatMoment
import it.biagini.crylog.ui.formatMutedUntil
import it.biagini.crylog.ui.settings.SystemChecks
import kotlinx.coroutines.delay

/**
 * La prima scheda: la cameretta, com'è adesso, e il modo di ascoltarla.
 *
 * Dall'alto: la testata con la cameretta scelta (cambia tutto quello che
 * segue), le righe che compaiono solo se serve, lo stato, l'azione principale
 * (una sola alla volta), le modalità di ascolto e per ultime le regolazioni
 * che si toccano una volta e poi mai più.
 */
@Composable
fun ListenTab(
    viewModel: MainViewModel,
    state: UiState.Session,
    onReconnect: () -> Unit,
    checks: SystemChecks,
    muted: Boolean,
    mutedUntil: Long,
    onOpenAlerts: () -> Unit,
    onOpenSettings: () -> Unit,
    continuous: Boolean,
    onContinuousChange: (Boolean) -> Unit,
    wantVideo: Boolean,
    onWantVideoChange: (Boolean) -> Unit,
    wantTalkBack: Boolean,
    onWantTalkBackChange: (Boolean) -> Unit,
    talking: Boolean,
    onTalkingChange: (Boolean) -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TabPage(modifier) {
        // Il nome della cameretta è il titolo: è la cosa di cui parla tutta la
        // scheda. Con più Nursery Node il titolo è anche il selettore.
        val roleLabel = if (state.role == Role.NURSERY) "Nursery Node" else "Parent Node"
        // Offline la cameretta esiste lo stesso: "Nessuna cameretta" direbbe che
        // non ce n'è nessuna di registrata, e non è vero.
        val title = state.nurseryName
            ?: state.nurseries.find { it.id == state.preferredNurseryId }?.name
            ?: state.nurseries.singleOrNull()?.name
            ?: "Nessuna cameretta"
        AppHeader(
            title = title,
            subtitle = "$roleLabel · ${state.deviceName}",
            connection = state.connection,
            titleContent = if (state.nurseries.size >= 2) {
                {
                    NurseryTitle(
                        title = title,
                        nurseries = state.nurseries,
                        selectedId = state.preferredNurseryId,
                        onSelect = viewModel::chooseNursery,
                    )
                }
            } else {
                null
            },
        )

        val losesAlerts = checks.losesAlerts(Role.PARENT)
        val disconnected = state.connection !is ConnectionState.Connected

        // La colonna si emette solo se almeno una riga è visibile: vuota non
        // occupa altezza, ma TabPage la conta lo stesso come elemento e ci
        // mette due distanze di sezione attorno.
        if (losesAlerts || muted || disconnected) Column(verticalArrangement = Arrangement.spacedBy(Space.Item)) {
            // Senza questi due gli avvisi si perdono in silenzio, e una riga
            // che si potesse scartare finirebbe scartata: sparisce da sola
            // quando il problema è risolto.
            if (losesAlerts) {
                StickyNotice(
                    text = "Gli avvisi possono andare persi: c'è qualcosa da sistemare.",
                    severe = true,
                    actionLabel = "Impostazioni",
                    onClick = onOpenSettings,
                )
            }

            if (muted) {
                StickyNotice(
                    text = "Avvisi sospesi fino alle ${formatMutedUntil(mutedUntil)}",
                    onClick = onOpenAlerts,
                )
            }

            // Il banner compare solo quando c'è qualcosa da fare: a connessione
            // buona lo stato lo dice già la pillola della testata, e una card che
            // ripete "tutto bene" ruba spazio a quello che serve davvero.
            if (disconnected) {
                ConnectionBanner(state.connection, onReconnect)
            }
        }

        val nurseryName = state.nurseryName
        val connected = !disconnected
        val onDemand = !continuous && nurseryName != null

        if (onDemand && connected && state.stream is TransportState.Streaming) {
            // Mentre si ascolta lo stato diventa la card dell'ascolto: il
            // grafico e l'unico pulsante stanno insieme, e quello di avvio sparisce.
            ListeningCard(
                nurseryName = nurseryName,
                state = state,
                wantVideo = wantVideo,
                wantTalkBack = wantTalkBack,
                talking = talking,
                onTalkingChange = onTalkingChange,
                onStop = onStop,
            )
        } else {
            StatusCard(state = state, listening = continuous || state.stream is TransportState.Streaming)

            if (onDemand) {
                ListenAction(
                    nurseryName = nurseryName,
                    stream = state.stream,
                    wantVideo = wantVideo,
                    onStart = { viewModel.startListening(video = wantVideo, talkBack = wantTalkBack) },
                    onStop = onStop,
                    wantTalkBack = wantTalkBack,
                    talking = talking,
                    onTalkingChange = onTalkingChange,
                )
            }
        }

        ModesCard(
            showStreamOptions = onDemand && state.stream is TransportState.Idle,
            wantVideo = wantVideo,
            onWantVideoChange = onWantVideoChange,
            wantTalkBack = wantTalkBack,
            onWantTalkBackChange = onWantTalkBackChange,
            continuous = continuous,
            onContinuousChange = onContinuousChange,
        )

        // Solo per il Nursery Node collegato: le impostazioni le conosce lui, e
        // una richiesta verso un telefono spento andrebbe persa.
        val detection = state.nurseryId?.let { state.detections[it] }
        if (detection != null) {
            RemoteDetection(
                nurseryName = state.nurseryName.orEmpty(),
                current = detection,
                onChange = viewModel::configureDetection,
            )
        }
    }
}

/**
 * Il nome della cameretta come titolo che apre l'elenco, quando ce n'è più di una.
 *
 * **Compare così solo con due o più Nursery Node accoppiati.** Con uno solo non
 * c'è niente da scegliere e il titolo è testo: un menu con una voce sola è
 * rumore. Esiste perché senza di questo la scelta si poteva fare soltanto dalla
 * pagina web dell'Hub, e due client che si comportano in modo diverso davanti
 * alla stessa situazione sono il modo più efficace di rendere incomprensibile
 * un sistema.
 */
@Composable
private fun NurseryTitle(
    title: String,
    nurseries: List<NurseryInfo>,
    selectedId: String?,
    onSelect: (String) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }

    Row(
        // Alta almeno 48dp: il titolo è un bersaglio da prendere al buio.
        modifier = Modifier.heightIn(min = 48.dp).clickable { open = true },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        Icon(
            imageVector = Icons.Default.ArrowDropDown,
            contentDescription = "Scegli la cameretta",
            modifier = Modifier.size(32.dp),
        )

        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                enabled = false,
                text = {
                    Text(
                        "Gli avvisi e l'ascolto riguardano quella scelta. " +
                            "Funzione sperimentale: provata finora con una cameretta sola.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                },
                onClick = {},
            )
            nurseries.forEach { nursery ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(nursery.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                if (nursery.online) "collegato" else "non collegato",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    trailingIcon = if (nursery.id == selectedId) {
                        { Icon(Icons.Default.CheckCircle, contentDescription = "Scelta") }
                    } else {
                        null
                    },
                    onClick = {
                        open = false
                        onSelect(nursery.id)
                    },
                )
            }
        }
    }
}

/**
 * Lo stato della cameretta in una occhiata: l'unico blocco colorato della scheda.
 *
 * Il grafico del livello sta qui dentro e compare solo mentre si ascolta: è
 * l'unico momento in cui ci sono campioni da disegnare.
 */
@Composable
private fun StatusCard(state: UiState.Session, listening: Boolean) {
    val nurseryName = state.nurseryName
    val connected = state.connection is ConnectionState.Connected

    when {
        nurseryName == null -> HeroCard(
            title = "Nessun Nursery Node collegato",
            status = "Appena si collega lo vedi qui.",
            tone = HeroTone.IDLE,
            icon = Icons.Default.HearingDisabled,
        ) {}

        !connected -> HeroCard(
            title = "Stato sconosciuto",
            status = "Manca il collegamento all'Hub: non so dirti come va in cameretta.",
            tone = HeroTone.BAD,
            icon = Icons.Default.WarningAmber,
        ) {}

        else -> HeroCard(
            title = "Tutto tranquillo",
            status = "$nurseryName sorveglia. ${lastNoiseText(state, nurseryName)}",
            tone = HeroTone.GOOD,
            icon = Icons.Default.Hearing,
        ) {
            if (listening) {
                // Serve a distinguere una cameretta silenziosa da uno stream
                // che non porta nulla: due situazioni identiche all'orecchio.
                ParentLevelChart(showLevel = state.stream is TransportState.Streaming)
            }
        }
    }
}

/**
 * L'ultimo rumore di questa cameretta, non di una qualsiasi: con più Nursery
 * Node un rumore di un'altra stanza direbbe una cosa falsa.
 */
private fun lastNoiseText(state: UiState.Session, nurseryName: String): String {
    val lastNoise = state.events
        .filterIsInstance<HubMessage.Noise>()
        .filter { it.nurseryName == nurseryName }
        .maxByOrNull { it.startedAt }
    return lastNoise?.let { "Ultimo rumore: ${formatMoment(it.startedAt)}." }
        ?: "Nessun rumore ricevuto."
}

/**
 * La card dell'ascolto in corso: lo stato, il grafico del livello con la
 * soglia, il video e, per ultimo, l'unico pulsante, Interrompi.
 */
@Composable
private fun ListeningCard(
    nurseryName: String,
    state: UiState.Session,
    wantVideo: Boolean,
    wantTalkBack: Boolean,
    talking: Boolean,
    onTalkingChange: (Boolean) -> Unit,
    onStop: () -> Unit,
) {
    HeroCard(
        title = "In ascolto da $nurseryName",
        status = lastNoiseText(state, nurseryName),
        tone = HeroTone.GOOD,
        icon = Icons.Default.Hearing,
    ) {
        ParentLevelChart(showLevel = true)
        StreamingControls(
            wantVideo = wantVideo,
            wantTalkBack = wantTalkBack,
            talking = talking,
            onTalkingChange = onTalkingChange,
            onStop = onStop,
        )
    }
}

/** Video, risposta e Interrompi di un ascolto in corso. */
@Composable
private fun ColumnScope.StreamingControls(
    wantVideo: Boolean,
    wantTalkBack: Boolean,
    talking: Boolean,
    onTalkingChange: (Boolean) -> Unit,
    onStop: () -> Unit,
) {
    val hasVideo by RemoteVideo.available.collectAsStateWithLifecycle()
    if (hasVideo) {
        VideoView()
    } else if (wantVideo) {
        // Avevi chiesto il video e non è arrivato: il Nursery
        // Node è in modalità solo audio o non ha fotocamera.
        Text(
            "Il Nursery Node trasmette solo audio.",
            style = MaterialTheme.typography.bodySmall,
        )
    }

    if (wantTalkBack) {
        FilledTonalButton(
            onClick = { onTalkingChange(!talking) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            shape = PillShape,
            colors = if (talking) {
                ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            } else {
                ButtonDefaults.filledTonalButtonColors()
            },
        ) {
            Text(if (talking) "Stai parlando — tocca per chiudere" else "Parla")
        }
    }

    StopButton("Interrompi", onStop)
}

/**
 * L'azione principale quando non si sta ascoltando in diretta.
 *
 * Lo stream parte solo se lo si chiede: finché nessuno ascolta, il Nursery
 * Node non spende nulla per trasmettere e continua soltanto a sorvegliare.
 * Una sola azione principale alla volta: avviare qui, fermare nella card
 * dell'ascolto.
 */
@Composable
private fun ListenAction(
    nurseryName: String,
    stream: TransportState,
    wantVideo: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    wantTalkBack: Boolean,
    talking: Boolean,
    onTalkingChange: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.Item)) {
        when (stream) {
            TransportState.Idle -> {
                Button(
                    onClick = onStart,
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                    shape = PillShape,
                ) {
                    Icon(
                        imageVector = if (wantVideo) Icons.Default.Videocam else Icons.Default.Hearing,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        if (wantVideo) "Guarda e ascolta $nurseryName" else "Ascolta $nurseryName",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }

            TransportState.Connecting -> {
                // Aprire una sessione richiede qualche secondo: senza niente
                // che si muova sembra che il tocco non sia arrivato.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.Item),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                    Text("Connessione…", style = MaterialTheme.typography.titleMedium)
                }
                FilledTonalButton(onClick = onStop, modifier = Modifier.fillMaxWidth()) {
                    Text("Annulla")
                }
            }

            is TransportState.Streaming -> {
                // Senza Hub la card dell'ascolto non c'è, ma fermare deve restare possibile.
                Text("In ascolto da $nurseryName", style = MaterialTheme.typography.titleMedium)
                StreamingControls(
                    wantVideo = wantVideo,
                    wantTalkBack = wantTalkBack,
                    talking = talking,
                    onTalkingChange = onTalkingChange,
                    onStop = onStop,
                )
            }

            is TransportState.Failed -> {
                Text("Connessione non riuscita", style = MaterialTheme.typography.titleMedium)
                Text(stream.reason, style = MaterialTheme.typography.bodySmall)
                Button(onClick = onStart, modifier = Modifier.fillMaxWidth(), shape = PillShape) {
                    Text("Riprova")
                }
            }
        }
    }
}

/**
 * Le modalità di ascolto in una card sola, una riga con icona per ciascuna.
 *
 * Video e risposta si scelgono prima di avviare l'ascolto e sono nascoste
 * quando non servono. L'ascolto continuo è l'unico modo di sapere che il
 * bambino sta bene senza tenere l'app aperta; mentre è acceso l'ascolto a
 * richiesta sparisce: la sessione è già aperta, e due pulsanti che fanno la
 * stessa cosa in modo diverso confondono e basta.
 */
@Composable
private fun ModesCard(
    showStreamOptions: Boolean,
    wantVideo: Boolean,
    onWantVideoChange: (Boolean) -> Unit,
    wantTalkBack: Boolean,
    onWantTalkBackChange: (Boolean) -> Unit,
    continuous: Boolean,
    onContinuousChange: (Boolean) -> Unit,
) {
    val health by ContinuousListening.health.collectAsStateWithLifecycle()
    val since by ContinuousListening.since.collectAsStateWithLifecycle()

    val bad = continuous && (
        health == ContinuousListening.Health.LOST ||
            health == ContinuousListening.Health.NURSERY_GONE
        )

    SettingsCard {
        if (showStreamOptions) {
            SettingSwitch(
                title = "Anche il video",
                icon = Icons.Default.Videocam,
                description = "Accende la fotocamera. Al buio si vede poco e consuma batteria.",
                checked = wantVideo,
                onCheckedChange = onWantVideoChange,
            )
            SettingSwitch(
                title = "Poter rispondere",
                icon = Icons.Default.Mic,
                description = "Aggiunge il pulsante per parlare. " +
                    "Va scelto ora, dopo serve riaprire l'ascolto.",
                checked = wantTalkBack,
                onCheckedChange = onWantTalkBackChange,
            )
        }

        SettingSwitch(
            title = "Ascolto continuo",
            icon = Icons.Default.AllInclusive,
            description = "Tieni l'audio sempre aperto, anche a schermo spento e con l'app chiusa. " +
                "Tieni il telefono in carica.",
            checked = continuous,
            onCheckedChange = onContinuousChange,
        )

        // Lo stato dell'ascolto è la cosa che conta di questa riga: sta sotto
        // l'interruttore e cambia colore solo quando va male.
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = if (bad) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.Item),
            ) {
                Icon(
                    imageVector = when {
                        !continuous -> Icons.Default.HearingDisabled
                        bad -> Icons.Default.WarningAmber
                        else -> Icons.Default.Hearing
                    },
                    contentDescription = null,
                    tint = if (bad) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    if (!continuous) {
                        "Spento: ricevi solo gli avvisi"
                    } else {
                        when (health) {
                            ContinuousListening.Health.STARTING -> "Connessione…"
                            ContinuousListening.Health.LISTENING -> "Audio in arrivo dalla cameretta"
                            ContinuousListening.Health.RECOVERING -> "Riconnessione…"
                            ContinuousListening.Health.LOST -> "Audio interrotto. Controlla il Nursery Node."
                            ContinuousListening.Health.PAUSED -> "In pausa, un'altra app sta usando l'audio"
                            ContinuousListening.Health.NURSERY_GONE -> "Nursery Node scollegato"
                        }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (bad) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (continuous && since != 0L) {
            // Ricalcolato ogni minuto: un tempo fermo a "0 min" per tutta la
            // notte direbbe l'opposto di quello che deve dire.
            val now by produceState(System.currentTimeMillis(), since) {
                while (true) {
                    value = System.currentTimeMillis()
                    delay(60_000L)
                }
            }
            Text(
                "Attivo da ${elapsedSince(since, now)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun elapsedSince(startedAt: Long, now: Long): String {
    val minutes = ((now - startedAt) / 60_000L).coerceAtLeast(0)
    if (minutes < 60) return "$minutes min"
    return "${minutes / 60} h ${minutes % 60} min"
}

/**
 * Il grafico del Parent Node: quello del rilevatore, se il Nursery lo manda.
 *
 * Con il livello del rilevatore si vede la soglia vera, e quali suoni la
 * superano. Ma il grafico serve anche a dire se lo stream porta audio, e il
 * canale del livello può restare vivo mentre l'audio si è fermato: in quel
 * caso una curva che si muove rassicurerebbe proprio quando non deve. Quindi
 * vale solo finché arrivano anche i campioni audio; altrimenti si torna a
 * quello dello stream, che si ferma con lui.
 */
@Composable
private fun ParentLevelChart(showLevel: Boolean) {
    val streamHistory by StreamLevel.history.collectAsStateWithLifecycle()
    val streamLevel by StreamLevel.levelDb.collectAsStateWithLifecycle()
    val detectorHistory by DetectorLevel.history.collectAsStateWithLifecycle()
    val detectorLevel by DetectorLevel.levelDb.collectAsStateWithLifecycle()
    val threshold by DetectorLevel.thresholdDb.collectAsStateWithLifecycle()

    val now = System.currentTimeMillis()
    val audioFlowing = now - StreamLevel.lastFrameAtMs < FRESH_MS
    val detectorFlowing = now - DetectorLevel.lastAtMs < FRESH_MS
    val fromDetector = threshold != null && audioFlowing && detectorFlowing

    if (fromDetector) {
        LevelChart(history = detectorHistory, thresholdDb = threshold)
    } else {
        LevelChart(history = streamHistory)
    }

    if (!showLevel) return
    Text(
        if (fromDetector) {
            "Livello in cameretta: %.0f dBFS, soglia a %.0f".format(detectorLevel, threshold)
        } else {
            "Livello: %.0f dBFS".format(streamLevel)
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Oltre questo senza campioni, audio o del rilevatore, quel grafico non vale più. */
private const val FRESH_MS = 2_000L

/**
 * Il rilevamento del Nursery Node, regolato da qui.
 *
 * I cursori partono da quello che il Nursery annuncia e lo seguono: se lo
 * cambia qualcun altro, in cameretta o da un altro Parent, si spostano anche
 * qui. Ogni scelta manda tutte e tre le impostazioni, perché l'Hub le vuole
 * complete e perché così il Nursery non deve fondere niente.
 */
@Composable
private fun RemoteDetection(
    nurseryName: String,
    current: DetectionSettings,
    onChange: (DetectionSettings) -> Unit,
) {
    var sensitivity by remember { mutableStateOf(NoiseSensitivity.fromThresholdDb(current.thresholdDb).toFloat()) }
    var minDuration by remember { mutableStateOf(current.minDurationMs) }
    var cooldown by remember { mutableStateOf(current.cooldownMs) }

    LaunchedEffect(current) {
        sensitivity = NoiseSensitivity.fromThresholdDb(current.thresholdDb).toFloat()
        minDuration = current.minDurationMs
        cooldown = current.cooldownMs
    }

    fun send() = onChange(
        DetectionSettings(
            thresholdDb = NoiseSensitivity.toThresholdDb(sensitivity.toDouble()),
            minDurationMs = minDuration,
            cooldownMs = cooldown,
        ),
    )

    CollapsibleSection("Rilevamento di $nurseryName") {
        SettingsCard {
            DetectionControls(
                sensitivity = sensitivity,
                minDurationMs = minDuration,
                cooldownMs = cooldown,
                onSensitivityChange = { sensitivity = it },
                onSensitivityCommit = { send() },
                onMinDuration = { minDuration = it; send() },
                onCooldown = { cooldown = it; send() },
            )
        }
    }
}
