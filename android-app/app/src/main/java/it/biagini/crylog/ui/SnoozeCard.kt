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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import it.biagini.crylog.core.AlertSnooze
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/**
 * L'ora corrente, che si rinfresca da sola alla scadenza della sospensione.
 *
 * Chi mostra lo stato "sospeso" (la card qui sotto e la riga in cima alla
 * prima scheda) torna da solo allo stato normale alla scadenza, senza
 * polling: un solo risveglio, all'ora giusta.
 */
@Composable
private fun rememberNow(mutedUntil: Long): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(mutedUntil) {
        now = System.currentTimeMillis()
        val remaining = mutedUntil - now
        if (remaining > 0) {
            // Il secondo in più copre il ritardo fra l'orologio dei ritardi e
            // quello del telefono: senza, la card potrebbe restare "sospesa".
            delay(remaining + 1_000)
            now = System.currentTimeMillis()
        }
    }
    return now
}

/** Vero finché la sospensione degli avvisi è attiva. */
@Composable
fun rememberIsMuted(mutedUntil: Long): Boolean = AlertSnooze.isMuted(mutedUntil, rememberNow(mutedUntil))

/** L'ora di fine sospensione, scritta come la scrive il telefono. */
fun formatMutedUntil(mutedUntil: Long): String =
    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(mutedUntil))

/**
 * Sospende gli avvisi di rumore di questo Parent Node, per un tempo.
 *
 * Lo stato sospeso occupa un posto ben visibile e non una riga nelle
 * impostazioni: un silenzio di cui ci si dimentica è l'unico modo in cui
 * questa funzione può far male, e la scadenza automatica non basta se nessuno
 * vede che c'è.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SnoozeCard(
    mutedUntil: Long,
    onSnooze: (AlertSnooze.Option) -> Unit,
    onResume: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val now = rememberNow(mutedUntil)

    if (AlertSnooze.isMuted(mutedUntil, now)) {
        val until = formatMutedUntil(mutedUntil)
        NoticeCard(
            text = "Avvisi di rumore sospesi fino alle $until. " +
                "Il Nursery Node fermato o sparito ti avvisa comunque.",
            modifier = modifier,
        ) {
            FilledTonalButton(onClick = onResume) { Text("Riattiva") }
        }
        return
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(Space.Item)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.Item),
            ) {
                IconBadge(
                    icon = Icons.Default.NotificationsOff,
                    container = MaterialTheme.colorScheme.secondaryContainer,
                    content = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text("Non ricevere gli avvisi di rumore per", style = MaterialTheme.typography.titleSmall)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Space.Tight),
                verticalArrangement = Arrangement.spacedBy(Space.Tight),
            ) {
                AlertSnooze.Option.entries.forEach { option ->
                    FilterChip(
                        selected = false,
                        onClick = { onSnooze(option) },
                        label = { Text(option.label) },
                        leadingIcon = {
                            Icon(Icons.Default.Snooze, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize))
                        },
                        border = null,
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        ),
                    )
                }
            }
        }
    }
}
