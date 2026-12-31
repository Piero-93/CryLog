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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
        Text("Eventi", style = MaterialTheme.typography.headlineSmall)

        if (events.isEmpty()) {
            Text(
                "Nessun evento ricevuto.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            // Colonna semplice e non lazy: gli eventi sono al massimo
            // MainViewModel.MAX_EVENTS, e una lista lazy dentro una colonna che
            // scorre non può misurarsi.
            Column(verticalArrangement = Arrangement.spacedBy(Space.Tight)) {
                events.forEach { event -> EventRow(event) }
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

@Composable
private fun EventRow(event: HubMessage) {
    val moment = when (event) {
        is HubMessage.Noise -> event.startedAt
        is HubMessage.NurseryOnline -> event.at
        is HubMessage.NurseryOffline -> event.lastSeen
        else -> null
    }

    val text = when (event) {
        is HubMessage.Noise -> {
            val level = event.peakDb?.let { " (%.0f dB)".format(it) }.orEmpty()
            "Rumore da ${event.nurseryName}$level"
        }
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

    val icon = when (event) {
        is HubMessage.Noise -> Icons.Default.VolumeUp
        is HubMessage.NurseryOnline -> Icons.Default.Hearing
        is HubMessage.NurseryOffline -> Icons.Default.WarningAmber
        else -> Icons.Default.Info
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (event is HubMessage.NurseryOffline) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(20.dp),
            )
            Text(text, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            if (moment != null && moment > 0) {
                Text(
                    formatMoment(moment),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
