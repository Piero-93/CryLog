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

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * Dal thread che riceve ai ricevitori, in ordine.
 *
 * Un `scope.launch { emit }` per messaggio, su un dispatcher a più thread,
 * poteva consegnarli scambiati: un'offerta dopo i suoi candidati ICE, o un
 * "offline" prima del "online" che lo precede. Il canale tiene l'ordine di
 * arrivo e non perde niente (è illimitato, e i messaggi sono pochi e
 * piccoli); una sola coroutine lo svuota in [deliver].
 *
 * Sta in core, senza Android né OkHttp, perché l'ordine è una garanzia che si
 * può rompere in silenzio e va provata senza una connessione vera.
 */
class MessageInbox<T>(scope: CoroutineScope, deliver: suspend (T) -> Unit) {

    private val channel = Channel<T>(Channel.UNLIMITED)

    init {
        scope.launch { for (message in channel) deliver(message) }
    }

    fun post(message: T) {
        channel.trySend(message)
    }

    /**
     * Scarta quello che è ancora in coda. Quello già in consegna non si può
     * richiamare, ma il resto non deve arrivare a chi ascolta come se fosse
     * della connessione successiva.
     */
    fun clear() {
        while (channel.tryReceive().isSuccess) { /* si scartano */ }
    }
}
