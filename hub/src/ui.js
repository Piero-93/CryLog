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

// La pagina che l'Hub serve a un browser: tre schede come nell'app, ma in alto
// perché è una pagina da PC. Ascolta è un Parent Node nel browser (grafico,
// pulsante, notifiche, rilevamento), Eventi è la cronologia, Dispositivi tiene
// la lista e la generazione dei codici di pairing.
//
// Il codice NON viene mostrato a chiunque apra la pagina: servirebbe a poco
// proteggere l'Hub con un pairing se poi il codice fosse pubblico sulla
// tailnet. Serve la chiave dell'Hub (l'admin token), che il browser ricorda
// dopo la prima volta e che si chiede una volta sola, in cima a Dispositivi.

// La pagina è un solo documento, perché la CSP dell'Hub ammette un solo blocco
// <script> e un solo <style> e nessun handler inline. Qui si ricompone: lo
// stile, il markup di ogni scheda e lo script stanno ognuno nel proprio file
// sotto ui/, e niente di tutto questo ha bisogno di un passo di build, perché
// sono moduli che esportano testo.
import { STYLE } from './ui/style.js'
import { ICON } from './ui/icon.js'
import { HEADER } from './ui/header.js'
import { TAB_ASCOLTA } from './ui/tab-ascolta.js'
import { TAB_EVENTI } from './ui/tab-eventi.js'
import { TAB_DISPOSITIVI } from './ui/tab-dispositivi.js'
import { SCRIPT } from './ui/script/index.js'

export const PAIRING_PAGE = `<!doctype html>
<html lang="it">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>CryLog</title>
<link rel="icon" href="data:image/png;base64,${ICON}">
<style>
${STYLE}
</style>
</head>
<body>
${HEADER}

<main>

${TAB_ASCOLTA}

${TAB_EVENTI}

${TAB_DISPOSITIVI}

</main>

<script>
${SCRIPT}
</script>
</body>
</html>
`
