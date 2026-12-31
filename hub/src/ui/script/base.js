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

// Le basi comuni a tutto lo script: l'indirizzo base, le scorciatoie, lo stato
// condiviso. Tutti i file di script/ finiscono nello stesso <script>, quindi
// vedono gli stessi nomi: l'ordine in script/index.js è l'ordine di esecuzione.
export const BASE = `  const $ = (id) => document.getElementById(id)
  const STORED = 'crylog-admin-token'

  // L'Hub può stare dietro un reverse proxy che lo espone sotto un prefisso,
  // per esempio /crylog. Lui non lo sa e non deve saperlo, ma l'indirizzo di
  // questa pagina il prefisso ce l'ha: ricavarlo da lì tiene le chiamate
  // dentro al prefisso, senza una configurazione da ripetere anche qui.
  const BASE = location.pathname.slice(0, location.pathname.lastIndexOf('/'))

  let countdown = null`
