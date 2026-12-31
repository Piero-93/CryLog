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


package it.biagini.crylog.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.biagini.crylog.core.HubMessage
import it.biagini.crylog.core.HubProtocol
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** La cronologia degli eventi che l'Hub ha mandato a questo Parent Node. */
@Composable
fun EventsScreen(events: List<HubMessage>, modifier: Modifier = Modifier) {
    TabPage(modifier) {
        ScreenTitle("Eventi")

        // Tolti i messaggi che non sono eventi da mostrare, il resto si
        // raggruppa per giorno: la lista arriva dal più recente.
        val shown = events.filter { isShown(it) }
        val days = shown.groupBy { dayOf(eventMoment(it)) }

        if (shown.isEmpty()) {
            Text(
                "Nessun evento ricevuto.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            // Colonna semplice e non lazy: gli eventi sono al massimo
            // MainViewModel.MAX_EVENTS, e una lista lazy dentro una colonna che
            // scorre non può misurarsi.
            days.forEach { (day, dayEvents) ->
                Column(verticalArrangement = Arrangement.spacedBy(Space.Item)) {
                    // L'intestazione serve solo quando i giorni sono più di uno:
                    // con uno solo ripeterebbe quello che dice già l'orario.
                    if (days.size > 1) {
                        Text(
                            dayLabel(day),
                            modifier = Modifier.padding(start = 4.dp),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    ListGroup {
                        dayEvents.forEachIndexed { index, event ->
                            if (index > 0) ListDivider()
                            EventRow(event)
                        }
                    }
                }
            }
        }
    }
}

/** Solo ora e minuti se è di oggi, altrimenti anche il giorno. */
internal fun formatMoment(timestamp: Long): String {
    val moment = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault())
    val today = LocalDate.now(ZoneId.systemDefault())

    val pattern = if (moment.toLocalDate() == today) "HH:mm" else "d MMM, HH:mm"
    return moment.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
}

private fun eventMoment(event: HubMessage): Long? {
    val moment = when (event) {
        is HubMessage.Noise -> event.startedAt
        is HubMessage.NurseryOnline -> event.at
        is HubMessage.NurseryOffline -> event.lastSeen
        else -> null
    }
    return moment?.takeIf { it > 0 }
}

/**
 * Quali messaggi sono eventi da mostrare. Gli altri (il signaling) sono traffico
 * fra i telefoni; quelli senza orario (sessione, errori) finiscono sotto "Oggi".
 */
private fun isShown(event: HubMessage): Boolean =
    event is HubMessage.Noise || event is HubMessage.NurseryOnline ||
        event is HubMessage.NurseryOffline || event is HubMessage.Welcome ||
        event is HubMessage.Failure || event is HubMessage.Unsupported

private fun dayOf(moment: Long?): LocalDate =
    if (moment == null) {
        LocalDate.now(ZoneId.systemDefault())
    } else {
        Instant.ofEpochMilli(moment).atZone(ZoneId.systemDefault()).toLocalDate()
    }

private fun dayLabel(day: LocalDate): String {
    val today = LocalDate.now(ZoneId.systemDefault())
    return when (day) {
        today -> "Oggi"
        today.minusDays(1) -> "Ieri"
        else -> day.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.getDefault()))
            .replaceFirstChar { it.titlecase(Locale.getDefault()) }
    }
}

/** "3 min" di durata, dal minuto in su; sotto, i secondi. */
private fun formatDuration(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(1)
    return if (seconds < 60) "$seconds s" else "${seconds / 60} min"
}

@Composable
private fun EventRow(event: HubMessage) {
    val moment = eventMoment(event)

    val title = when (event) {
        is HubMessage.Noise -> "Rumore da ${event.nurseryName}"
        is HubMessage.NurseryOnline -> "${event.nurseryName} è online"
        is HubMessage.NurseryOffline -> when (event.reason) {
            "timeout" -> "${event.nurseryName} non risponde più"
            HubProtocol.REASON_STOPPED -> "${event.nurseryName} è stato fermato"
            else -> "${event.nurseryName} si è disconnesso"
        }
        is HubMessage.Welcome -> "Sessione avviata come ${event.name}"
        is HubMessage.Failure -> "Errore dall'Hub: ${event.code}"
        is HubMessage.Unsupported -> "Messaggio non riconosciuto: ${event.type}"
        // Il signaling e filtrato prima di arrivare qui: e traffico fra i due
        // telefoni, non un evento da mostrare.
        else -> return
    }

    // Il sottotitolo usa solo quello che l'evento porta davvero: l'orario, e per
    // un rumore anche la durata e il picco quando ci sono.
    val subtitle = when (event) {
        is HubMessage.Noise -> buildList {
            moment?.let { add(formatMoment(it)) }
            event.endedAt?.let { end -> add(formatDuration(end - event.startedAt)) }
            event.peakDb?.let { add("%.0f dB".format(it)) }
        }.joinToString(" · ").ifEmpty { null }
        else -> moment?.let { formatMoment(it) }
    }

    val icon: ImageVector
    val container: Color
    val content: Color
    when (event) {
        is HubMessage.Noise -> {
            icon = Icons.Default.VolumeUp
            container = MaterialTheme.colorScheme.amberContainer
            content = MaterialTheme.colorScheme.onAmberContainer
        }
        is HubMessage.NurseryOnline -> {
            icon = Icons.Default.Hearing
            container = MaterialTheme.colorScheme.tertiaryContainer
            content = MaterialTheme.colorScheme.onTertiaryContainer
        }
        is HubMessage.NurseryOffline, is HubMessage.Failure -> {
            icon = Icons.Default.WarningAmber
            container = MaterialTheme.colorScheme.errorContainer
            content = MaterialTheme.colorScheme.onErrorContainer
        }
        else -> {
            icon = Icons.Default.Info
            container = MaterialTheme.colorScheme.surfaceContainerHighest
            content = MaterialTheme.colorScheme.onSurfaceVariant
        }
    }

    ListRow(
        icon = icon,
        title = title,
        description = subtitle,
        iconContainer = container,
        iconContent = content,
    )
}
