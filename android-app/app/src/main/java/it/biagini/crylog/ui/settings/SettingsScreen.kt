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


package it.biagini.crylog.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import it.biagini.crylog.core.Role
import it.biagini.crylog.core.UpdateState
import it.biagini.crylog.ui.IconBadge
import it.biagini.crylog.ui.ListDivider
import it.biagini.crylog.ui.ListGroup
import it.biagini.crylog.ui.ListRow
import it.biagini.crylog.ui.ScreenTitle
import it.biagini.crylog.ui.Section
import it.biagini.crylog.ui.Space
import it.biagini.crylog.ui.TabPage
import it.biagini.crylog.ui.UpdateCard

/**
 * Le Impostazioni, uguali per Parent Node e Nursery Node.
 *
 * È una funzione sola perché le cose che contiene non dipendono dal ruolo: i
 * permessi di sistema, l'aggiornamento, il cambio di ruolo e lo scollegamento.
 * Quello che cambia fra i due ruoli arriva come parametro, in particolare gli
 * avvisi prima di un'azione che ferma qualcosa.
 *
 * @param role e [continuousListening] decidono quali righe servono: la regola
 *   sta in [SystemChecks], la stessa del puntino e della riga fissa.
 * @param batteryNote perché l'ottimizzazione della batteria conta per questo ruolo.
 * @param updateWarning se c'è, prima di scaricare un aggiornamento si chiede
 *   conferma: l'installazione ferma quello che il telefono sta facendo.
 * @param roleChangeWarning se c'è, il cambio di ruolo chiede conferma con
 *   questo testo.
 * @param unpairWarning il testo della conferma di Scollega; la conferma c'è sempre.
 */
@Composable
fun SettingsScreen(
    checks: SystemChecks,
    role: Role,
    continuousListening: Boolean,
    batteryNote: String,
    update: UpdateState,
    onInstallUpdate: () -> Unit,
    updateWarning: String?,
    roleChangeWarning: String?,
    onChangeRole: () -> Unit,
    unpairWarning: String,
    onUnpair: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmingRoleChange by rememberSaveable { mutableStateOf(false) }
    var confirmingUnpair by rememberSaveable { mutableStateOf(false) }

    TabPage(modifier) {
        ScreenTitle("Impostazioni")

        Section("Da sistemare") {
            ListGroup {
                StatusRow(
                    title = "Non disturbare",
                    ok = checks.dndGranted,
                    okText = "Gli avvisi suonano anche a telefono silenzioso.",
                    problemText = "Con il Non disturbare acceso gli avvisi restano muti.",
                    actionLabel = "Consenti gli avvisi",
                    onAction = checks::openDndSettings,
                )

                if (checks.batteryMatters(role, continuousListening)) {
                    ListDivider()
                    StatusRow(
                        title = "Batteria",
                        ok = checks.batteryExempt,
                        okText = "CryLog non è limitato dall'ottimizzazione della batteria.",
                        problemText = batteryNote + checks.miuiBatteryNote,
                        actionLabel = "Consenti",
                        onAction = checks::requestBatteryExemption,
                    )
                }

                if (checks.autostartMatters(role)) {
                    ListDivider()
                    StatusRow(
                        title = "Avvio automatico",
                        ok = !checks.autostartPending,
                        okText = "Segnato come concesso. Android non permette di verificarlo.",
                        problemText = "Su questo telefono gli avvisi ad app chiusa arrivano solo " +
                            "se CryLog ha l'avvio automatico. Senza, non ricevi nulla e non " +
                            "te ne accorgi.",
                        actionLabel = "Apri le impostazioni",
                        onAction = checks::openAutostartSettings,
                        // Android non dice se l'avvio automatico è concesso: la
                        // schermata di sistema deve restare raggiungibile anche
                        // dopo aver segnato "Fatto", per toglierlo se serve.
                        reopenWhenOk = true,
                        secondaryLabel = if (checks.autostartPending) "Fatto" else null,
                        onSecondary = checks::markAutostartDone,
                    )
                }
            }
        }

        Section("App") {
            val context = LocalContext.current
            val version = remember {
                runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0).versionName
                }.getOrNull()
            }

            ListGroup {
                ListRow(
                    icon = Icons.Default.SystemUpdate,
                    title = "Versione installata",
                    description = if (update is UpdateState.None) "Nessun aggiornamento da installare." else null,
                    trailing = {
                        // Il numero in un chip: è un'etichetta, non un valore da
                        // confrontare con le righe che gli stanno sopra.
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                version ?: "sconosciuta",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    },
                )
            }

            UpdateCard(state = update, onInstall = onInstallUpdate, warning = updateWarning)
        }

        Section("Dispositivo") {
            ListGroup {
                ListRow(
                    icon = Icons.Default.SwapHoriz,
                    title = "Cambia ruolo",
                    onClick = { if (roleChangeWarning != null) confirmingRoleChange = true else onChangeRole() },
                )
                ListDivider()
                ListRow(
                    icon = Icons.Default.LinkOff,
                    title = "Scollega",
                    destructive = true,
                    onClick = { confirmingUnpair = true },
                )
            }
        }
    }

    if (confirmingRoleChange && roleChangeWarning != null) {
        AlertDialog(
            onDismissRequest = { confirmingRoleChange = false },
            title = { Text("Cambiare ruolo?") },
            text = { Text(roleChangeWarning) },
            confirmButton = {
                TextButton(onClick = {
                    confirmingRoleChange = false
                    onChangeRole()
                }) { Text("Continua") }
            },
            dismissButton = {
                TextButton(onClick = { confirmingRoleChange = false }) { Text("Annulla") }
            },
        )
    }

    if (confirmingUnpair) {
        AlertDialog(
            onDismissRequest = { confirmingUnpair = false },
            title = { Text("Scollegare il dispositivo?") },
            text = { Text(unpairWarning) },
            confirmButton = {
                TextButton(onClick = {
                    confirmingUnpair = false
                    onUnpair()
                }) { Text("Scollega") }
            },
            dismissButton = {
                TextButton(onClick = { confirmingUnpair = false }) { Text("Annulla") }
            },
        )
    }
}

/**
 * Una riga con lo stato di una cosa da sistemare.
 *
 * L'icona non è l'unica a dirlo: il testo cambia, e l'azione compare solo
 * finché serve. Una riga a posto resta nell'elenco, così si vede che è stata
 * controllata e non solo che manca da qualche parte.
 */
@Composable
private fun StatusRow(
    title: String,
    ok: Boolean,
    okText: String,
    problemText: String,
    actionLabel: String,
    onAction: () -> Unit,
    reopenWhenOk: Boolean = false,
    secondaryLabel: String? = null,
    onSecondary: () -> Unit = {},
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Il cerchio colorato si aggiunge all'icona e al testo, non li sostituisce:
        // chi non distingue verde e rosso ha comunque la forma e le parole.
        IconBadge(
            icon = if (ok) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
            container = if (ok) {
                MaterialTheme.colorScheme.tertiaryContainer
            } else {
                MaterialTheme.colorScheme.errorContainer
            },
            content = if (ok) {
                MaterialTheme.colorScheme.onTertiaryContainer
            } else {
                MaterialTheme.colorScheme.onErrorContainer
            },
            modifier = Modifier.semantics { contentDescription = if (ok) "A posto" else "Da sistemare" },
        )

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.Tight)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                if (ok) okText else problemText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!ok || reopenWhenOk) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.Tight)) {
                    // A riga a posto il pulsante resta ma più discreto: non è
                    // più quello che si deve toccare.
                    if (ok) {
                        TextButton(onClick = onAction) { Text(actionLabel) }
                    } else {
                        FilledTonalButton(onClick = onAction) { Text(actionLabel) }
                    }
                    if (secondaryLabel != null) {
                        TextButton(onClick = onSecondary) { Text(secondaryLabel) }
                    }
                }
            }
        }
    }
}
