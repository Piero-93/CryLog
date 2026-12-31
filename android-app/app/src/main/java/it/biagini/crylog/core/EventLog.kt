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

package it.biagini.crylog.core

/**
 * La cronologia mostrata nella sessione: gli eventi in tempo reale in cima,
 * quelli caricati dall'Hub sotto.
 *
 * Sta qui e non nel ViewModel perché sono due regole di ordinamento e di
 * limite, e si provano senza Android.
 */
object EventLog {

    /** Oltre questo numero la lista non serve a nessuno e pesa sulla schermata. */
    const val MAX_EVENTS = 50

    /** Un evento arrivato in tempo reale va in cima. */
    fun prepend(events: List<HubMessage>, message: HubMessage): List<HubMessage> =
        (listOf(message) + events).take(MAX_EVENTS)

    /**
     * Aggiunge in coda la cronologia dell'Hub, senza duplicare i rumori già visti.
     *
     * Gli eventi in tempo reale restano in cima: sono gli stessi, ma la
     * cronologia è ordinata e potrebbe non contenere ancora l'ultimo.
     */
    fun merge(events: List<HubMessage>, history: List<HubMessage.Noise>): List<HubMessage> {
        val liveIds = events.mapNotNull { (it as? HubMessage.Noise)?.id }.toSet()
        return (events + history.filter { it.id !in liveIds }).take(MAX_EVENTS)
    }
}

/** Cosa dire a chi ascolta quando l'Hub non ha potuto consegnare una busta di signaling. */
object SignalFailure {

    fun describe(reason: String): String = when (reason) {
        "offline" -> "Il Nursery Node non è collegato"
        "unknown_device" -> "Il Nursery Node non risulta più accoppiato"
        else -> "Il Nursery Node non è raggiungibile"
    }
}
