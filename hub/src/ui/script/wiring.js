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

// I collegamenti dei controlli e l'avvio della pagina.
export const WIRING = `  // Scegliendo un altro Nursery il pulsante deve rivalutarsi subito, senza
  // aspettare il giro di lettura dei dispositivi. E la scelta si ricorda.
  $('nursery').addEventListener('change', () => {
    localStorage.setItem(NURSERY, $('nursery').value)
    showRoom(nurseryDevices.find((d) => d.id === $('nursery').value))
    showLastNoise()
    showDetection()

    // Cambiare stanza mentre si ascolta chiude la sessione e ne apre una
    // sull'altra, come fa l'app. Non e' il cambio silenzioso che si e'
    // lavorato per togliere: qui l'ha chiesto chi guarda, e costringerlo a
    // Interrompi -> scegli -> Ascolta sarebbe tre gesti per dire una cosa.
    if (listening) {
      stopListening('')
      startListening()
      return
    }
    loadDevices()
  })

  $('listen').addEventListener('click', () => {
    if (listening) return stopListening('')
    startListening()
  })

  // Una scheda chiusa senza salutare terrebbe occupato uno dei tre posti sul
  // Nursery Node, e il telefono che conta si vedrebbe rifiutare la sessione.
  addEventListener('pagehide', () => { if (listening) stopListening('') })

  $('notify').addEventListener('click', async () => {
    if (!canNotify) return
    if (Notification.permission !== 'granted') {
      const outcome = await Notification.requestPermission()
      if (outcome !== 'granted') return refreshNotifyButton()
      notifyOn = true
    } else {
      notifyOn = !notifyOn
    }
    localStorage.setItem(NOTIFY, notifyOn ? '1' : '0')
    refreshNotifyButton()
  })

  refreshNotifyButton()
  showTab()
  showPairBox()
  connectHub()
  drawChart()
  loadEvents()
  setInterval(loadEvents, 5000)`
