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

import org.json.JSONObject

/**
 * L'APK che l'Hub offre, come lo descrive `GET /app/latest`.
 *
 * Si confronta il `versionCode` e non il nome: Android rifiuta comunque un
 * aggiornamento con `versionCode` uguale o minore, quindi offrire ciò che
 * l'installer non accetta significherebbe un pulsante che fallisce sempre.
 */
data class AppRelease(
    val version: String,
    val versionCode: Long,
    val size: Long,
    val sha256: String,
) {
    fun isNewerThan(installedVersionCode: Long): Boolean = versionCode > installedVersionCode

    companion object {
        private val SHA256 = Regex("[0-9a-f]{64}")

        /** Null se la risposta non descrive un APK: meglio nessuna card che una card sbagliata. */
        fun parse(json: String): AppRelease? = try {
            val obj = JSONObject(json)
            val release = AppRelease(
                version = obj.getString("version"),
                versionCode = obj.getLong("versionCode"),
                size = obj.getLong("size"),
                sha256 = obj.getString("sha256"),
            )
            release.takeIf {
                it.version.isNotBlank() && it.versionCode > 0 && it.size > 0 && SHA256.matches(it.sha256)
            }
        } catch (_: org.json.JSONException) {
            null
        }
    }
}

/** A che punto è l'aggiornamento dell'app, per la card. */
sealed interface UpdateState {
    data object None : UpdateState
    data class Available(val release: AppRelease) : UpdateState
    data class Downloading(val release: AppRelease, val percent: Int) : UpdateState
    data class Installing(val release: AppRelease) : UpdateState

    /** [release] resta per poter riprovare senza ricontrollare l'Hub. */
    data class Failed(val release: AppRelease?, val message: String) : UpdateState
}
