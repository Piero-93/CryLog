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

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * Sospendere gli avvisi di rumore su un Parent Node, per un tempo.
 *
 * Si ricorda **un istante di scadenza**, non un interruttore: sapere se gli
 * avvisi sono sospesi è un confronto con l'ora. Non serve un timer né un
 * servizio acceso, e un silenzio dimenticato non resta mai: su un baby
 * monitor è il guasto peggiore, perché nessuno se ne accorge.
 */
object AlertSnooze {

    enum class Option(val label: String) {
        HOUR_1("1 ora"),
        HOURS_4("4 ore"),
        HOURS_8("8 ore"),
        TOMORROW("Fino a domani"),
    }

    /** "Domani" è la mattina, non fra ventiquattr'ore: alle 02:00 vuol dire le 07:00 di oggi. */
    private val MORNING: LocalTime = LocalTime.of(7, 0)

    private const val HOUR_MS = 60L * 60 * 1000

    /**
     * Oltre questo residuo la scadenza non è credibile: la più lunga che
     * l'app offre è poco più di mezza giornata, quindi un valore più lontano
     * viene da un orologio spostato all'indietro. Senza tetto, un telefono
     * rimesso a un'ora sbagliata resterebbe muto per giorni.
     */
    private const val MAX_REMAINING_MS = 25 * HOUR_MS

    fun until(option: Option, now: Long, zone: ZoneId): Long = when (option) {
        Option.HOUR_1 -> now + HOUR_MS
        Option.HOURS_4 -> now + 4 * HOUR_MS
        Option.HOURS_8 -> now + 8 * HOUR_MS
        Option.TOMORROW -> {
            val local = Instant.ofEpochMilli(now).atZone(zone)
            val today = local.toLocalDate().atTime(MORNING).atZone(zone)
            // atZone risolve da solo le ore che il cambio d'ora salta o ripete.
            val next = if (today.toInstant().toEpochMilli() > now) today else today.plusDays(1)
            next.toInstant().toEpochMilli()
        }
    }

    /** Se gli avvisi sono sospesi adesso. 0 vuol dire "mai sospesi". */
    fun isMuted(mutedUntil: Long, now: Long): Boolean {
        val remaining = mutedUntil - now
        return remaining > 0 && remaining <= MAX_REMAINING_MS
    }
}
