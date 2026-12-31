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

// Lo script della pagina, ricomposto dai file di questa cartella. Sono pezzi
// dello stesso <script>, non moduli del browser: condividono i nomi dichiarati
// in cima (BASE, $, le costanti) e quindi l'ordine conta, è quello in cui la
// pagina li eseguiva quando stava tutto in un file.
import { BASE } from './base.js'
import { TABS } from './tabs.js'
import { KEY } from './key.js'
import { ACTIVITY } from './activity.js'
import { LISTEN } from './listen.js'
import { GRAPH } from './graph.js'
import { DETECTION } from './detection.js'
import { WIRING } from './wiring.js'
import { DEVICES } from './devices.js'

export const SCRIPT = [BASE, TABS, KEY, ACTIVITY, LISTEN, GRAPH, DETECTION, WIRING, DEVICES].join('\n\n')
