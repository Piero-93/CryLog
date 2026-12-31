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

package it.biagini.crylog.hub

import android.util.Log
import it.biagini.crylog.core.UpdateState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * L'aggiornamento dell'app dall'Hub: controllo, download, verifica, consegna al sistema.
 *
 * Non possiede il [HubClient]: lo riceve dal ViewModel, che resta il suo
 * proprietario, e lo usa solo per le richieste HTTP.
 */
class AppUpdateController(
    private val scope: CoroutineScope,
    private val store: DeviceStore,
    private val client: HubClient,
    private val updater: AppUpdater,
) {

    private val _state = MutableStateFlow<UpdateState>(UpdateState.None)

    /** Se l'Hub offre una versione più nuova, e a che punto è l'installazione. */
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    init {
        // Un'installazione riuscita termina il processo prima di poter pulire.
        updater.cleanup()

        scope.launch {
            InstallResultReceiver.outcomes.collect { outcome ->
                val release = when (val current = _state.value) {
                    is UpdateState.Installing -> current.release
                    is UpdateState.Failed -> current.release
                    else -> return@collect
                }
                updater.cleanup()
                _state.value = when (outcome) {
                    // L'utente ha cambiato idea: la card resta, non è un errore.
                    InstallOutcome.Cancelled -> release?.let { UpdateState.Available(it) } ?: UpdateState.None
                    is InstallOutcome.Failed -> UpdateState.Failed(release, outcome.message)
                }
            }
        }
    }

    /**
     * Chiede all'Hub se ha un APK più nuovo di questo.
     *
     * Parte all'apertura dell'app e non blocca nulla: un Hub che non risponde,
     * o che non porta nessun APK, non deve farsi notare. Non c'è un limite di
     * frequenza: è una richiesta di poche righe al proprio Hub, e un limite
     * nascondeva la card per minuti proprio dopo aver aggiornato l'Hub.
     */
    fun checkForUpdate() {
        val url = store.hubUrl ?: return
        val token = store.deviceToken ?: return
        if (!store.isPaired) return
        // Non si disturba un download o un'installazione in corso.
        if (_state.value !is UpdateState.None) return

        scope.launch {
            client.latestApp(url, token)
                .onSuccess { release ->
                    if (release != null && release.isNewerThan(updater.installedVersionCode) &&
                        _state.value is UpdateState.None
                    ) {
                        _state.value = UpdateState.Available(release)
                    }
                }
                .onFailure { Log.d(TAG, "controllo aggiornamenti: ${it.message}") }
        }
    }

    /** Scarica l'APK, lo controlla e lo consegna al sistema. */
    fun installUpdate() {
        val release = when (val current = _state.value) {
            is UpdateState.Available -> current.release
            is UpdateState.Failed -> current.release ?: return
            else -> return
        }
        val url = store.hubUrl ?: return
        val token = store.deviceToken ?: return

        if (!updater.canInstall()) {
            _state.value = UpdateState.Failed(
                release,
                "Per installare serve il permesso «Installa app sconosciute» per CryLog. " +
                    "Concedilo e tocca di nuovo.",
            )
            updater.openInstallPermissionSettings()
            return
        }

        scope.launch {
            _state.value = UpdateState.Downloading(release, 0)
            val file = updater.prepare()

            var lastPercent = 0
            val downloaded = client.downloadApp(url, token, file) { received ->
                val percent = (received * 100 / release.size).toInt().coerceIn(0, 100)
                if (percent != lastPercent) {
                    lastPercent = percent
                    _state.value = UpdateState.Downloading(release, percent)
                }
            }
            if (downloaded.isFailure) {
                updater.cleanup()
                _state.value = UpdateState.Failed(release, "Download non riuscito: ${downloaded.exceptionOrNull()?.message}.")
                return@launch
            }

            val problem = updater.verify(release)
            if (problem != null) {
                updater.cleanup()
                _state.value = UpdateState.Failed(release, problem)
                return@launch
            }

            _state.value = UpdateState.Installing(release)
            runCatching { updater.install() }.onFailure {
                Log.e(TAG, "installazione non avviata", it)
                updater.cleanup()
                _state.value = UpdateState.Failed(release, "Non riesco ad avviare l'installazione: ${it.message}.")
            }
        }
    }

    private companion object {
        // Lo stesso tag di prima dell'estrazione, perché i log restino cercabili.
        const val TAG = "CryLogViewModel"
    }
}
