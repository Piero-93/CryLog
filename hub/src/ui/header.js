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

// La barra in alto: marchio, collegamenti alle schede, stato dell'Hub.
import { ICON } from './icon.js'

export const HEADER = `<header class="topbar">
  <div class="in">
    <img src="data:image/png;base64,${ICON}" alt="">
    <strong class="brand">CryLog</strong>
    <nav class="tabs" aria-label="Sezioni">
      <a href="#ascolta" id="link-ascolta">Ascolta</a>
      <a href="#eventi" id="link-eventi">Eventi</a>
      <a href="#dispositivi" id="link-dispositivi">Dispositivi</a>
    </nav>
    <span class="pill" id="hubPill"></span>
  </div>
</header>`
