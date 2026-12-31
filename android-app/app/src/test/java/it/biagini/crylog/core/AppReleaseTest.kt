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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppReleaseTest {

    private val sha = "a".repeat(64)

    private fun json(
        version: String = "\"0.2.0\"",
        code: String = "42",
        size: String = "1000",
        hash: String = "\"$sha\"",
    ) = """{"version":$version,"versionCode":$code,"size":$size,"sha256":$hash}"""

    @Test
    fun `legge la risposta dell'Hub`() {
        assertEquals(AppRelease("0.2.0", 42, 1000, sha), AppRelease.parse(json()))
    }

    @Test
    fun `una risposta che non descrive un APK non produce una card`() {
        assertNull(AppRelease.parse("non è json"))
        assertNull(AppRelease.parse("{}"))
        assertNull(AppRelease.parse(json(version = "\"\"")))
        assertNull(AppRelease.parse(json(code = "0")))
        assertNull(AppRelease.parse(json(size = "0")))
        assertNull(AppRelease.parse(json(hash = "\"ABC\"")))
        assertNull(AppRelease.parse(json(hash = "\"${"A".repeat(64)}\"")))
    }

    @Test
    fun `si offre solo ciò che l'installer accetta`() {
        val release = AppRelease("0.2.0", 42, 1000, sha)
        assertTrue(release.isNewerThan(41))
        assertFalse(release.isNewerThan(42))
        assertFalse(release.isNewerThan(43))
    }
}
