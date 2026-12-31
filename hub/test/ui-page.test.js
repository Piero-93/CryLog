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

import test from 'node:test'
import assert from 'node:assert/strict'
import { PAIRING_PAGE } from '../src/ui.js'

const scriptOf = (page) => {
  const open = page.indexOf('<script>')
  const close = page.lastIndexOf('</script>')
  assert.ok(open > 0, 'la pagina non ha un blocco script')
  assert.ok(close > open, 'il blocco script non e chiuso')
  return page.slice(open + '<script>'.length, close)
}

/**
 * La pagina e' un template literal, quindi il suo JavaScript non e' codice per
 * chi lo legge: e' una stringa. `node --check` sul modulo non ci entra, e
 * nemmeno gli altri test, che parlano con l'Hub e non con il browser.
 *
 * Il risultato e' che un errore di sintassi la' dentro passa la CI intera e
 * arriva in produzione, dove lo script semplicemente non parte: niente lista
 * dispositivi, niente codici, niente ascolto. E' gia' successo, con un
 * apostrofo perso fra i due livelli di escape del template literal.
 */
test('il codice della pagina e sintatticamente valido', () => {
  const script = scriptOf(PAIRING_PAGE)
  assert.ok(script.length > 0, 'il blocco script e vuoto')

  // `new Function` analizza il codice senza eseguirlo: nessun DOM necessario,
  // e un errore di sintassi diventa un'eccezione qui invece che nel browser.
  assert.doesNotThrow(() => new Function(script), SyntaxError)
})

/** Controprova: il test sopra deve davvero accorgersi di un apostrofo perso. */
test('un apostrofo non protetto viene riconosciuto come errore', () => {
  const rotto = "const messaggio = 'Serve l'admin token'"
  assert.throws(() => new Function(rotto), SyntaxError)
})

/**
 * La CSP di http.js ammette un solo script e stile inline e niente di
 * esterno. Un handler inline o una risorsa remota non darebbero errore qui:
 * il browser li bloccherebbe in silenzio e la pagina resterebbe a metà.
 */
test('la pagina rispetta la CSP: niente handler inline, niente risorse esterne', () => {
  // Solo nel markup: nello script `onmessage = ...` è codice, non un attributo.
  const markup = PAIRING_PAGE.slice(0, PAIRING_PAGE.indexOf('<script>'))
  assert.doesNotMatch(markup, /<[^>]*\son[a-z]+\s*=/i, 'handler inline (onclick e simili)')
  assert.doesNotMatch(PAIRING_PAGE, /\b(?:src|href)\s*=\s*["']https?:/i, 'risorsa esterna')
  assert.doesNotMatch(PAIRING_PAGE, /@import|url\(\s*["']?https?:/i, 'stile esterno')
  assert.doesNotMatch(scriptOf(PAIRING_PAGE), /\beval\s*\(|new Function/)
  assert.equal(PAIRING_PAGE.match(/<script/g).length, 1, 'più di un blocco script')
})

/** La scheda attiva sta nell'hash: ricaricare o mandare il link la riapre. */
test('le tre schede hanno un indirizzo e una sezione ciascuna', () => {
  for (const tab of ['ascolta', 'eventi', 'dispositivi']) {
    assert.match(PAIRING_PAGE, new RegExp(`href="#${tab}"`), `manca il link a #${tab}`)
    assert.match(PAIRING_PAGE, new RegExp(`id="tab-${tab}"`), `manca la sezione di #${tab}`)
  }
})

/**
 * Nomi, rumori e dispositivi arrivano dall'Hub e da telefoni altrui: dentro
 * la pagina entrano solo come testo.
 */
test('i dati remoti non passano da innerHTML', () => {
  const script = scriptOf(PAIRING_PAGE)
  assert.doesNotMatch(script, /\.(?:innerHTML|outerHTML)\s*[+]?=|insertAdjacentHTML|document\.write/)
})

/**
 * Le schede nello script e nel markup devono essere le stesse: una in più da
 * una parte sola darebbe un link che non apre niente. Un hash sconosciuto si
 * riporta alla prima, e lo si prova eseguendo la vera showTab con un DOM finto.
 */
test("l'elenco delle schede nello script coincide con quello del markup", () => {
  const script = scriptOf(PAIRING_PAGE)
  const tabs = script.match(/const TABS = (\[[^\]]*\])/)
  assert.ok(tabs, 'lo script non dichiara più TABS')
  assert.deepEqual(new Function(`return ${tabs[1]}`)(), ['ascolta', 'eventi', 'dispositivi'])
})

test('un hash sconosciuto viene riportato alla prima scheda', () => {
  const script = scriptOf(PAIRING_PAGE)
  const start = script.indexOf('const TABS')
  const end = script.indexOf("addEventListener('hashchange'")
  assert.ok(start >= 0 && end > start, 'showTab non si trova più dove ci si aspetta')

  const hidden = {}
  const attrs = {}
  const replaced = []
  const dom = (id) => ({
    set hidden(v) { hidden[id] = v },
    setAttribute: (k) => { attrs[id] = k },
    removeAttribute: () => { delete attrs[id] },
  })
  const run = new Function('location', 'window', '$', 'drawChart', `${script.slice(start, end)}\nshowTab()`)
  run({ hash: '#boh' }, { history: { replaceState: (...args) => replaced.push(args[2]) } }, dom, () => {})

  assert.deepEqual(replaced, ['#ascolta'])
  assert.equal(hidden['tab-ascolta'], false)
  assert.equal(hidden['tab-eventi'], true)
  assert.equal(hidden['tab-dispositivi'], true)
})
