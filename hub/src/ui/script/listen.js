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

// L'ascolto dal vivo: il Parent Node nel browser.
export const LISTEN = `  // --- Ascolto dal vivo ----------------------------------------------------
  //
  // Il browser diventa un Parent Node a tutti gli effetti: si accoppia una
  // volta, apre il WebSocket con il proprio token e parla lo stesso signaling
  // dell'app. L'Hub non guarda dentro il payload, quindi non ha dovuto
  // imparare niente di nuovo, e il Nursery Node non e' stato toccato: risponde
  // gia' a chiunque abbia ruolo parent.
  const DEVICE = 'crylog-device-token'
  const NURSERY = 'crylog-nursery-id'
  let ws = null
  let pc = null
  let nurseryId = null
  let listening = false
  // Se l'Hub chiude prima ancora di salutare, il token di questo browser non
  // vale piu': succede se il dispositivo viene rimosso dalla lista qui accanto.
  let greeted = false
  // Le impostazioni annunciate da ciascun Nursery Node collegato.
  const detections = new Map()

  const setState = (text, kind) => {
    const el = $('listenState')
    el.textContent = text
    el.className = 'headline state' + (kind ? ' ' + kind : '')
    $('hero').classList.toggle('live', kind === 'live')
  }

  const listenError = (text) => {
    $('listenError').textContent = text
    $('listenError').hidden = false
  }

  // Messaggi che descrivono l'attesa, non un esito: solo questi si possono
  // sovrascrivere quando la situazione si sblocca.
  const IDLE_STATES = [
    'nessun Nursery Node accoppiato',
    'Nursery Node non collegato',
    'Hub non raggiungibile',
  ]

  // L'intestazione di Ascolta: la cameretta che si sta per ascoltare e se il
  // suo Nursery Node risponde. Senza nessuna, resta il nome della pagina.
  const showRoom = (nursery) => {
    $('roomTitle').textContent = nursery ? nursery.name : 'CryLog'
    $('roomDot').className = nursery && nursery.online ? 'dot on' : 'dot'
    $('roomState').textContent = !nursery
      ? 'nessun Nursery Node accoppiato'
      : 'Nursery Node · ' + (nursery.online ? 'online' : 'offline')
  }

  let nurseryDevices = []

  const fillNurseries = (devices) => {
    const select = $('nursery')
    const nurseries = devices.filter((d) => d.role === 'nursery')
    nurseryDevices = nurseries
    // La scelta sopravvive al ricaricamento: senza, riaprendo la pagina il
    // menu tornava in silenzio al primo della lista, che con due Nursery Node
    // vuol dire ascoltare la stanza sbagliata senza aver scelto niente.
    const chosen = select.value || localStorage.getItem(NURSERY) || ''
    select.replaceChildren(...nurseries.map((d) => {
      const option = document.createElement('option')
      option.value = d.id
      option.textContent = d.name + (d.online ? '' : ' (non collegato)')
      return option
    }))
    if (nurseries.some((d) => d.id === chosen)) select.value = chosen
    if (select.value) localStorage.setItem(NURSERY, select.value)
    // Con un Nursery Node solo, scegliere non ha senso: il menu sparisce.
    select.hidden = nurseries.length < 2
    $('nurseryHint').hidden = select.hidden
    showRoom(nurseries.find((d) => d.id === select.value))

    if (listening) return

    // Un pulsante che si puo' premere e poi risponde "non e collegato" fa fare
    // un giro a vuoto per dire una cosa che si sapeva gia'. Meglio spento, con
    // scritto perche'. Conta il Nursery scelto, non che ce ne sia uno acceso
    // qualsiasi: si ascolta quello, non un altro.
    const target = nurseries.find((d) => d.id === select.value)
    const ready = Boolean(target && target.online)
    $('listen').disabled = !ready

    if (nurseries.length === 0) return setState('nessun Nursery Node accoppiato')
    if (!ready) return setState('Nursery Node non collegato')
    // Pronto: si cancella solo un messaggio messo da qui, mai l'esito
    // dell'ultima sessione, che altrimenti sparirebbe entro cinque secondi.
    if (IDLE_STATES.includes($('listenState').textContent)) setState('')
  }

  // Due profili browser sono due dispositivi nel registro dell'Hub: senza un
  // nome scelto da chi accoppia, la lista diventa illeggibile in fretta.
  // Il campo si vede solo finche' questo browser non e' accoppiato.
  const browserName = () => {
    const typed = $('browsername').value.trim()
    if (typed) return typed.slice(0, 64)
    return ('Browser ' + Math.random().toString(16).slice(2, 6)).slice(0, 64)
  }

  const showPairBox = () => { $('pairbox').hidden = Boolean(localStorage.getItem(DEVICE)) }

  // Il browser si accoppia da solo: genera un codice con l'admin token che la
  // pagina gia' ha, e lo riscatta per se'. Una volta sola, poi il token resta.
  const ensureDevice = async () => {
    const existing = localStorage.getItem(DEVICE)
    if (existing) return existing

    const admin = localStorage.getItem(STORED) || $('token').value.trim()
    if (!admin) throw new Error("Serve la chiave dell'Hub: scrivila in Dispositivi.")

    const codeRes = await fetch(BASE + '/pairing-codes', {
      method: 'POST',
      headers: { authorization: 'Bearer ' + admin },
    })
    if (!codeRes.ok) throw new Error('Codice di pairing non generato.')
    const { code } = await codeRes.json()

    const pairRes = await fetch(BASE + '/pair', {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ code, role: 'parent', name: browserName() }),
    })
    if (!pairRes.ok) throw new Error('Accoppiamento del browser fallito.')

    const { token } = await pairRes.json()
    localStorage.setItem(DEVICE, token)
    showPairBox()
    return token
  }

  // Perche' il WebSocket si e' chiuso. "Caduto" non aiuta nessuno: il codice
  // di chiusura distingue un token rifiutato da una rete che se n'e' andata.
  const closeReason = (event) => {
    if (event.code === 1000) return 'sessione chiusa'
    if (event.code === 1001) return 'Hub in riavvio'
    if (event.code === 1006) return 'collegamento interrotto senza risposta'
    if (event.code === 1011) return "errore interno dell'Hub"
    const detail = event.reason ? ': ' + event.reason : ''
    return 'collegamento chiuso (codice ' + event.code + ')' + detail
  }

  const sendSignal = (payload) => {
    if (!ws || ws.readyState !== WebSocket.OPEN || !nurseryId) return
    ws.send(JSON.stringify({ type: 'signal', to: nurseryId, payload }))
  }`
