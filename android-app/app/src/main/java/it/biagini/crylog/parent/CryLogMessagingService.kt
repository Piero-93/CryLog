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

package it.biagini.crylog.parent

import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import it.biagini.crylog.core.HubProtocol
import it.biagini.crylog.core.NurseryChoice
import it.biagini.crylog.core.Role
import it.biagini.crylog.hub.DeviceStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

/**
 * Riceve le push quando l'app è chiusa o il telefono dorme.
 *
 * È l'unico percorso che sopravvive al Doze: senza, di notte il Parent Node
 * non saprebbe nulla finché qualcuno non riapre l'app — cioè proprio quando
 * servirebbe di più.
 */
class CryLogMessagingService : FirebaseMessagingService() {

    override fun onMessageReceived(message: RemoteMessage) {
        val store = DeviceStore(this)
        if (store.role != Role.PARENT) return

        when (message.data["type"]) {
            "noise" -> {
                val eventId = message.data["eventId"] ?: return

                // La push arriva comunque, per scelta: l'Hub non sa chi ha
                // sospeso gli avvisi. Si scarta qui, senza notifica né vibrazione.
                if (store.alertsMuted) {
                    Log.d(TAG, "avviso sospeso, push scartata")
                    return
                }

                // Se il WebSocket ha già consegnato questo evento, la push è
                // arrivata seconda e non deve far vibrare una seconda volta.
                if (!SeenEvents.markSeen(eventId)) {
                    Log.d(TAG, "evento $eventId già visto, push ignorata")
                    return
                }

                // La preferenza vale anche qui: ad app chiusa l'avviso faceva
                // un impulso solo, perche' questo percorso non la leggeva
                // proprio — ed e' il caso in cui insistere serve di piu'.
                AlertNotifier(this).notifyNoise(eventId, untilDismissed = store.insistOnAlert)
                Alerter(applicationContext, alertScope).alert(
                    vibrate = store.vibrateOnAlert,
                    flash = store.flashOnAlert,
                    untilDismissed = store.insistOnAlert,
                )
            }

            // Più grave di un rumore: da questo momento nessuno sta
            // sorvegliando, e senza push il genitore lo scoprirebbe domattina.
            "nursery-offline" -> {
                val nurseryId = message.data["nurseryId"] ?: return

                // La stessa regola dell'app aperta e dell'ascolto continuo, in
                // [NurseryChoice]: un altro Nursery Node che si spegne non è
                // quello che ascolto, e svegliare qualcuno per lui è un falso
                // allarme. Prima di markSeen, o la push scarterebbe poi quella
                // vera.
                if (!NurseryChoice.concerns(store.preferredNurseryId, nurseryId)) {
                    Log.w(TAG, "nursery offline senza una cameretta scelta o di un altro Nursery Node, push ignorata")
                    return
                }
                if (!SeenEvents.markSeen("offline:$nurseryId")) return

                val reason = message.data["reason"]
                if (reason == HubProtocol.REASON_STOPPED) {
                    AlertNotifier(this).notifyNurseryStopped()
                    return
                }

                AlertNotifier(this).notifyNurseryGone(reason)
                Alerter(applicationContext, alertScope).alert(
                    vibrate = store.vibrateOnAlert,
                    flash = store.flashOnAlert,
                    untilDismissed = store.insistOnAlert,
                )
            }

            else -> Log.d(TAG, "push di tipo sconosciuto, ignorata")
        }
    }

    /**
     * Il token cambia da solo: reinstallazione, ripristino da backup, pulizia
     * dei dati. Va salvato subito: se c'e' una connessione aperta parte
     * adesso, altrimenti alla prossima.
     */
    override fun onNewToken(token: String) {
        Log.i(TAG, "nuovo token FCM")
        PushToken.onRenewed(DeviceStore(this), token)
    }

    private companion object {
        const val TAG = "CryLogPush"

        /**
         * Lo scope dell'avviso non puo' essere quello del servizio.
         *
         * Un `FirebaseMessagingService` vive il tempo di consegnare il
         * messaggio: legare il ciclo dell'avviso al suo scope significava
         * cancellarlo pochi istanti dopo averlo avviato, e infatti ad app
         * chiusa si vedeva un lampo solo. Questo vive quanto il processo — che
         * e' comunque il limite oltre il quale il sistema puo' fermarci.
         */
        val alertScope = CoroutineScope(SupervisorJob())
    }
}
