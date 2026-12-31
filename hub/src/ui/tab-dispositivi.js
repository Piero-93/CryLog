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

// Scheda Dispositivi: la chiave dell'Hub, la lista e i codici di pairing.
export const TAB_DISPOSITIVI = `  <!-- Dispositivi: tutto ciò che chiede la chiave dell'Hub sta qui, e la
       chiave si chiede una volta sola, in cima. -->
  <div id="tab-dispositivi" hidden>
  <div class="grid two">
  <div>

    <div class="card" id="keyCard">
      <div class="keyrow" id="keySaved" hidden>
        <div class="who">
          <strong>Chiave dell'Hub</strong>
          <span>ricordata su questo dispositivo</span>
        </div>
        <button type="button" class="remove" id="keyChange">Cambia</button>
      </div>
      <div id="auth">
        <label for="token">Chiave dell'Hub</label>
        <input id="token" type="password" autocomplete="off" placeholder="dai log dell'Hub">
        <button id="save">Ricorda su questo dispositivo</button>
      </div>
    </div>

    <h2>Collegati</h2>
    <div class="card">
      <ul class="devices" id="devices"><li class="empty">Caricamento...</li></ul>
    </div>

  </div>
  <div>

    <h2 class="gap">Aggiungi un dispositivo</h2>
    <div class="card">
      <button id="generate" class="first">Genera un codice</button>
      <div id="result" hidden>
        <div class="code" id="code"></div>
        <div class="expiry" id="expiry"></div>
      </div>
      <div class="error" id="error" hidden></div>
      <div class="steps">
        <strong>Nell'app</strong>
        <ol>
          <li>Scegli il ruolo del dispositivo</li>
          <li>Indirizzo dell'Hub: questo stesso indirizzo</li>
          <li>Inserisci il codice qui sopra</li>
        </ol>
      </div>
    </div>

  </div>
  </div>
  </div>`
