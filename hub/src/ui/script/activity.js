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

// L'attività nella cameretta: eventi e stato dei dispositivi.
export const ACTIVITY = `  // --- Attivita' nella cameretta -------------------------------------------
  //
  // Legge /events con l'admin token, che la pagina ha gia': niente pairing del
  // browser, niente Web Push. Finche' la scheda e' aperta basta l'API
  // Notification, e il Web Push — con la cifratura del payload che si porta
  // dietro — non serve affatto.
  const NOTIFY = 'crylog-notify'
  const seen = new Set()
  let seeded = false

  const canNotify = typeof Notification !== 'undefined'
  let notifyOn = canNotify && Notification.permission === 'granted' && localStorage.getItem(NOTIFY) !== '0'

  const clock = (at) =>
    new Date(at).toLocaleTimeString('it-IT', { hour: '2-digit', minute: '2-digit' })

  // Nella cronologia l'ora da sola non basta: dopo un giorno non dice più di
  // quando parla. I rumori di oggi restano con la sola ora, gli altri hanno il giorno.
  const stamp = (at) => {
    if (new Date(at).toDateString() === new Date().toDateString()) return clock(at)
    return new Date(at).toLocaleDateString('it-IT', { day: 'numeric', month: 'short' }) + ' ' + clock(at)
  }

  const agoText = (at) => {
    const seconds = Math.round((Date.now() - at) / 1000)
    if (seconds < 60) return 'pochi secondi fa'
    if (seconds < 3600) return Math.round(seconds / 60) + ' min fa'
    if (seconds < 86400) return Math.round(seconds / 3600) + ' h fa'
    return Math.round(seconds / 86400) + ' giorni fa'
  }

  // Sotto lo stato della scheda principale: dice a colpo d'occhio se la
  // cameretta è stata tranquilla, senza aprire Eventi.
  // Conta la cameretta scelta: con due, il rumore dell'altra stanza non
  // vuol dire che questa sia stata agitata.
  let lastEvents = []

  const showLastNoise = () => {
    const room = $('nursery').value
    const last = lastEvents.find((e) => !room || e.nurseryId === room)
    $('lastNoise').textContent = last ? 'Ultimo rumore ' + agoText(last.startedAt) : 'Nessun rumore tra gli ultimi eventi'
  }

  // Un interruttore, non un pulsante che cambia etichetta: lo stato si legge
  // dalla posizione prima ancora di leggere la riga sotto, che resta per chi
  // usa uno screen reader e per spiegare perché a volte non si può accendere.
  const refreshNotifyButton = () => {
    const button = $('notify')
    const text = $('notifyText')

    if (!canNotify) {
      // Fuori da un contesto sicuro l'API non esiste: dirlo, invece di offrire
      // un interruttore che non farebbe niente.
      text.textContent = 'non disponibili in questo browser'
      button.disabled = true
      button.setAttribute('aria-checked', 'false')
      return
    }
    if (Notification.permission === 'denied') {
      text.textContent = 'bloccate dal browser'
      button.disabled = true
      button.setAttribute('aria-checked', 'false')
      return
    }
    text.textContent = notifyOn ? 'attive finché questa scheda resta aperta' : 'spente'
    button.setAttribute('aria-checked', String(notifyOn))
  }

  const notify = (event) => {
    if (!notifyOn || Notification.permission !== 'granted') return
    const peak = event.peakDb == null ? '' : ' (' + Math.round(event.peakDb) + ' dB)'
    new Notification('Rumore da ' + (event.nurseryName || 'cameretta') + peak, {
      body: 'alle ' + clock(event.startedAt),
      // L'id dell'evento come tag: se la stessa notifica arrivasse due volte,
      // il browser la sostituisce invece di impilarla.
      tag: event.id,
    })
  }

  const loadEvents = async () => {
    const token = localStorage.getItem(STORED) || $('token').value.trim()
    const list = $('events')
    if (!token) {
      setNeedsKey(list)
      return
    }

    try {
      const res = await fetch(BASE + '/events?limit=30', { headers: { authorization: 'Bearer ' + token } })
      if (!res.ok) {
        setEmpty(list, 'Non autorizzato')
        return
      }

      const { events } = await res.json()
      lastEvents = events
      showLastNoise()
      if (events.length === 0) {
        setEmpty(list, 'Ancora nessun rumore')
        seeded = true
        return
      }

      // Dal piu' vecchio al piu' nuovo, cosi' le notifiche arrivano in ordine.
      const fresh = []
      for (let i = events.length - 1; i >= 0; i--) {
        const event = events[i]
        if (seen.has(event.id)) continue
        seen.add(event.id)
        // Al primo caricamento si prende nota e basta: altrimenti aprire la
        // pagina sparerebbe trenta notifiche di rumori gia' passati.
        if (seeded) fresh.push(event)
      }
      fresh.forEach(notify)

      const isFresh = new Set(fresh.map((e) => e.id))
      list.replaceChildren(...events.map((event) => {
        const li = document.createElement('li')
        if (isFresh.has(event.id)) li.className = 'fresh'

        const what = document.createElement('span')
        what.className = 'what'
        what.textContent = event.nurseryName || 'cameretta'

        const peak = document.createElement('span')
        peak.className = 'peak'
        peak.textContent = event.peakDb == null ? '' : Math.round(event.peakDb) + ' dB'

        const when = document.createElement('span')
        when.className = 'when'
        when.textContent = stamp(event.startedAt)

        li.append(what, peak, when)
        return li
      }))
      seeded = true
    } catch {
      setEmpty(list, 'Hub non raggiungibile')
    }
  }`
