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

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Come è andata l'installazione, per chi sta guardando la card. */
sealed interface InstallOutcome {
    /** L'utente ha annullato la finestra di sistema: non è un errore. */
    data object Cancelled : InstallOutcome
    data class Failed(val message: String) : InstallOutcome
}

/**
 * Riceve dal sistema lo stato dell'installazione avviata da [AppUpdater].
 *
 * Il successo non passa di qui in modo visibile: l'aggiornamento sostituisce il
 * pacchetto e termina il processo.
 */
class InstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        Log.i(TAG, "installazione: stato $status $detail")

        when (status) {
            // Serve la conferma dell'utente: il sistema ci dà la sua finestra da aprire.
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirm == null) {
                    publish(InstallOutcome.Failed("Il sistema non ha mostrato la conferma."))
                    return
                }
                runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { publish(InstallOutcome.Failed("Non riesco ad aprire la conferma di sistema.")) }
            }

            PackageInstaller.STATUS_SUCCESS -> Unit

            // Android usa lo stesso stato per «ha annullato l'utente» e per «l'ha
            // bloccata un controllo di sicurezza» (su Xiaomi, Mi Protect): solo il
            // testo li distingue, e tacere il secondo lasciava la card ferma senza dire perché.
            PackageInstaller.STATUS_FAILURE_ABORTED ->
                if (detail.isBlank() || detail.contains("rejected", ignoreCase = true)) {
                    publish(InstallOutcome.Cancelled)
                } else {
                    publish(
                        InstallOutcome.Failed(
                            "Android ha interrotto l'installazione ($detail). " +
                                "Se il telefono ha mostrato un avviso di sicurezza, accettalo e riprova.",
                        ),
                    )
                }

            PackageInstaller.STATUS_FAILURE_CONFLICT,
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                publish(InstallOutcome.Failed("Questa copia di CryLog ha un'altra firma e non si può aggiornare (una build di debug?)."))

            PackageInstaller.STATUS_FAILURE_STORAGE ->
                publish(InstallOutcome.Failed("Spazio insufficiente per installare l'aggiornamento."))

            else -> publish(InstallOutcome.Failed("Installazione non riuscita${if (detail.isBlank()) "" else ": $detail"}."))
        }
    }

    companion object {
        private const val TAG = "InstallResult"

        private val _outcomes = MutableSharedFlow<InstallOutcome>(extraBufferCapacity = 4)
        val outcomes: SharedFlow<InstallOutcome> = _outcomes.asSharedFlow()

        private fun publish(outcome: InstallOutcome) {
            _outcomes.tryEmit(outcome)
        }
    }
}
