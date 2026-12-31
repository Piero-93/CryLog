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

import { once } from 'node:events'
import { existsSync, mkdtempSync, readdirSync, readlinkSync, rmSync, writeFileSync } from 'node:fs'
import net from 'node:net'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { Writable } from 'node:stream'
import { after, before, test } from 'node:test'
import assert from 'node:assert/strict'
import { openDatabase } from '../src/db.js'
import { createHub, silentLog } from '../src/hub.js'
import { sendApk } from '../src/update.js'

const ADMIN = 'admin-token-di-test'

let db
let hub
let port
let base

before(async () => {
  db = openDatabase(':memory:')
  hub = createHub({
    config: {
      port: 0,
      host: '127.0.0.1',
      dataDir: ':memory:',
      adminToken: ADMIN,
      heartbeatIntervalMs: 60_000,
      offlineAfterMs: 90_000,
      watchdogTickMs: 60_000,
      pairingCodeTtlMs: 10 * 60_000,
    },
    db,
    adminToken: ADMIN,
    log: silentLog,
  })
  port = await hub.start()
  base = `http://127.0.0.1:${port}`
})

after(async () => {
  await hub.stop()
  db.close()
})

const post = async (path, rawBody) => {
  const res = await fetch(base + path, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: rawBody,
  })
  return { status: res.status, body: await res.json().catch(() => null) }
}

// Una richiesta HTTP scritta a mano, perché fetch normalizza gli URL e non
// permette di spedire quelli malformati.
const raw = async (requestLine) => {
  const socket = net.connect(port, '127.0.0.1')
  await once(socket, 'connect')
  socket.write(`${requestLine}\r\nHost: x\r\nConnection: close\r\n\r\n`)
  let response = ''
  socket.on('data', (chunk) => { response += chunk })
  await once(socket, 'close')
  return response
}

test('la pagina porta le intestazioni di sicurezza', async () => {
  for (const path of ['/', '/index.html']) {
    const res = await fetch(base + path)
    assert.equal(res.status, 200)
    assert.equal(res.headers.get('x-content-type-options'), 'nosniff')
    assert.equal(res.headers.get('cache-control'), 'no-store')

    const csp = res.headers.get('content-security-policy')
    assert.match(csp, /frame-ancestors 'none'/)
    assert.match(csp, /script-src 'unsafe-inline'/, 'la pagina ha lo script inline')
    assert.match(csp, /style-src 'unsafe-inline'/, 'la pagina ha lo stile inline')
    assert.match(csp, /default-src 'none'/)
  }
})

test('la CSP copre quello che la pagina usa davvero', async () => {
  const csp = (await fetch(base + '/')).headers.get('content-security-policy')
  // L'icona è un data: URI, la connessione è verso l'Hub stesso.
  assert.match(csp, /img-src data:/)
  assert.match(csp, /connect-src 'self'/)
})

test('un corpo JSON che non è un oggetto dà 400 e non 500', async () => {
  for (const body of ['null', '[]', '42', '"testo"', 'true']) {
    const res = await post('/pair', body)
    assert.equal(res.status, 400, body)
    assert.equal(res.body.error, 'invalid_json', body)
  }
  assert.equal((await post('/pairing-codes/verify', 'null')).status, 400)
})

test('un corpo vuoto resta un oggetto vuoto', async () => {
  assert.equal((await post('/pair', undefined)).body.error, 'invalid_code_format')
})

test('una codifica percentuale malformata in /devices/ dà 400', async () => {
  const res = await fetch(`${base}/devices/%E0%A4%A`, {
    method: 'DELETE',
    headers: { authorization: `Bearer ${ADMIN}` },
  })
  assert.equal(res.status, 400)
})

test('una richiesta HTTP con URL malformato dà 400 e non 500', async () => {
  assert.match(await raw('GET //[ HTTP/1.1'), /^HTTP\/1\.1 400 /)
  assert.equal((await fetch(base + '/health')).status, 200)
})

test('un download interrotto non lascia il file aperto', { skip: !existsSync('/proc/self/fd') }, async () => {
  const dir = mkdtempSync(join(tmpdir(), 'crylog-pipe-'))
  const path = join(dir, 'crylog.apk')
  writeFileSync(path, Buffer.alloc(8 * 1024 * 1024))
  const openOnFile = () => readdirSync('/proc/self/fd').filter((fd) => {
    try { return readlinkSync(`/proc/self/fd/${fd}`) === path } catch { return false }
  }).length

  try {
    // Un client che non legge mai: il flusso si riempie e resta in attesa.
    const res = new Writable({ highWaterMark: 1024, write() { /* non consuma */ } })
    res.writeHead = () => {}
    sendApk(res, { path, size: 8 * 1024 * 1024 })
    await new Promise((resolve) => setTimeout(resolve, 50))
    assert.equal(openOnFile(), 1, 'il file è aperto durante il download')

    res.destroy()
    await new Promise((resolve) => setTimeout(resolve, 100))
    assert.equal(openOnFile(), 0, 'la disconnessione del client chiude il file')
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
})
