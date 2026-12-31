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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import it.biagini.crylog.core.UpdateState

/**
 * L'aggiornamento dell'app, quando l'Hub ne offre uno più nuovo.
 *
 * [warning] è per chi ha qualcosa da perdere nell'installazione: se c'è, prima
 * di scaricare si chiede conferma. Un Nursery Node che sorveglia si ferma
 * durante l'aggiornamento, e l'utente deve saperlo prima, non dall'allarme.
 */
@Composable
fun UpdateCard(
    state: UpdateState,
    onInstall: () -> Unit,
    modifier: Modifier = Modifier,
    warning: String? = null,
) {
    var confirming by rememberSaveable { mutableStateOf(false) }

    val start = { if (warning != null) confirming = true else onInstall() }

    when (state) {
        UpdateState.None -> Unit

        is UpdateState.Available -> NoticeCard(
            text = "È disponibile la versione ${state.release.version}.",
            modifier = modifier,
        ) {
            Button(onClick = start) { Text("Scarica e installa") }
        }

        is UpdateState.Downloading -> NoticeCard(
            text = "Scarico la versione ${state.release.version}… ${state.percent}%",
            modifier = modifier,
        ) {
            LinearProgressIndicator(
                progress = { state.percent / 100f },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        is UpdateState.Installing -> NoticeCard(
            text = "Installazione della versione ${state.release.version}. " +
                "Conferma nella finestra di sistema.",
            modifier = modifier,
        )

        is UpdateState.Failed -> NoticeCard(
            text = state.message,
            severe = true,
            modifier = modifier,
        ) {
            // Senza una versione da riprovare resta solo il messaggio: il
            // prossimo controllo, all'apertura, rimette la card.
            if (state.release != null) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.Tight)) {
                    Button(onClick = start) { Text("Riprova") }
                }
            }
        }
    }

    if (confirming && warning != null) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Aggiornare adesso?") },
            text = { Text(warning) },
            confirmButton = {
                TextButton(onClick = { confirming = false; onInstall() }) { Text("Aggiorna") }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text("Annulla") }
            },
        )
    }
}

/**
 * C'è un aggiornamento che l'utente può far partire da qui.
 *
 * Serve al puntino sulla barra: lo scaricamento e l'installazione in corso non
 * chiedono niente, e un errore senza versione da riprovare non ha nessuna
 * azione da offrire.
 */
val UpdateState.canBeInstalled: Boolean
    get() = this is UpdateState.Available || (this is UpdateState.Failed && release != null)
