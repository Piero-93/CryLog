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

// Le schede: quale è aperta e il collegamento con l'indirizzo #…
export const TABS = `  // --- Le schede -------------------------------------------------------------
  //
  // La scheda attiva sta nell'indirizzo (#ascolta, #eventi, #dispositivi): così
  // ricaricare la pagina o mandare il link riporta dov'era. Le tre sezioni
  // sono già tutte nella pagina e si mostra una sola: niente da caricare, e il
  // grafico e le notifiche continuano a girare anche da una scheda nascosta.
  const TABS = ['ascolta', 'eventi', 'dispositivi']

  const showTab = () => {
    const wanted = location.hash.slice(1)
    const name = TABS.includes(wanted) ? wanted : TABS[0]
    // (window.history: più sotto "history" è il grafico dei livelli.)
    // Un indirizzo senza scheda, o con una che non esiste, si porta a quella
    // vera senza aggiungere una voce alla cronologia del browser.
    if (name !== wanted) window.history.replaceState(null, '', '#' + name)

    for (const tab of TABS) {
      $('tab-' + tab).hidden = tab !== name
      const link = $('link-' + tab)
      if (tab === name) link.setAttribute('aria-current', 'page')
      else link.removeAttribute('aria-current')
    }
    // Il canvas nascosto non ha dimensioni: si ridisegna quando riappare.
    if (name === 'ascolta') drawChart()
  }

  addEventListener('hashchange', showTab)`
