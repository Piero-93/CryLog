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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class AlertSnoozeTest {

    private val rome = ZoneId.of("Europe/Rome")

    private fun at(text: String): Long = ZonedDateTime.parse("$text[Europe/Rome]").toInstant().toEpochMilli()

    @Test
    fun `le durate fisse partono da adesso`() {
        val now = at("2026-03-10T12:00:00+01:00")
        assertEquals(now + 3_600_000L, AlertSnooze.until(AlertSnooze.Option.HOUR_1, now, rome))
        assertEquals(now + 4 * 3_600_000L, AlertSnooze.until(AlertSnooze.Option.HOURS_4, now, rome))
        assertEquals(now + 8 * 3_600_000L, AlertSnooze.until(AlertSnooze.Option.HOURS_8, now, rome))
    }

    @Test
    fun `fino a domani di sera scade alle sette del giorno dopo`() {
        val now = at("2026-03-10T22:30:00+01:00")
        assertEquals(at("2026-03-11T07:00:00+01:00"), AlertSnooze.until(AlertSnooze.Option.TOMORROW, now, rome))
    }

    @Test
    fun `fino a domani di notte scade alle sette di oggi`() {
        val now = at("2026-03-10T02:00:00+01:00")
        assertEquals(at("2026-03-10T07:00:00+01:00"), AlertSnooze.until(AlertSnooze.Option.TOMORROW, now, rome))
    }

    @Test
    fun `alle sette in punto scade il giorno dopo`() {
        val now = at("2026-03-10T07:00:00+01:00")
        assertEquals(at("2026-03-11T07:00:00+01:00"), AlertSnooze.until(AlertSnooze.Option.TOMORROW, now, rome))
    }

    @Test
    fun `con il cambio all'ora legale le sette restano le sette`() {
        // Il 29 marzo 2026 l'ora legale salta da 02:00 a 03:00: dalle 23:00 alle 07:00 passano 7 ore e non 8.
        val now = at("2026-03-28T23:00:00+01:00")
        val until = AlertSnooze.until(AlertSnooze.Option.TOMORROW, now, rome)
        assertEquals(at("2026-03-29T07:00:00+02:00"), until)
        assertEquals(7L * 3_600_000L, until - now)
    }

    @Test
    fun `sospeso solo fino alla scadenza`() {
        assertTrue(AlertSnooze.isMuted(mutedUntil = 2_000, now = 1_000))
        assertFalse(AlertSnooze.isMuted(mutedUntil = 1_000, now = 1_000))
        assertFalse(AlertSnooze.isMuted(mutedUntil = 1_000, now = 2_000))
    }

    @Test
    fun `zero vuol dire mai sospeso`() {
        assertFalse(AlertSnooze.isMuted(mutedUntil = 0, now = 1_000_000))
    }

    @Test
    fun `una scadenza troppo lontana viene da un orologio spostato e non vale`() {
        val now = 1_000_000_000L
        assertTrue(AlertSnooze.isMuted(now + 24 * 3_600_000L, now))
        assertFalse(AlertSnooze.isMuted(now + 26 * 3_600_000L, now))
    }
}
