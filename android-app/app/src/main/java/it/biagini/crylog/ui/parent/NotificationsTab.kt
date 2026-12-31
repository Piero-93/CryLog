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

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import it.biagini.crylog.core.AlertSnooze
import it.biagini.crylog.ui.SettingSwitch
import it.biagini.crylog.ui.SettingsCard
import it.biagini.crylog.ui.Section
import it.biagini.crylog.ui.ScreenTitle
import it.biagini.crylog.ui.SnoozeCard
import it.biagini.crylog.ui.TabPage

/**
 * Come e quando il Parent Node ti avvisa.
 *
 * Sospendere gli avvisi e scegliere come suonano stanno insieme perché sono
 * la stessa domanda: cosa succede quando il Nursery Node sente un rumore.
 */
@Composable
fun NotificationsTab(
    mutedUntil: Long,
    onSnooze: (AlertSnooze.Option) -> Unit,
    onResume: () -> Unit,
    vibrate: Boolean,
    onVibrateChange: (Boolean) -> Unit,
    flash: Boolean,
    onFlashChange: (Boolean) -> Unit,
    insist: Boolean,
    onInsistChange: (Boolean) -> Unit,
    onTest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TabPage(modifier) {
        ScreenTitle("Notifiche")

        SnoozeCard(mutedUntil = mutedUntil, onSnooze = onSnooze, onResume = onResume)

        Section("Come avvisare") {
            SettingsCard {
                SettingSwitch(
                    title = "Vibrazione",
                    icon = Icons.Default.Vibration,
                    checked = vibrate,
                    onCheckedChange = onVibrateChange,
                )
                SettingSwitch(
                    title = "Lampeggio del flash",
                    icon = Icons.Default.FlashOn,
                    description = "Utile a telefono silenzioso o a faccia in giù",
                    checked = flash,
                    onCheckedChange = onFlashChange,
                )
                SettingSwitch(
                    title = "Ripeti finché non lo vedo",
                    icon = Icons.Default.Repeat,
                    description = "Ogni tre secondi finché non scarti la notifica, " +
                        "al massimo per cinque minuti",
                    checked = insist,
                    onCheckedChange = onInsistChange,
                )
            }

            FilledTonalButton(
                onClick = onTest,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(20.dp))
                Text("Prova l'avviso", modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}
