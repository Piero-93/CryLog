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

import {
  checkPairingCode,
  constantTimeEquals,
  generateDeviceId,
  generateDeviceToken,
  generatePairingCode,
  hashSecret,
  normalizePairingCode,
} from './pairing.js'
import { clientIp, createRateLimits } from './ratelimit.js'
import { ROLES } from './protocol.js'
import { PAIRING_PAGE } from './ui.js'
import { sendApk } from './update.js'

const MAX_BODY_BYTES = 8 * 1024

// Intestazioni della pagina che l'Hub serve. La CSP ammette gli script e gli
// stili inline perché la pagina è un unico documento che li porta con sé
// (ui.js e ui/), ma niente di esterno: l'unica rete è l'Hub stesso, in fetch e in
// WebSocket. `ws:` e `wss:` sono elencati a parte perché alcuni browser non
// fanno coprire la WebSocket di stessa origine da 'self'. `frame-ancestors`
// impedisce di incorniciare la pagina in un sito altrui, dove un clic
// sovrapposto potrebbe far creare un codice di pairing.
const PAGE_HEADERS = {
  'content-type': 'text/html; charset=utf-8',
  'x-content-type-options': 'nosniff',
  'cache-control': 'no-store',
  'content-security-policy': [
    "default-src 'none'",
    "script-src 'unsafe-inline'",
    "style-src 'unsafe-inline'",
    'img-src data:',
    "media-src 'self' blob:",
    "connect-src 'self' ws: wss:",
    "frame-ancestors 'none'",
    "base-uri 'none'",
    "form-action 'none'",
  ].join('; '),
}

const send = (res, status, payload, headers = {}) => {
  const body = JSON.stringify(payload)
  res.writeHead(status, {
    ...headers,
    'content-type': 'application/json',
    'content-length': Buffer.byteLength(body),
    'x-content-type-options': 'nosniff',
  })
  res.end(body)
}

const readJsonBody = (req) => new Promise((resolve) => {
  const chunks = []
  let size = 0
  req.on('data', (chunk) => {
    size += chunk.length
    if (size > MAX_BODY_BYTES) {
      resolve({ ok: false, error: 'body_too_large' })
      req.destroy()
      return
    }
    chunks.push(chunk)
  })
  req.on('end', () => {
    if (chunks.length === 0) return resolve({ ok: true, body: {} })
    try {
      const body = JSON.parse(Buffer.concat(chunks).toString('utf8'))
      // I gestori leggono i campi con la destrutturazione: un `null`, un numero
      // o un array li farebbero lanciare, e il client riceverebbe un 500 per un
      // errore che è suo.
      if (typeof body !== 'object' || body === null || Array.isArray(body)) {
        return resolve({ ok: false, error: 'invalid_json' })
      }
      resolve({ ok: true, body })
    } catch {
      resolve({ ok: false, error: 'invalid_json' })
    }
  })
  req.on('error', () => resolve({ ok: false, error: 'read_error' }))
})

export const bearerToken = (req) => {
  const header = req.headers.authorization
  if (typeof header !== 'string' || !header.startsWith('Bearer ')) return null
  const token = header.slice('Bearer '.length).trim()
  return token.length > 0 ? token : null
}

export function createHttpHandler({ db, config, adminToken, registry, log, startedAt, appRelease = null, now = Date.now, limits = createRateLimits({}, now) }) {
  // Chi presenta un token lo presenta una volta per richiesta, ma gli
  // endpoint chiedono "è un dispositivo?" e "è l'admin?" in sequenza: si
  // decide una volta sola, altrimenti l'admin con il token giusto risulterebbe
  // un fallimento al controllo del dispositivo.
  const verdicts = new WeakMap()
  const verdict = (req) => {
    let result = verdicts.get(req)
    if (!result) {
      const token = bearerToken(req)
      result = {
        device: token ? db.findDeviceByTokenHash(hashSecret(token)) : null,
        admin: token !== null && constantTimeEquals(token, adminToken),
      }
      // Un token valido non paga mai per i tentativi sbagliati di altri: dietro
      // `tailscale serve` tutti i client hanno lo stesso indirizzo, e un limite
      // che colpisse anche chi ha il token giusto lascerebbe fuori casa un
      // attaccante e un Nursery Node insieme. Il fallimento si conta solo qui,
      // dopo aver verificato.
      result.limited = !!token && !result.device && !result.admin &&
        !limits.authFailures.hit(clientIp(req, limits.trustProxy))
      verdicts.set(req, result)
    }
    return result
  }

  const requireDevice = (req) => verdict(req).device
  const isAdmin = (req) => verdict(req).admin

  const tooManyRequests = (res) => send(res, 429, { error: 'rate_limited' }, { 'retry-after': '60' })

  return async function handle(req, res) {
    let url
    try {
      url = new URL(req.url, 'http://localhost')
    } catch {
      return send(res, 400, { error: 'bad_request' })
    }
    const path = url.pathname
    const method = req.method
    const ip = clientIp(req, limits.trustProxy)

    // Il token si verifica sempre per primo (vedi `verdict`): 429 solo a chi ne
    // presenta uno sbagliato oltre il limite, mai a chi ne ha uno valido.
    if (req.headers.authorization !== undefined && verdict(req).limited) {
      return tooManyRequests(res)
    }

    if (method === 'GET' && (path === '/' || path === '/index.html')) {
      res.writeHead(200, PAGE_HEADERS)
      res.end(PAIRING_PAGE)
      return
    }

    if (method === 'GET' && path === '/health') {
      return send(res, 200, {
        status: 'ok',
        version: process.env.CRYLOG_VERSION ?? 'dev',
        uptimeSeconds: Math.floor((now() - startedAt) / 1000),
        connections: registry.size,
      })
    }

    if (method === 'POST' && path === '/pairing-codes') {
      // Anche un dispositivo gia' accoppiato puo' invitarne un altro: altrimenti
      // aggiungere un telefono richiederebbe un terminale e l'admin token, cosa
      // impossibile proprio quando serve, cioe' lontano da casa.
      if (!isAdmin(req) && !requireDevice(req)) return send(res, 401, { error: 'unauthorized' })
      const code = generatePairingCode()
      const createdAt = now()
      const expiresAt = createdAt + config.pairingCodeTtlMs
      db.deleteExpiredPairingCodes(createdAt)
      db.createPairingCode({ codeHash: hashSecret(code), createdAt, expiresAt })
      return send(res, 201, { code, expiresAt })
    }

    if (method === 'POST' && path === '/pair') {
      if (!limits.pairing.hit(ip)) return tooManyRequests(res)
      const parsed = await readJsonBody(req)
      if (!parsed.ok) return send(res, 400, { error: parsed.error })

      const { code, role, name } = parsed.body
      const normalized = normalizePairingCode(code)
      if (!normalized) return send(res, 400, { error: 'invalid_code_format' })
      if (!ROLES.includes(role)) return send(res, 400, { error: 'invalid_role' })
      if (typeof name !== 'string' || name.trim().length === 0 || name.length > 64) {
        return send(res, 400, { error: 'invalid_name' })
      }

      const at = now()
      const codeHash = hashSecret(normalized)
      const check = checkPairingCode(db.findPairingCode(codeHash), at)
      if (!check.ok) return send(res, 403, { error: check.reason })
      if (!db.consumePairingCode(codeHash, at)) return send(res, 403, { error: 'already_used' })

      const token = generateDeviceToken()
      const device = db.createDevice({
        id: generateDeviceId(),
        role,
        name: name.trim(),
        tokenHash: hashSecret(token),
        createdAt: at,
      })
      return send(res, 201, { deviceId: device.id, role: device.role, name: device.name, token })
    }

    // Dice se un codice va bene, senza consumarlo.
    //
    // Esiste per far scoprire un codice sbagliato dove il codice si scrive, e
    // non due schermate piu' avanti. Non crea niente e non consuma niente: se
    // l'utente abbandona, l'Hub resta come prima.
    //
    // Nota: e' un oracolo, dice se un codice esiste. Lo e' gia' /pair, che pero'
    // consuma quando indovina; qui si può sondare a costo zero. Per questo
    // condivide con /pair il limite di tentativi per indirizzo.
    if (method === 'POST' && path === '/pairing-codes/verify') {
      if (!limits.pairing.hit(ip)) return tooManyRequests(res)
      const parsed = await readJsonBody(req)
      if (!parsed.ok) return send(res, 400, { error: parsed.error })

      const normalized = normalizePairingCode(parsed.body?.code)
      if (!normalized) return send(res, 400, { error: 'invalid_code_format' })

      const check = checkPairingCode(db.findPairingCode(hashSecret(normalized)), now())
      if (!check.ok) return send(res, 403, { error: check.reason })

      return send(res, 200, { valid: true })
    }

    if (method === 'GET' && path === '/devices') {
      if (!requireDevice(req) && !isAdmin(req)) return send(res, 401, { error: 'unauthorized' })
      const devices = db.listDevices().map((d) => ({
        id: d.id,
        role: d.role,
        name: d.name,
        lastSeen: d.lastSeen,
        online: registry.isOnline(d.id),
      }))
      return send(res, 200, { devices })
    }

    // L'aggiornamento dell'app: l'APK che questa immagine porta con sé. Solo
    // per i dispositivi accoppiati, come /devices: un APK firmato non è un
    // segreto, ma non c'è motivo di offrirlo a chi non è in casa.
    if (method === 'GET' && path === '/app/latest') {
      if (!requireDevice(req)) return send(res, 401, { error: 'unauthorized' })
      if (!appRelease) return send(res, 404, { error: 'no_apk' })
      const { version, versionCode, size, sha256 } = appRelease
      return send(res, 200, { version, versionCode, size, sha256 })
    }

    if (method === 'GET' && path === '/app/crylog.apk') {
      if (!requireDevice(req)) return send(res, 401, { error: 'unauthorized' })
      if (!appRelease) return send(res, 404, { error: 'no_apk' })
      return sendApk(res, appRelease)
    }

    if (method === 'DELETE' && path.startsWith('/devices/')) {
      if (!isAdmin(req)) return send(res, 401, { error: 'unauthorized' })
      let id
      try {
        id = decodeURIComponent(path.slice('/devices/'.length))
      } catch {
        return send(res, 400, { error: 'bad_request' })
      }
      if (!db.deleteDevice(id)) return send(res, 404, { error: 'not_found' })

      // Un dispositivo revocato non deve restare collegato: il token non vale
      // più ma il socket già aperto continuerebbe a ricevere gli allarmi.
      for (const connection of registry.listByDevice(id)) connection.terminate()
      return send(res, 200, { deleted: id })
    }

    // Cambiare ruolo senza rifare il pairing.
    //
    // Il dispositivo e' gia' noto e ha gia' il suo token: obbligarlo a
    // ricominciare da un codice nuovo non aggiungeva sicurezza, aggiungeva
    // solo passaggi. Conseguenza accettata: un token rubato ora permette
    // entrambi i ruoli invece di uno solo.
    if (method === 'POST' && path === '/device/role') {
      const device = requireDevice(req)
      if (!device) return send(res, 401, { error: 'unauthorized' })

      const parsed = await readJsonBody(req)
      if (!parsed.ok) return send(res, 400, { error: parsed.error })

      const { role, name: rawName } = parsed.body
      const name = typeof rawName === 'string' ? rawName.trim() : ''
      if (!ROLES.includes(role)) return send(res, 400, { error: 'invalid_role' })
      if (name.length === 0 || name.length > 64) return send(res, 400, { error: 'invalid_name' })

      db.setRole(device.id, role, name)
      log.info(`ruolo cambiato: "${device.name}" ${device.role} -> ${role} ("${name}")`)

      // Le connessioni aperte portano ancora il ruolo vecchio, e il fan-out
      // smista per ruolo. Chiuderle e' piu' semplice che mutarle a caldo, e il
      // client si riconnette da solo: se era un Nursery, il close avvisa anche
      // i Parent che non c'e' piu'.
      for (const connection of registry.listByDevice(device.id)) connection.terminate()

      return send(res, 200, { id: device.id, role, name })
    }

    if (method === 'GET' && path === '/events') {
      if (!requireDevice(req) && !isAdmin(req)) return send(res, 401, { error: 'unauthorized' })
      const raw = Number(url.searchParams.get('limit') ?? 50)
      const limit = Number.isFinite(raw) ? Math.min(Math.max(Math.trunc(raw), 1), 500) : 50
      const nurseryId = url.searchParams.get('nurseryId')
      const events = nurseryId
        ? db.listEventsByNursery(nurseryId, limit)
        : db.listRecentEvents(limit)
      return send(res, 200, { events })
    }

    return send(res, 404, { error: 'not_found' })
  }
}
