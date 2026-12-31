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

package it.biagini.crylog

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.biagini.crylog.ui.CryLogApp
import it.biagini.crylog.ui.CryLogTheme
import it.biagini.crylog.parent.AlertState

class MainActivity : ComponentActivity() {
    // Lo stesso ViewModel che la schermata ottiene con viewModel(): vivono entrambi nell'attività.
    private val viewModel: MainViewModel by viewModels()

    /**
     * Tornare nell'app zittisce l'avviso.
     *
     * Toccare la notifica la fa sparire senza passare dall'intento di
     * cancellazione — `setAutoCancel` rimuove e apre, e basta — quindi l'avviso
     * continuava a vibrare con la notifica ormai sparita e nessun comando
     * rimasto. Se sei qui a guardare lo schermo, l'avviso ha gia' funzionato.
     */
    override fun onResume() {
        super.onResume()
        AlertState.dismiss()
        // Aprire l'app è il momento giusto per chiedere all'Hub se c'è di meglio.
        viewModel.checkForUpdate()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CryLogTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()

                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    // Le schermate con la barra a schede si occupano da sole
                    // del bordo in basso: la barra di navigazione si estende
                    // fino alla barra dei gesti, e con il padding qui sotto
                    // resterebbe una striscia di un altro colore.
                    val direction = LocalLayoutDirection.current
                    val padding = if (state is UiState.Session) {
                        PaddingValues(
                            start = innerPadding.calculateStartPadding(direction),
                            top = innerPadding.calculateTopPadding(),
                            end = innerPadding.calculateEndPadding(direction),
                        )
                    } else {
                        innerPadding
                    }

                    CryLogApp(
                        viewModel = viewModel,
                        state = state,
                        modifier = Modifier.padding(padding),
                    )
                }
            }
        }
    }
}
