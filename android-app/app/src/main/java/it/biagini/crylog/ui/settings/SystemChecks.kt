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

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import it.biagini.crylog.core.Role
import it.biagini.crylog.hub.DeviceStore

/**
 * Le cose di sistema che, se mancano, fanno perdere gli avvisi.
 *
 * Prima ognuna era una card che decideva da sola se comparire. Ora lo stato sta
 * qui, in un posto solo, perché lo leggono in tre: la riga fissa in cima alla
 * prima scheda, il puntino sulla barra e l'elenco delle Impostazioni. Tre
 * letture indipendenti si sarebbero potute contraddire, e sparire "da sole"
 * quando il problema è risolto richiede proprio che sia una sola a saperlo.
 *
 * I permessi si concedono in finestre di sistema che non restituiscono nessun
 * risultato, quindi si ricontrollano al rientro nell'app ([rememberSystemChecks]).
 */
class SystemChecks internal constructor(private val context: Context) {
    private val store = DeviceStore(context)
    private val power = context.getSystemService(PowerManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    /**
     * Gli avvisi dichiarano `setBypassDnd`, ma Android lo concede solo a chi ha
     * l'accesso alle politiche di notifica: senza, la richiesta viene ignorata
     * in silenzio e l'avviso "nessuno sta monitorando" resta muto proprio di
     * notte, che è quando serve.
     *
     * **Va concesso prima**, non dopo: il bypass si fissa quando il canale viene
     * creato, e un canale che esiste già non si può aggiornare.
     */
    var dndGranted by mutableStateOf(readDnd())
        private set

    /**
     * Il servizio in foreground non basta: con l'ottimizzazione attiva il
     * sistema può congelare il processo a schermo spento, e un Nursery Node
     * congelato è collegato ma muto — l'Hub se ne accorge solo dopo novanta
     * secondi.
     */
    var batteryExempt by mutableStateOf(readBattery())
        private set

    /**
     * MIUI rifiuta di avviare il processo di un'app ferma per un broadcast — nei
     * log: `process is not permitted to auto start` — e una notifica push viene
     * consegnata esattamente così. Il risultato è che ad app chiusa **non arriva
     * nessun avviso**, in silenzio.
     *
     * Non c'è modo di leggere quel permesso da un'API pubblica: si può solo
     * chiederlo una volta e lasciare che l'utente lo tolga di mezzo. Per lo
     * stesso motivo compare solo sui telefoni dove il problema esiste.
     */
    var autostartPending by mutableStateOf(isXiaomi() && !store.autostartNoticeSeen)
        private set

    /** Il telefono è di quelli dove l'avvio automatico va concesso a mano. */
    val autostartApplies: Boolean = isXiaomi()

    /**
     * L'avvio automatico serve a chi riceve le push, cioè al Parent Node: il
     * Nursery Node le manda soltanto.
     */
    fun autostartMatters(role: Role): Boolean = role == Role.PARENT && autostartApplies

    /**
     * La batteria conta per il Nursery Node sempre, perché congela il
     * monitoraggio; per il Parent Node solo con l'ascolto continuo, perché le
     * push ad alta priorità arrivano anche in Doze e lo stream tenuto aperto
     * tutta la notte no.
     */
    fun batteryMatters(role: Role, continuousListening: Boolean): Boolean =
        role == Role.NURSERY || continuousListening

    /**
     * Qualcosa che fa perdere gli avvisi o fermare il monitoraggio: è ciò che
     * merita la riga fissa. Sul Parent Node la batteria non c'è, perché le push
     * passano comunque; sul Nursery Node c'è, perché senza di lei il
     * monitoraggio si congela.
     */
    fun losesAlerts(role: Role): Boolean = !dndGranted ||
        (autostartMatters(role) && autostartPending) ||
        (role == Role.NURSERY && !batteryExempt)

    /**
     * Tutto ciò che ha una riga da sistemare nelle Impostazioni: la regola del
     * puntino sulla barra. Sta qui, accanto a quella della riga fissa e a
     * quella dell'elenco, perché tre copie scritte a mano prima o poi
     * divergono e il puntino direbbe una cosa che l'elenco non conferma.
     */
    fun needsAttention(role: Role, continuousListening: Boolean): Boolean =
        losesAlerts(role) || (batteryMatters(role, continuousListening) && !batteryExempt)

    fun refresh() {
        dndGranted = readDnd()
        batteryExempt = readBattery()
    }

    fun markAutostartDone() {
        store.autostartNoticeSeen = true
        autostartPending = false
    }

    private fun readDnd(): Boolean = notifications?.isNotificationPolicyAccessGranted ?: true

    private fun readBattery(): Boolean =
        power?.isIgnoringBatteryOptimizations(context.packageName) ?: true

    /** Sulla Xiaomi c'è anche il risparmio di MIUI, che nessuna API permette di leggere. */
    val miuiBatteryNote: String =
        if (autostartApplies) " Su Xiaomi imposta anche Risparmio batteria su \"Nessuna restrizione\"." else ""

    fun openDndSettings() {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
    }

    /**
     * La richiesta diretta, o l'elenco delle app se il telefono non la offre.
     *
     * Alcune ROM tolgono la finestra di richiesta: meglio l'elenco da scorrere
     * che un pulsante che non fa niente.
     */
    fun requestBatteryExemption() {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            .setData(Uri.fromParts("package", context.packageName, null))
        val list = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)

        runCatching { context.startActivity(direct) }
            .recoverCatching { context.startActivity(list) }
    }

    /**
     * Apre la schermata dell'avvio automatico, o quella dell'app se non esiste.
     *
     * Il componente è interno a MIUI e può sparire con un aggiornamento: se non
     * si apre, meglio le impostazioni dell'app che un errore.
     */
    fun openAutostartSettings() {
        val miui = Intent().setComponent(
            ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity",
            ),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        runCatching { context.startActivity(miui) }
            .recoverCatching { context.startActivity(fallback) }
    }
}

@Composable
fun rememberSystemChecks(): SystemChecks {
    val context = LocalContext.current
    val checks = remember { SystemChecks(context) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { checks.refresh() }
    return checks
}

/** I produttori che spengono le app di loro iniziativa. */
internal fun isXiaomi(): Boolean {
    val brand = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
    return listOf("xiaomi", "redmi", "poco").any { it in brand }
}
