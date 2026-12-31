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

// Scheda Ascolta: la pagina si apre qui. Il suo script sta in script/.
export const TAB_ASCOLTA = `  <!-- Ascolta: la scheda in cui si apre la pagina. -->
  <div id="tab-ascolta">
  <div class="grid two">
  <div>

    <div class="room">
      <h1 id="roomTitle">CryLog</h1>
      <small><span class="dot" id="roomDot"></span><span id="roomState"></span></small>
    </div>

    <div class="card hero" id="hero">
      <span class="headline state" id="listenState" role="status"></span>
      <span class="sub" id="lastNoise"></span>
      <canvas class="chart" id="level"></canvas>
      <div class="axis"><span>30 secondi fa</span><span>adesso</span></div>
    </div>

    <select id="nursery" aria-label="Cameretta"></select>
    <p class="hint" id="nurseryHint" hidden>Pi&ugrave; camerette: funzione sperimentale.</p>

    <div class="named" id="pairbox" hidden>
      <label for="browsername">Nome di questo browser</label>
      <input id="browsername" maxlength="64" autocomplete="off" placeholder="PC studio">
    </div>

    <button class="big" id="listen">Ascolta</button>
    <div class="error" id="listenError" role="alert" hidden></div>
    <audio id="audio" autoplay playsinline></audio>

  </div>
  <div>

    <h2 class="gap">Avvisi</h2>
    <div class="card switchrow">
      <div class="who">
        <strong id="notifyLabel">Notifiche del browser</strong>
        <span id="notifyText"></span>
      </div>
      <button type="button" class="switch" id="notify" role="switch" aria-checked="false"
              aria-labelledby="notifyLabel"></button>
    </div>

    <details class="card fold" id="detectionBlock" hidden>
      <summary>
        <span class="what">
          <strong id="detectionTitle">Rilevamento</strong>
          <span id="detectionSummary"></span>
        </span>
        <span class="state" id="detectionState"></span>
      </summary>
      <div class="body">
        <div class="setting">
          <label for="sensitivity">Sensibilit&agrave; <span id="sensitivityValue"></span></label>
          <input id="sensitivity" type="range" min="0" max="100" step="1">
          <p class="hint">Se scattano falsi allarmi abbassala; se non sente il bambino alzala.</p>
        </div>
        <div class="setting">
          <label>Ignora i rumori brevi</label>
          <div class="segmented" id="minDuration"></div>
          <p class="hint">Alzala se una porta che sbatte fa scattare l'avviso.</p>
        </div>
        <div class="setting">
          <label>Avvisa al massimo ogni</label>
          <div class="segmented" id="cooldown"></div>
          <p class="hint">Evita decine di notifiche durante un pianto lungo.</p>
        </div>
      </div>
    </details>

  </div>
  </div>
  </div>`
