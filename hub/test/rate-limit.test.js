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
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { WebSocket as RawWebSocket } from 'ws'
import { openDatabase } from '../src/db.js'
import { createHub, silentLog } from '../src/hub.js'
import { clientIp, createRateLimiter } from '../src/ratelimit.js'

const ADMIN = 'admin-token-di-test'

test('il limitatore lascia passare fino al massimo e poi rifiuta', () => {
  const limiter = createRateLimiter({ max: 3, windowMs: 1000, now: () => 0 })
  assert.deepEqual([1, 2, 3, 4, 5].map(() => limiter.hit('a')), [true, true, true, false, false])
  assert.equal(limiter.hit('b'), true, 'ogni chiave ha il suo conto')
})

test('la finestra scade e il conto riparte', () => {
  let clock = 0
  const limiter = createRateLimiter({ max: 1, windowMs: 1000, now: () => clock })
  assert.equal(limiter.hit('a'), true)
  assert.equal(limiter.hit('a'), false)
  clock = 1000
  assert.equal(limiter.hit('a'), true)
})

test('senza massimo il limitatore non limita', () => {
  const limiter = createRateLimiter({ now: () => 0 })
  for (let i = 0; i < 1000; i++) assert.equal(limiter.hit('a'), true)
})

test('le voci scadute vengono potate e la mappa non cresce senza fine', () => {
  let clock = 0
  const limiter = createRateLimiter({ max: 5, windowMs: 1000, now: () => clock })
  for (let i = 0; i < 1024; i++) limiter.hit(`ip-${i}`)
  clock = 5000
  limiter.hit('nuovo')
  assert.equal(limiter.size, 1)
})

test('l\'indirizzo del proxy si legge solo se ci si fida del proxy', () => {
  const req = { headers: { 'x-forwarded-for': '1.1.1.1, 10.0.0.5' }, socket: { remoteAddress: '127.0.0.1' } }
  assert.equal(clientIp(req, false), '127.0.0.1', 'l\'intestazione la scrive il client')
  assert.equal(clientIp(req, true), '10.0.0.5', 'vale l\'ultimo valore, quello del proxy')
})

const startHub = async (limits = {}, log = silentLog) => {
  const db = openDatabase(':memory:')
  const hub = createHub({
    config: {
      port: 0,
      host: '127.0.0.1',
      dataDir: ':memory:',
      adminToken: ADMIN,
      heartbeatIntervalMs: 60_000,
      offlineAfterMs: 90_000,
      watchdogTickMs: 60_000,
      pairingCodeTtlMs: 10 * 60_000,
      ...limits,
    },
    db,
    adminToken: ADMIN,
    log,
  })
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
    return { status: res.status, body: await res.json().catch(() => null), headers: res.headers }
  }
  const pair = async (role, name) => {
    const { body: { code } } = await api('/pairing-codes', { method: 'POST', token: ADMIN })
    return (await api('/pair', { method: 'POST', body: { code, role, name } })).body
  }
  const open = async (token) => {
    const ws = new RawWebSocket(`${base.replace('http', 'ws')}/ws?token=${encodeURIComponent(token)}`)
    const messages = []
    ws.on('message', (raw) => messages.push(JSON.parse(raw.toString())))
    await once(ws, 'open')
    const next = async (type, timeoutMs = 2000) => {
      const deadline = Date.now() + timeoutMs
      while (Date.now() < deadline) {
        const found = messages.findIndex((m) => m.type === type)
        if (found >= 0) return messages.splice(found, 1)[0]
        await new Promise((resolve) => setTimeout(resolve, 10))
      }
      return null
    }
    return { ws, next, messages }
  }
  return { api, pair, open, base, stop: async () => { await hub.stop(); db.close() } }
}

test('/pair e /pairing-codes/verify condividono il limite di tentativi per indirizzo', async () => {
  const h = await startHub({ pairAttemptsPerMinute: 3 })
  try {
    const attempt = (path) => h.api(path, { method: 'POST', body: { code: 'AAAA-AAAA' } })
    assert.equal((await attempt('/pair')).status, 400)
    assert.equal((await attempt('/pairing-codes/verify')).status, 403)
    assert.equal((await attempt('/pair')).status, 400)

    const blocked = await attempt('/pairing-codes/verify')
    assert.equal(blocked.status, 429)
    assert.equal(blocked.body.error, 'rate_limited')
    assert.ok(blocked.headers.get('retry-after'))
    assert.equal((await attempt('/pair')).status, 429)
    assert.equal((await h.api('/health')).status, 200, 'il resto dell\'Hub non è toccato')
  } finally {
    await h.stop()
  }
})

test('oltre il limite i token sbagliati ricevono 429', async () => {
  const h = await startHub({ authFailuresPerMinute: 3 })
  try {
    for (let i = 0; i < 3; i++) {
      assert.equal((await h.api('/devices', { token: 'sbagliato' })).status, 401)
    }
    assert.equal((await h.api('/devices', { token: 'sbagliato' })).status, 429)
  } finally {
    await h.stop()
  }
})

test('un token valido non riceve mai 429 per i token sbagliati degli altri', async () => {
  const h = await startHub({ authFailuresPerMinute: 2 })
  try {
    const parent = await h.pair('parent', 'Telefono')
    for (let i = 0; i < 6; i++) await h.api('/devices', { token: 'sbagliato' })
    assert.equal((await h.api('/devices', { token: 'sbagliato' })).status, 429, 'l\'indirizzo è oltre il limite')

    assert.equal((await h.api('/devices', { token: ADMIN })).status, 200, 'admin')
    assert.equal((await h.api('/devices', { token: parent.token })).status, 200, 'dispositivo')
    assert.equal((await h.api('/health', { token: parent.token })).status, 200)

    const client = await h.open(parent.token)
    assert.ok(await client.next('welcome'), 'anche la WebSocket con token valido passa')
    client.ws.close()
  } finally {
    await h.stop()
  }
})

test('un admin con il token giusto non conta come fallimento', async () => {
  const h = await startHub({ authFailuresPerMinute: 2 })
  try {
    // /devices controlla prima il dispositivo e poi l'admin: il primo controllo
    // negativo non deve essere contato come un token sbagliato.
    for (let i = 0; i < 5; i++) assert.equal((await h.api('/devices', { token: ADMIN })).status, 200)
  } finally {
    await h.stop()
  }
})

test('i token sbagliati sulla WebSocket contano nello stesso limite', async () => {
  const h = await startHub({ authFailuresPerMinute: 2 })
  try {
    for (let i = 0; i < 2; i++) {
      const ws = new RawWebSocket(`${h.base.replace('http', 'ws')}/ws?token=falso`)
      // once() rifiuterebbe sull'evento error, che qui è l'esito atteso.
      await new Promise((resolve) => { ws.on('error', () => {}); ws.on('close', resolve) })
    }
    assert.equal((await h.api('/devices', { token: 'falso' })).status, 429)

    const ws = new RawWebSocket(`${h.base.replace('http', 'ws')}/ws?token=falso`)
    const status = await new Promise((resolve) => ws.on('unexpected-response', (_, res) => resolve(res.statusCode)))
    assert.equal(status, 429)
  } finally {
    await h.stop()
  }
})

test('oltre il limite gli eventi rumore di un Nursery Node vengono scartati', async () => {
  const h = await startHub({ noiseEventsPerMinute: 2 })
  try {
    const nursery = await h.pair('nursery', 'Cameretta')
    const parent = await h.pair('parent', 'Telefono')
    const parentWs = await h.open(parent.token)
    await parentWs.next('welcome')
    const nurseryWs = await h.open(nursery.token)
    await nurseryWs.next('welcome')

    for (let i = 0; i < 4; i++) {
      nurseryWs.ws.send(JSON.stringify({ type: 'noise', startedAt: Date.now(), peakDb: 60 }))
    }
    assert.ok(await parentWs.next('noise'))
    assert.ok(await parentWs.next('noise'))
    assert.equal(await parentWs.next('noise', 300), null, 'il terzo e il quarto non passano')
    nurseryWs.ws.close()
    parentWs.ws.close()
  } finally {
    await h.stop()
  }
})

test('un evento rumore con endedAt prima di startedAt viene rifiutato', async () => {
  const warnings = []
  const h = await startHub({}, { info() {}, error() {}, warn: (m) => warnings.push(m) })
  try {
    const nursery = await h.pair('nursery', 'Cameretta')
    const parent = await h.pair('parent', 'Telefono')
    const parentWs = await h.open(parent.token)
    await parentWs.next('welcome')
    const nurseryWs = await h.open(nursery.token)
    await nurseryWs.next('welcome')

    const now = Date.now()
    nurseryWs.ws.send(JSON.stringify({ type: 'noise', startedAt: now, endedAt: now - 1000 }))
    assert.equal((await nurseryWs.next('error')).code, 'invalid_ended_at')
    assert.equal(await parentWs.next('noise', 200), null)
    assert.ok(warnings.some((m) => m.includes(nursery.deviceId)), 'il rifiuto è nel log con l\'id')

    nurseryWs.ws.send(JSON.stringify({ type: 'noise', startedAt: now - 1000, endedAt: now }))
    assert.ok(await parentWs.next('noise'), 'un evento coerente passa')
    nurseryWs.ws.close()
    parentWs.ws.close()
  } finally {
    await h.stop()
  }
})

test('con l\'orologio del telefono sballato l\'allarme parte con l\'ora dell\'Hub', async () => {
  const warnings = []
  const h = await startHub({}, { info() {}, error() {}, warn: (m) => warnings.push(m) })
  try {
    const nursery = await h.pair('nursery', 'Cameretta')
    const parent = await h.pair('parent', 'Telefono')
    const parentWs = await h.open(parent.token)
    await parentWs.next('welcome')
    const nurseryWs = await h.open(nursery.token)
    await nurseryWs.next('welcome')

    const day = 24 * 60 * 60_000
    for (const fields of [{ startedAt: 1000 }, { startedAt: Date.now() + 3 * day }, { startedAt: Date.now(), endedAt: Date.now() + 3 * day }]) {
      const before = Date.now()
      nurseryWs.ws.send(JSON.stringify({ type: 'noise', ...fields }))
      const noise = await parentWs.next('noise')
      assert.ok(noise, JSON.stringify(fields))
      assert.ok(noise.startedAt >= before && noise.startedAt <= Date.now(), 'l\'ora è quella dell\'Hub')
    }
    assert.equal(warnings.filter((m) => m.includes(nursery.deviceId)).length, 3)
    nurseryWs.ws.close()
    parentWs.ws.close()
  } finally {
    await h.stop()
  }
})
