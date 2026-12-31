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

package it.biagini.crylog.hub

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import it.biagini.crylog.core.AppRelease
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Installa l'APK che l'Hub ha offerto, dopo averlo controllato.
 *
 * Non c'è un `FileProvider`: `PackageInstaller` legge dal flusso, non da un
 * indirizzo di file, quindi il file resta nella cache privata dell'app.
 */
class AppUpdater(private val context: Context) {

    private val dir = File(context.cacheDir, "update")

    /** Dove l'APK scaricato aspetta di essere installato. */
    val file: File get() = File(dir, "crylog.apk")

    val installedVersionCode: Long
        get() = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode

    /** Toglie i resti di un aggiornamento: dopo un'installazione riuscita il processo muore prima di poterlo fare. */
    fun cleanup() {
        dir.deleteRecursively()
    }

    fun prepare(): File {
        cleanup()
        dir.mkdirs()
        return file
    }

    /**
     * Controlla che il file sia quello promesso: stessa dimensione e stesso
     * hash dell'Hub, e un pacchetto di CryLog con il `versionCode` annunciato.
     * La firma la verifica Android all'installazione; questo evita di
     * chiedere conferma all'utente per un file troncato o sbagliato.
     *
     * Restituisce il motivo del rifiuto, o null se va bene.
     */
    suspend fun verify(release: AppRelease): String? = withContext(Dispatchers.IO) {
        if (!file.exists() || file.length() != release.size) {
            return@withContext "Il file scaricato è incompleto."
        }

        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        if (hash != release.sha256) return@withContext "Il file scaricato non corrisponde a quello dell'Hub."

        val info = context.packageManager.getPackageArchiveInfo(file.path, 0)
            ?: return@withContext "Il file scaricato non è un'app Android valida."
        if (info.packageName != context.packageName) return@withContext "Il file scaricato non è CryLog."
        if (info.longVersionCode != release.versionCode) return@withContext "Il file scaricato ha una versione diversa da quella annunciata."
        null
    }

    /** Android chiede un permesso per app: «Installa app sconosciute», una volta sola. */
    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings() {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /**
     * Consegna l'APK al sistema. L'esito non torna qui ma a [InstallResultReceiver]:
     * se l'installazione riesce, il processo viene sostituito e non ci sarebbe
     * nessuno ad ascoltarlo.
     */
    suspend fun install() = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            .apply { setAppPackageName(context.packageName) }
        val id = installer.createSession(params)

        installer.openSession(id).use { session ->
            file.inputStream().use { input ->
                session.openWrite("crylog.apk", 0, file.length()).use { output ->
                    input.copyTo(output)
                    session.fsync(output)
                }
            }
            // Mutabile di proposito: è il sistema a riempire l'intento con lo
            // stato e, se serve, con la schermata di conferma.
            val result = PendingIntent.getBroadcast(
                context,
                id,
                Intent(context, InstallResultReceiver::class.java),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            session.commit(result.intentSender)
        }
    }
}
