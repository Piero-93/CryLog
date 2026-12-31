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
import net from 'node:net'
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { WebSocket as RawWebSocket } from 'ws'
import { openDatabase } from '../src/db.js'
import { createHub, silentLog } from '../src/hub.js'

const ADMIN = 'admin-token-di-test'

const baseConfig = {
  port: 0,
  host: '127.0.0.1',
  dataDir: ':memory:',
  adminToken: ADMIN,
  heartbeatIntervalMs: 60_000,
  offlineAfterMs: 90_000,
  watchdogTickMs: 60_000,
  pairingCodeTtlMs: 10 * 60_000,
}

// Un Hub completo su una porta effimera. `tweakDb` permette di sabotare il
// database prima che l'Hub lo veda, per provare i percorsi d'errore.
const startHub = async ({ config = {}, tweakDb = () => {}, log = silentLog } = {}) => {
  const db = openDatabase(':memory:')
  tweakDb(db)
  const hub = createHub({ config: { ...baseConfig, ...config }, db, adminToken: ADMIN, log })
  const port = await hub.start()
  const base = `http://127.0.0.1:${port}`

  const api = async (path, { method = 'GET', token, body } = {}) => {
    const res = await fetch(base + path, {
      method,
      headers: {
        ...(token ? { authorization: `Bearer ${token}` } : {}),
        ...(body ? { 'content-type': 'application/json' } : {}),
      },
      body: body ? JSON.stringify(body) : undefined,
    })
    return { status: res.status, body: await res.json().catch(() => null) }
  }

  const pair = async (role, name) => {
    const { body: { code } } = await api('/pairing-codes', { method: 'POST', token: ADMIN })
    return (await api('/pair', { method: 'POST', body: { code, role, name } })).body
  }

  // Socket del package `ws` e non quello di Node: serve poter disattivare il
  // pong automatico per simulare un telefono morto.
  const open = async (token, options = {}) => {
    const ws = new RawWebSocket(`${base.replace('http', 'ws')}/ws?token=${encodeURIComponent(token)}`, options)
    const messages = []
    ws.on('message', (raw) => messages.push(JSON.parse(raw.toString())))
    await once(ws, 'open')
    const next = async (type, timeoutMs = 3000) => {
      const deadline = Date.now() + timeoutMs
      while (Date.now() < deadline) {
        const found = messages.findIndex((m) => m.type === type)
        if (found >= 0) return messages.splice(found, 1)[0]
        await new Promise((resolve) => setTimeout(resolve, 10))
      }
      throw new Error(`nessun messaggio "${type}" entro ${timeoutMs}ms`)
    }
    return { ws, next, messages }
  }

  const stop = async () => {
    await hub.stop()
    db.close()
  }

  return { hub, db, port, base, api, pair, open, stop }
}

test('un upgrade con URL malformato riceve 400 e non abbatte l\'Hub', async () => {
  const h = await startHub()
  try {
    const socket = net.connect(h.port, '127.0.0.1')
    await once(socket, 'connect')
    socket.write('GET //[ HTTP/1.1\r\nHost: x\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n' +
      'Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\n\r\n')
    let response = ''
    socket.on('data', (chunk) => { response += chunk })
    await once(socket, 'close')
    assert.match(response, /^HTTP\/1\.1 400 /)

    assert.equal((await h.api('/health')).status, 200, 'l\'Hub è ancora in piedi')
  } finally {
    await h.stop()
  }
})

test('revocare un dispositivo chiude i suoi socket aperti', async () => {
  const h = await startHub()
  try {
    const parent = await h.pair('parent', 'Da revocare')
    const client = await h.open(parent.token)
    await client.next('welcome')

    const closed = once(client.ws, 'close')
    const res = await h.api(`/devices/${parent.deviceId}`, { method: 'DELETE', token: ADMIN })
    assert.equal(res.status, 200)
    await closed
    assert.equal(h.hub.registry.size, 0)
  } finally {
    await h.stop()
  }
})

test('un errore nel gestore di un messaggio non abbatte l\'Hub né il socket', async () => {
  const errors = []
  const h = await startHub({
    tweakDb: (db) => { db.setFcmToken = () => { throw new Error('disco rotto') } },
    log: { info() {}, warn() {}, error: (m) => errors.push(m) },
  })
  try {
    const parent = await h.pair('parent', 'Telefono')
    const client = await h.open(parent.token)
    await client.next('welcome')

    client.ws.send(JSON.stringify({ type: 'fcm-token', token: 'abc' }))
    client.ws.send(JSON.stringify({ type: 'signal', to: 'inesistente', payload: {} }))
    assert.equal((await client.next('signal-undelivered')).reason, 'unknown_device')
    assert.ok(errors.some((m) => m.includes('disco rotto')), 'l\'errore è nel log')
    client.ws.close()
  } finally {
    await h.stop()
  }
})

test('se il salvataggio dell\'evento fallisce l\'allarme arriva lo stesso', async () => {
  const errors = []
  const h = await startHub({
    tweakDb: (db) => { db.createEvent = () => { throw new Error('FOREIGN KEY constraint failed') } },
    log: { info() {}, warn() {}, error: (m) => errors.push(m) },
  })
  try {
    const nursery = await h.pair('nursery', 'Cameretta')
    const parent = await h.pair('parent', 'Telefono')
    const parentWs = await h.open(parent.token)
    await parentWs.next('welcome')
    const nurseryWs = await h.open(nursery.token)
    await nurseryWs.next('welcome')

    nurseryWs.ws.send(JSON.stringify({ type: 'noise', startedAt: Date.now(), peakDb: 70 }))
    const noise = await parentWs.next('noise')
    assert.equal(noise.nurseryName, 'Cameretta')
    assert.ok(noise.id, 'l\'evento ha un id anche se non è stato salvato')
    await new Promise((resolve) => setTimeout(resolve, 50))
    assert.ok(errors.some((m) => m.includes('non salvato')))
    nurseryWs.ws.close()
    parentWs.ws.close()
  } finally {
    await h.stop()
  }
})

test('un Parent Node che non risponde ai ping viene chiuso, ma non al primo', async () => {
  const h = await startHub({ config: { heartbeatIntervalMs: 100 } })
  try {
    const parent = await h.pair('parent', 'Morto')
    const client = await h.open(parent.token, { autoPong: false })
    await client.next('welcome')
    const startedAt = Date.now()
    await once(client.ws, 'close')
    // Tre ping senza risposta e poi la chiusura al giro successivo: oltre tre
    // intervalli, non uno solo.
    assert.ok(Date.now() - startedAt >= 300, `chiuso troppo presto: ${Date.now() - startedAt}ms`)
    // Il close lato client precede quello lato Hub: si dà un attimo di margine.
    await new Promise((resolve) => setTimeout(resolve, 50))
    assert.equal(h.hub.registry.size, 0, 'il socket morto lascia il registro')
  } finally {
    await h.stop()
  }
})

test('qualunque messaggio azzera il conto dei ping mancati', async () => {
  const h = await startHub({ config: { heartbeatIntervalMs: 60 } })
  try {
    const parent = await h.pair('parent', 'Silenzioso ma vivo')
    const client = await h.open(parent.token, { autoPong: false })
    await client.next('welcome')
    const keepAlive = setInterval(() => client.ws.send(JSON.stringify({ type: 'heartbeat' })), 60)
    await new Promise((resolve) => setTimeout(resolve, 600))
    clearInterval(keepAlive)
    assert.equal(client.ws.readyState, RawWebSocket.OPEN, 'chi parla non è morto anche senza pong')
    client.ws.close()
  } finally {
    await h.stop()
  }
})

test('un socket che risponde al ping resta aperto', async () => {
  const h = await startHub({ config: { heartbeatIntervalMs: 40 } })
  try {
    const parent = await h.pair('parent', 'Vivo')
    const client = await h.open(parent.token)
    await client.next('welcome')
    await new Promise((resolve) => setTimeout(resolve, 300))
    assert.equal(client.ws.readyState, RawWebSocket.OPEN)
    client.ws.close()
  } finally {
    await h.stop()
  }
})

test('un Nursery Node che non risponde al ping viene annunciato come timeout', async () => {
  const h = await startHub({ config: { heartbeatIntervalMs: 40 } })
  try {
    const nursery = await h.pair('nursery', 'Muta')
    const parent = await h.pair('parent', 'Telefono')
    const parentWs = await h.open(parent.token)
    await parentWs.next('welcome')
    const nurseryWs = await h.open(nursery.token, { autoPong: false })
    await nurseryWs.next('welcome')

    const offline = await parentWs.next('nursery-offline')
    assert.equal(offline.nurseryId, nursery.deviceId)
    assert.equal(offline.reason, 'timeout')
    parentWs.ws.close()
  } finally {
    await h.stop()
  }
})
