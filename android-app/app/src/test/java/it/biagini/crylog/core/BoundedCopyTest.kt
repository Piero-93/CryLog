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

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class BoundedCopyTest {

    // Più grande del buffer da 64 KiB, per attraversare più letture.
    private val payload = ByteArray(200_000) { (it % 251).toByte() }

    private fun copy(data: ByteArray, declared: Long, progress: MutableList<Long> = mutableListOf()): ByteArray {
        val output = ByteArrayOutputStream()
        copyWithinDeclared(ByteArrayInputStream(data), output, declared) { progress += it }
        return output.toByteArray()
    }

    @Test
    fun copiesAFileThatMatchesTheDeclaredSize() {
        val progress = mutableListOf<Long>()

        assertArrayEquals(payload, copy(payload, payload.size.toLong(), progress))
        assertEquals(payload.size.toLong(), progress.last())
        assertEquals(progress.sorted(), progress)
    }

    @Test
    fun acceptsAnyLengthWhenTheSizeIsNotDeclared() {
        assertArrayEquals(payload, copy(payload, -1))
    }

    @Test
    fun rejectsAStreamLargerThanDeclared() {
        val error = assertThrows(IllegalStateException::class.java) {
            copy(payload, payload.size - 1L)
        }

        assertTrue(error.message!!.contains("oltre la dimensione dichiarata"))
    }

    @Test
    fun stopsAsSoonAsTheLimitIsCrossed() {
        // Il rifiuto arriva alla lettura che supera il limite, non a fine flusso:
        // oltre il limite non si scrive un'altra lettura sul disco.
        val output = ByteArrayOutputStream()

        assertThrows(IllegalStateException::class.java) {
            copyWithinDeclared(ByteArrayInputStream(payload), output, 1_000) { }
        }

        assertTrue(output.size() <= 64 * 1024)
    }
}
