/*
 * CryLog Hub — self-hosted baby monitor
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
 */

// La generazione dei codici di pairing, nella scheda Dispositivi.
export const DEVICES = `  $('generate').addEventListener('click', async () => {
    const token = $('token').value.trim() || localStorage.getItem(STORED)
    if (!token) return showError("Serve la chiave dell'Hub.")

    $('generate').disabled = true
    $('error').hidden = true

    try {
      const res = await fetch(BASE + '/pairing-codes', {
        method: 'POST',
        headers: { authorization: 'Bearer ' + token },
      })
      const body = await res.json()

      if (!res.ok) {
        showError(res.status === 401 ? 'Chiave dell\\'Hub non valida.' : 'Errore: ' + (body.error || res.status))
        return
      }

      $('code').textContent = body.code
      $('result').hidden = false
      clearInterval(countdown)
      tick(body.expiresAt)
      countdown = setInterval(() => tick(body.expiresAt), 1000)
    } catch (err) {
      showError('Hub non raggiungibile.')
    } finally {
      $('generate').disabled = false
    }
  })`
