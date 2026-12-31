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

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.biagini.crylog.R
import it.biagini.crylog.core.ConnectionState

/**
 * La testata di una scheda: titolo grande, sottotitolo e stato dell'Hub.
 *
 * [titleContent] sostituisce il titolo quando il titolo stesso è una scelta
 * (il nome della cameretta, che con più Nursery Node apre l'elenco).
 */
@Composable
fun AppHeader(
    title: String,
    subtitle: String,
    connection: ConnectionState?,
    logo: Boolean = false,
    titleContent: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (logo) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_art),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(48.dp).clip(MaterialTheme.shapes.medium),
            )
        }

        Column(Modifier.weight(1f)) {
            if (titleContent != null) {
                titleContent()
            } else {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (connection != null) ConnectionDot(connection)
    }
}

/** Lo stato dell'Hub ridotto a quello che serve sapere di sfuggita. */
@Composable
private fun ConnectionDot(connection: ConnectionState) {
    val (label, container, content) = when (connection) {
        ConnectionState.Connected -> Triple(
            "Connesso",
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )
        ConnectionState.Connecting -> Triple(
            "Connessione…",
            MaterialTheme.colorScheme.amberContainer,
            MaterialTheme.colorScheme.onAmberContainer,
        )
        else -> Triple(
            "Offline",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
    }

    Surface(color = container, shape = PillShape) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = content,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
fun ConnectionBanner(connection: ConnectionState, onReconnect: () -> Unit) {
    val (label, showRetry) = when (connection) {
        ConnectionState.Connected -> "Connesso all'Hub" to false
        ConnectionState.Connecting -> "Connessione all'Hub in corso…" to false
        ConnectionState.Disconnected -> "Non connesso all'Hub" to true
        is ConnectionState.Failed -> "Hub non raggiungibile: ${connection.reason}" to true
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = when (connection) {
                ConnectionState.Connected -> MaterialTheme.colorScheme.tertiaryContainer
                ConnectionState.Connecting -> MaterialTheme.colorScheme.secondaryContainer
                else -> MaterialTheme.colorScheme.errorContainer
            },
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (showRetry) {
                FilledTonalButton(onClick = onReconnect) { Text("Riprova") }
            }
        }
    }
}
