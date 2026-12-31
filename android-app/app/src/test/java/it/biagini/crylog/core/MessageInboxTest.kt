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

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Collections

class MessageInboxTest {

    // Un dispatcher a più thread, come in produzione: è lì che l'ordine si perdeva.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun deliversInArrivalOrder() = runBlocking {
        val count = 5_000
        val received = Collections.synchronizedList(mutableListOf<Int>())
        val done = CompletableDeferred<Unit>()
        val inbox = MessageInbox<Int>(scope) {
            received += it
            if (received.size == count) done.complete(Unit)
        }

        for (i in 0 until count) inbox.post(i)
        withTimeout(10_000) { done.await() }

        assertEquals((0 until count).toList(), received.toList())
    }

    @Test
    fun clearDropsWhatIsStillQueued() = runBlocking {
        val received = Collections.synchronizedList(mutableListOf<String>())
        val firstInDelivery = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val lastDelivered = CompletableDeferred<Unit>()
        val inbox = MessageInbox<String>(scope) {
            received += it
            if (it == "first") {
                firstInDelivery.complete(Unit)
                release.await()
            }
            if (it == "next") lastDelivered.complete(Unit)
        }

        // Il primo resta in consegna e blocca la coda: i due dopo sono ancora dentro.
        inbox.post("first")
        withTimeout(10_000) { firstInDelivery.await() }
        inbox.post("old-1")
        inbox.post("old-2")

        inbox.clear()
        release.complete(Unit)

        // Un messaggio della connessione nuova passa, a prova che l'inbox funziona ancora.
        inbox.post("next")
        withTimeout(10_000) { lastDelivered.await() }

        assertEquals(listOf("first", "next"), received.toList())
    }
}
