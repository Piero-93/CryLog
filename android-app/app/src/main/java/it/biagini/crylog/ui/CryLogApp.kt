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

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import it.biagini.crylog.MainViewModel
import it.biagini.crylog.UiState
import it.biagini.crylog.core.PairingCode
import it.biagini.crylog.core.Role
import it.biagini.crylog.ui.parent.ParentScreen
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.LocalContentColor

@Composable
fun CryLogApp(
    viewModel: MainViewModel,
    state: UiState,
    modifier: Modifier = Modifier,
) {
    when (state) {
        is UiState.ChangingRole -> {
            BackHandler(enabled = !state.inProgress) { viewModel.cancelRoleChange() }
            RoleForm(
                title = "Cambia ruolo",
                subtitle = "Il dispositivo resta accoppiato, non serve un codice nuovo.",
                initialRole = state.current,
                initialName = state.name,
                inProgress = state.inProgress,
                error = state.error,
                confirmLabel = "Applica",
                onConfirm = viewModel::applyRoleChange,
                onBack = viewModel::cancelRoleChange,
                backLabel = "Annulla",
                modifier = modifier,
            )
        }

        is UiState.Connect -> ConnectForm(state, viewModel::submitConnection, modifier)

        is UiState.ChoosingRole -> {
            BackHandler(enabled = !state.inProgress) { viewModel.backToConnect() }
            RoleForm(
                title = "Che ruolo ha questo telefono?",
                subtitle = "Lo si può cambiare quando vuoi, senza rifare il pairing.",
                initialRole = null,
                initialName = "",
                inProgress = state.inProgress,
                error = state.error,
                confirmLabel = "Collega",
                onConfirm = viewModel::pair,
                onBack = { viewModel.backToConnect() },
                backLabel = "Indietro",
                modifier = modifier,
            )
        }

        is UiState.Session -> when (state.role) {
            Role.NURSERY -> NurseryScreen(
                viewModel = viewModel,
                deviceName = state.deviceName,
                onUnpair = viewModel::unpair,
                onChangeRole = viewModel::changeRole,
                modifier = modifier,
            )

            Role.PARENT -> ParentScreen(
                viewModel = viewModel,
                state = state,
                onReconnect = viewModel::connect,
                onChangeRole = viewModel::changeRole,
                onUnpair = viewModel::unpair,
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun RoleCard(
    title: String,
    description: String,
    onClick: () -> Unit,
    selected: Boolean? = null,
) {
    // Quando c'e' una scelta in corso la carta la mostra da se': un pallino
    // acceso e il colore che cambia dicono in un colpo d'occhio quello che una
    // riga "Scelto: ..." sotto costringeva a leggere.
    val chosen = selected == true

    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (chosen) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
        ),
        border = if (chosen) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (selected != null) {
                RadioButton(selected = chosen, onClick = onClick)
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Text(description, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/**
 * Indirizzo dell'Hub e codice, insieme.
 *
 * Si chiedono nella stessa schermata perché si leggono dalla stessa pagina:
 * chi sta configurando ha davanti l'indirizzo e il codice appena generato.
 * L'indirizzo però è permanente e il codice usa e getta, quindi quando l'Hub è
 * già noto sta in una riga sola e il campo torna solo se serve cambiarlo.
 */
@Composable
private fun ConnectForm(
    state: UiState.Connect,
    onSubmit: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var hubUrl by rememberSaveable { mutableStateOf(state.hubUrl) }
    var code by rememberSaveable { mutableStateOf("") }
    var editingHub by rememberSaveable { mutableStateOf(state.hubUrl.isBlank()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Space.Screen),
        verticalArrangement = Arrangement.spacedBy(Space.Section),
    ) {
        AppHeader(title = "CryLog", subtitle = "", connection = null, logo = true)

        Column(verticalArrangement = Arrangement.spacedBy(Space.Tight)) {
            Text("Collega all'Hub", style = MaterialTheme.typography.headlineSmall)
            Text(
                "L'Hub è il servizio che hai in casa: mette in contatto i due telefoni " +
                    "e tiene l'audio dentro la tua rete.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (editingHub) {
            OutlinedTextField(
                value = hubUrl,
                onValueChange = { hubUrl = it },
                label = { Text("Indirizzo dell'Hub") },
                placeholder = {
                    // Piu' chiaro del testo normale: a piena opacita' sembrava un
                    // indirizzo gia' scritto, e non si capiva se andasse cancellato.
                    Text(
                        "https://crylog.tuo-tailnet.ts.net",
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                    )
                },
                supportingText = { Text("Si chiede una volta sola") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.Item),
            ) {
                Text(
                    hubUrl,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { editingHub = true }) { Text("Cambia") }
            }
        }

        Section("Codice di pairing") {
            PairingCodeField(value = code, onValueChange = { code = it })
            Text(
                "Otto caratteri. Li generi dalla pagina dell'Hub.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(Space.Item)) {
            if (state.error != null) {
                NoticeCard(text = pairingError(state.error), severe = true)
            }

            Button(
                onClick = { onSubmit(hubUrl, PairingCode.format(code)) },
                enabled = !state.checking && hubUrl.isNotBlank() && PairingCode.isComplete(code),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.checking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = LocalContentColor.current,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text("Avanti")
                }
            }
        }
    }
}

/**
 * Che telefono è questo, e come si chiama.
 *
 * Una schermata sola per due momenti: la scelta iniziale e il cambio
 * successivo. Il ruolo viene per ultimo perché l'Hub lo accetta nella
 * richiesta di pairing — basta mandargli tutto insieme alla fine invece di
 * deciderlo all'inizio — e perché il nome predefinito dipende da lui.
 */
@Composable
private fun RoleForm(
    title: String,
    subtitle: String,
    initialRole: Role?,
    initialName: String,
    inProgress: Boolean,
    error: String?,
    confirmLabel: String,
    onConfirm: (Role, String) -> Unit,
    onBack: () -> Unit,
    backLabel: String,
    modifier: Modifier = Modifier,
) {
    var role by rememberSaveable { mutableStateOf(initialRole) }
    var name by rememberSaveable { mutableStateOf(initialName) }
    var nameTouched by rememberSaveable { mutableStateOf(initialName.isNotBlank()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Space.Screen),
        verticalArrangement = Arrangement.spacedBy(Space.Section),
    ) {
        AppHeader(title = "CryLog", subtitle = "", connection = null, logo = true)

        Column(verticalArrangement = Arrangement.spacedBy(Space.Tight)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(Space.Item)) {
            RoleCard(
                title = "Nursery Node",
                description = "Resta nella cameretta e avvisa quando sente un rumore.",
                onClick = {
                    role = Role.NURSERY
                    // Il nome scritto a mano non si tocca: sovrascriverlo
                    // butterebbe via quello che l'utente ha appena deciso.
                    if (!nameTouched) name = "Cameretta"
                },
                selected = role == Role.NURSERY,
            )
            RoleCard(
                title = "Parent Node",
                description = "Resta con te e riceve gli avvisi.",
                onClick = {
                    role = Role.PARENT
                    if (!nameTouched) name = "Telefono"
                },
                selected = role == Role.PARENT,
            )
        }

        OutlinedTextField(
            value = name,
            onValueChange = { name = it; nameTouched = true },
            label = { Text("Nome del dispositivo") },
            placeholder = { Text("Come lo vedrai negli avvisi") },
            singleLine = true,
            enabled = role != null,
            modifier = Modifier.fillMaxWidth(),
        )

        Column(verticalArrangement = Arrangement.spacedBy(Space.Item)) {
            if (error != null) {
                NoticeCard(text = pairingError(error), severe = true)
            }

            Button(
                onClick = { role?.let { onConfirm(it, name.trim()) } },
                enabled = !inProgress && role != null && name.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (inProgress) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = LocalContentColor.current,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text(confirmLabel)
                }
            }

            TextButton(onClick = onBack) { Text(backLabel) }
        }
    }
}

private fun pairingError(code: String): String = when (code) {
    "unknown_code" -> "Codice non riconosciuto. Controlla di averlo copiato bene."
    "already_used" -> "Codice già usato. Generane un altro dall'Hub."
    "expired" -> "Codice scaduto. Generane uno nuovo dall'Hub."
    "invalid_code_format" -> "Il codice è di otto caratteri."
    "invalid_name" -> "Il nome non può essere vuoto."
    "invalid_role" -> "Ruolo non riconosciuto dall'Hub."
    "unauthorized" -> "L'Hub non riconosce questo dispositivo. Scollegalo e rifai il pairing."
    else -> "Pairing fallito: $code"
}
