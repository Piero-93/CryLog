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

// La chiave dell'Hub e il suo campo nella scheda Dispositivi.
export const KEY = `  // --- La chiave dell'Hub ----------------------------------------------------
  //
  // Si chiede una volta, in cima a Dispositivi. Il browser la ricorda; la
  // casella torna solo se manca, se l'Hub la rifiuta o se la si vuole cambiare.
  const showKeyBox = (saved) => {
    $('keySaved').hidden = !saved
    $('auth').hidden = saved
  }

  const stored = localStorage.getItem(STORED)
  if (stored) {
    $('token').value = stored
    showKeyBox(true)
  }

  $('save').addEventListener('click', () => {
    const value = $('token').value.trim()
    if (!value) return
    localStorage.setItem(STORED, value)
    showKeyBox(true)
    loadDevices()
    loadEvents()
  })

  $('keyChange').addEventListener('click', () => {
    showKeyBox(false)
    $('token').focus()
  })

  // Testi che vengono dall'Hub o dai dispositivi non passano mai da innerHTML:
  // anche quelli fissi, per non dover decidere ogni volta quali lo siano.
  const setEmpty = (list, text) => {
    const li = document.createElement('li')
    li.className = 'empty'
    li.textContent = text
    list.replaceChildren(li)
  }

  // Eventi e accoppiamento usano la chiave ma si scrive solo in Dispositivi:
  // il messaggio porta lì con un link invece di lasciare a indovinare.
  const setNeedsKey = (list) => {
    const li = document.createElement('li')
    li.className = 'empty'
    const link = document.createElement('a')
    link.href = '#dispositivi'
    link.textContent = 'Dispositivi'
    li.append("Serve la chiave dell'Hub: scrivila in ", link, '.')
    list.replaceChildren(li)
  }

  const showError = (message) => {
    $('error').textContent = message
    $('error').hidden = false
    $('result').hidden = true
    showKeyBox(false)
  }

  const tick = (expiresAt) => {
    const left = Math.max(0, Math.round((expiresAt - Date.now()) / 1000))
    const minutes = Math.floor(left / 60)
    const seconds = String(left % 60).padStart(2, '0')
    $('expiry').textContent = left > 0 ? 'Scade fra ' + minutes + ':' + seconds : 'Scaduto'
    $('expiry').classList.toggle('soon', left <= 60)
    if (left === 0) clearInterval(countdown)
  }

  const sinceText = (lastSeen) => {
    if (!lastSeen) return 'mai collegato'
    const seconds = Math.round((Date.now() - lastSeen) / 1000)
    if (seconds < 60) return 'visto pochi secondi fa'
    if (seconds < 3600) return 'visto ' + Math.round(seconds / 60) + ' min fa'
    if (seconds < 86400) return 'visto ' + Math.round(seconds / 3600) + ' h fa'
    return 'visto ' + Math.round(seconds / 86400) + ' giorni fa'
  }

  const removeDevice = async (device) => {
    if (!confirm('Rimuovere "' + device.name + '"? Dovrà rifare il pairing per tornare.')) return
    const token = localStorage.getItem(STORED)
    const res = await fetch(BASE + '/devices/' + device.id, {
      method: 'DELETE',
      headers: { authorization: 'Bearer ' + token },
    }).catch(() => null)
    // Senza questo controllo la riga spariva e poi riappariva al giro dopo,
    // senza che nessuno dicesse che la rimozione non era riuscita.
    if (!res || !res.ok) {
      alert('Non è stato possibile rimuovere "' + device.name + '".')
    }
    loadDevices()
  }

  // La pillola nell'intestazione: un colpo d'occhio dice se l'Hub risponde e
  // quanti dispositivi ci sono sopra, senza leggere la lista.
  const setPill = (text, kind) => {
    const pill = $('hubPill')
    pill.textContent = text
    pill.className = 'pill' + (kind ? ' ' + kind : '')
  }

  const loadDevices = async () => {
    const token = localStorage.getItem(STORED) || $('token').value.trim()
    const list = $('devices')
    if (!token) {
      setEmpty(list, "Serve la chiave dell'Hub")
      return
    }

    try {
      const res = await fetch(BASE + '/devices', { headers: { authorization: 'Bearer ' + token } })
      if (!res.ok) {
        setEmpty(list, 'Non autorizzato')
        // Una chiave rifiutata si deve poter correggere da qui, senza aspettare
        // di provare a generare un codice per vederne la casella.
        if (res.status === 401) showKeyBox(false)
        return
      }

      const { devices } = await res.json()
      const online = devices.filter((d) => d.online).length
      setPill(online === 1 ? '1 collegato' : online + ' collegati', online > 0 ? 'on' : '')

      // Anche a lista vuota: tolto l'ultimo Nursery Node, la scelta e
      // l'intestazione non devono restare quelle di prima.
      fillNurseries(devices)

      if (devices.length === 0) {
        setEmpty(list, 'Nessun dispositivo collegato')
        return
      }

      list.replaceChildren(...devices.map((device) => {
        const li = document.createElement('li')

        const dot = document.createElement('span')
        dot.className = device.online ? 'dot on' : 'dot'
        dot.title = device.online ? 'online' : 'offline'

        const who = document.createElement('div')
        who.className = 'who'
        const name = document.createElement('strong')
        name.textContent = device.name
        const detail = document.createElement('span')
        const role = device.role === 'nursery' ? 'Nursery Node' : 'Parent Node'
        detail.textContent = role + ' — ' + (device.online ? 'online' : 'offline, ' + sinceText(device.lastSeen))
        who.append(name, detail)

        const remove = document.createElement('button')
        remove.className = 'remove'
        remove.textContent = 'Rimuovi'
        remove.addEventListener('click', () => removeDevice(device))

        li.append(dot, who, remove)
        return li
      }))
    } catch {
      setPill('Hub non raggiungibile', 'off')
      $('roomDot').className = 'dot'
      $('roomState').textContent = 'Hub non raggiungibile'
      setEmpty(list, 'Hub non raggiungibile')
      // Senza la lista non si sa se il Nursery Node sia collegato: il pulsante
      // resterebbe com'era, promettendo qualcosa che non si puo' sapere.
      if (!listening) {
        $('listen').disabled = true
        setState('Hub non raggiungibile')
      }
    }
  }

  loadDevices()
  setInterval(loadDevices, 5000)`
