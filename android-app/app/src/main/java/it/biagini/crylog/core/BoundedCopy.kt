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

import java.io.InputStream
import java.io.OutputStream

/**
 * Copia [input] in [output] riportando i byte copiati finora.
 *
 * [declared] è quanto l'Hub dice di mandare, o -1 se non lo dice. Un flusso che
 * ne manda di più è un errore, non un file più grande: il disco del telefono
 * non deve riempirsi per colpa di un proxy impazzito. Lo si scopre appena si
 * supera il limite, senza aspettare la fine del flusso.
 *
 * Sta in core perché il limite è una difesa e va provato senza un server.
 */
fun copyWithinDeclared(
    input: InputStream,
    output: OutputStream,
    declared: Long,
    onProgress: (Long) -> Unit,
) {
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        output.write(buffer, 0, read)
        total += read
        if (declared >= 0 && total > declared) {
            error("download oltre la dimensione dichiarata ($declared byte)")
        }
        onProgress(total)
    }
}
