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
import org.junit.Test

class EventLogTest {

    private fun noise(id: String) = HubMessage.Noise(id, "n1", "Cameretta", 1L, null, null)

    @Test
    fun `un evento nuovo va in cima`() {
        val result = EventLog.prepend(listOf(noise("a")), noise("b"))
        assertEquals(listOf("b", "a"), result.map { (it as HubMessage.Noise).id })
    }

    @Test
    fun `la lista non supera il limite`() {
        val full = (1..EventLog.MAX_EVENTS).map { noise("e$it") }
        val result = EventLog.prepend(full, noise("new"))
        assertEquals(EventLog.MAX_EVENTS, result.size)
        assertEquals("new", (result.first() as HubMessage.Noise).id)
        assertEquals("e${EventLog.MAX_EVENTS - 1}", (result.last() as HubMessage.Noise).id)
    }

    @Test
    fun `la cronologia non duplica i rumori gia visti`() {
        val live = listOf<HubMessage>(noise("b"), noise("a"))
        val result = EventLog.merge(live, listOf(noise("b"), noise("c")))
        assertEquals(listOf("b", "a", "c"), result.map { (it as HubMessage.Noise).id })
    }

    @Test
    fun `la cronologia rispetta il limite`() {
        val history = (1..EventLog.MAX_EVENTS + 10).map { noise("h$it") }
        assertEquals(EventLog.MAX_EVENTS, EventLog.merge(emptyList(), history).size)
    }

    @Test
    fun `i motivi di signaling non consegnato hanno ciascuno il suo messaggio`() {
        assertEquals("Il Nursery Node non è collegato", SignalFailure.describe("offline"))
        assertEquals("Il Nursery Node non risulta più accoppiato", SignalFailure.describe("unknown_device"))
        assertEquals("Il Nursery Node non è raggiungibile", SignalFailure.describe("boh"))
    }
}
