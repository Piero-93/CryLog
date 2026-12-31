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


import { after, before, test } from 'node:test'
import assert from 'node:assert/strict'
import { createHash } from 'node:crypto'
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { openDatabase } from '../src/db.js'
import { createHub, silentLog } from '../src/hub.js'
import { loadAppRelease } from '../src/update.js'

const ADMIN = 'admin-token-di-test'

// Un finto APK: all'Hub interessano i byte, non che sia installabile.
const APK = Buffer.from('PK-finto-apk-'.repeat(1000))
const sha256 = createHash('sha256').update(APK).digest('hex')

const writeApkDir = (dir, overrides = {}) => {
  writeFileSync(join(dir, 'crylog.apk'), APK)
  writeFileSync(join(dir, 'manifest.json'), JSON.stringify({
    version: '0.2.0',
    versionCode: 42,
    size: APK.length,
    sha256,
    ...overrides,
  }))
  return dir
}

const makeDir = () => mkdtempSync(join(tmpdir(), 'crylog-apk-'))

const startHub = async (apkDir) => {
  const db = openDatabase(':memory:')
  const hub = createHub({
    config: {
      port: 0,
      host: '127.0.0.1',
      dataDir: ':memory:',
      adminToken: ADMIN,
      apkDir,
      heartbeatIntervalMs: 60_000,
      offlineAfterMs: 90_000,
      watchdogTickMs: 60_000,
      pairingCodeTtlMs: 10 * 60_000,
    },
    db,
    adminToken: ADMIN,
    log: silentLog,
  })
  const port = await hub.start()
  const base = `http://127.0.0.1:${port}`

  const api = (path, { method = 'GET', token, body } = {}) => fetch(base + path, {
    method,
    headers: {
      ...(token ? { authorization: `Bearer ${token}` } : {}),
      ...(body ? { 'content-type': 'application/json' } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  })

  const code = (await (await api('/pairing-codes', { method: 'POST', token: ADMIN })).json()).code
  const device = await (await api('/pair', { method: 'POST', body: { code, role: 'parent', name: 'Parent' } })).json()

  return { api, token: device.token, stop: async () => { await hub.stop(); db.close() } }
}

let withApk
let withoutApk
let apkDir
let emptyDir

before(async () => {
  apkDir = writeApkDir(makeDir())
  emptyDir = makeDir()
  withApk = await startHub(apkDir)
  withoutApk = await startHub(emptyDir)
})

after(async () => {
  await withApk.stop()
  await withoutApk.stop()
  rmSync(apkDir, { recursive: true, force: true })
  rmSync(emptyDir, { recursive: true, force: true })
})

test('senza token di dispositivo l\'APK non si offre', async () => {
  assert.equal((await withApk.api('/app/latest')).status, 401)
  assert.equal((await withApk.api('/app/crylog.apk')).status, 401)
  assert.equal((await withApk.api('/app/latest', { token: 'sbagliato' })).status, 401)
})

test('/app/latest dice versione, versionCode, dimensione e hash', async () => {
  const res = await withApk.api('/app/latest', { token: withApk.token })
  assert.equal(res.status, 200)
  assert.deepEqual(await res.json(), { version: '0.2.0', versionCode: 42, size: APK.length, sha256 })
})

test('l\'APK scaricato coincide con quello dell\'immagine', async () => {
  const res = await withApk.api('/app/crylog.apk', { token: withApk.token })
  assert.equal(res.status, 200)
  assert.equal(res.headers.get('content-type'), 'application/vnd.android.package-archive')
  assert.equal(Number(res.headers.get('content-length')), APK.length)
  const body = Buffer.from(await res.arrayBuffer())
  assert.equal(createHash('sha256').update(body).digest('hex'), sha256)
})

test('un\'immagine senza APK risponde 404 e non si rompe', async () => {
  assert.equal((await withoutApk.api('/app/latest', { token: withoutApk.token })).status, 404)
  assert.equal((await withoutApk.api('/app/crylog.apk', { token: withoutApk.token })).status, 404)
  assert.equal((await withoutApk.api('/health')).status, 200)
})

test('un manifest che non descrive il file non si offre', () => {
  for (const overrides of [{ sha256: '0'.repeat(64) }, { size: APK.length + 1 }, { versionCode: 0 }, { version: '' }]) {
    const dir = writeApkDir(makeDir(), overrides)
    try {
      const { release, reason } = loadAppRelease(dir)
      assert.equal(release, null, JSON.stringify(overrides))
      assert.ok(reason)
    } finally {
      rmSync(dir, { recursive: true, force: true })
    }
  }
})

test("una cartella vuota dice che non c'è nessun APK", () => {
  const { release, reason } = loadAppRelease(emptyDir)
  assert.equal(release, null)
  assert.match(reason, /nessun APK/)
})
