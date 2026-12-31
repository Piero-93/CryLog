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

import { createSign } from 'node:crypto'
import { readFileSync } from 'node:fs'

const TOKEN_URL = 'https://oauth2.googleapis.com/token'
const SCOPE = 'https://www.googleapis.com/auth/firebase.messaging'

const base64url = (input) => Buffer.from(input).toString('base64url')

/**
 * JWT firmato con la chiave della service account, da scambiare con un access
 * token. Quaranta righe invece di google-auth-library: l'unica cosa che
 * servirebbe di quella libreria e' esattamente questa.
 */
export function buildJwt(credentials, nowSeconds) {
  const header = base64url(JSON.stringify({ alg: 'RS256', typ: 'JWT' }))
  const claims = base64url(JSON.stringify({
    iss: credentials.client_email,
    scope: SCOPE,
    aud: TOKEN_URL,
    iat: nowSeconds,
    exp: nowSeconds + 3600,
  }))

  const signer = createSign('RSA-SHA256')
  signer.update(`${header}.${claims}`)
  const signature = signer.sign(credentials.private_key, 'base64url')

  return `${header}.${claims}.${signature}`
}

/**
 * Il payload porta solo l'identificativo dell'evento.
 *
 * Nessun contenuto, nessuna misura, nessun nome: la notifica e' un campanello,
 * non un messaggio. Google trasporta il fatto che qualcosa e' successo, non
 * cosa. I dettagli il Parent Node se li chiede all'Hub, che sta in casa.
 */
export function buildMessage(deviceToken, data) {
  return {
    message: {
      token: deviceToken,
      // Data-only: la notifica la costruisce l'app, cosi' resta uguale a
      // quella che arriva dal WebSocket.
      data,
      android: {
        priority: 'high',
        ttl: '300s',
      },
    },
  }
}

export const noisePayload = (eventId) => ({ type: 'noise', eventId })

/**
 * Un Nursery Node che sparisce e' piu' grave di un rumore: significa che da
 * quel momento nessuno sta sorvegliando. Deve raggiungere il genitore anche
 * con l'app chiusa, altrimenti se ne accorgerebbe la mattina dopo.
 */
export const offlinePayload = (nurseryId, reason) => ({
  type: 'nursery-offline',
  nurseryId,
  reason,
})

export function loadCredentials(path) {
  const raw = JSON.parse(readFileSync(path, 'utf8'))
  if (!raw.client_email || !raw.private_key || !raw.project_id) {
    throw new Error('service account incompleta: servono client_email, private_key e project_id')
  }
  return raw
}

// Senza un tetto, un Google che non risponde terrebbe appesa per sempre la
// promise di ogni allarme: il fetch di Node non ha timeout di suo.
const REQUEST_TIMEOUT_MS = 10_000

// Pausa prima dell'unico nuovo tentativo su 429 e 5xx: abbastanza da lasciar
// passare un singhiozzo, poco perché la push ha un ttl di cinque minuti.
const RETRY_DELAY_MS = 1_000

// Gli stati con cui FCM dice che il token del telefono non esiste più. Si
// leggono dal corpo dell'errore e non dal solo codice HTTP: un 403 può essere
// una service account senza permessi, e dimenticare per quello il token di un
// Parent Node lo lascerebbe senza push anche dopo aver sistemato il progetto.
// INVALID_ARGUMENT non c'è di proposito: può essere un messaggio malformato per
// un nostro errore, e azzererebbe i token di tutti i genitori. Conta solo se i
// dettagli dicono UNREGISTERED.
const DEAD_TOKEN_STATUSES = new Set(['UNREGISTERED', 'NOT_FOUND'])

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))

async function errorStatuses(res) {
  try {
    const { error } = await res.json()
    const details = Array.isArray(error?.details) ? error.details.map((d) => d?.errorCode) : []
    return [error?.status, ...details].filter(Boolean)
  } catch {
    return []
  }
}

/**
 * Se le credenziali mancano il mittente resta inerte: FCM e' opzionale, e un
 * Hub senza Firebase deve funzionare comunque, solo senza notifiche in
 * background.
 */
export function createFcmSender({
  credentials = null,
  fetchImpl = fetch,
  now = Date.now,
  log = console,
  retryDelayMs = RETRY_DELAY_MS,
} = {}) {
  let accessToken = null
  let expiresAt = 0
  let refreshing = null

  const enabled = credentials !== null

  async function requestAccessToken() {
    const jwt = buildJwt(credentials, Math.floor(now() / 1000))
    const res = await fetchImpl(TOKEN_URL, {
      method: 'POST',
      headers: { 'content-type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({
        grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer',
        assertion: jwt,
      }),
      signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS),
    })

    if (!res.ok) throw new Error(`token rifiutato: HTTP ${res.status}`)

    const body = await res.json()
    accessToken = body.access_token
    expiresAt = now() + body.expires_in * 1000
    return accessToken
  }

  function getAccessToken() {
    // Un minuto di margine: un token scaduto fra la richiesta e l'uso
    // costerebbe una notifica persa.
    if (accessToken && now() < expiresAt - 60_000) return Promise.resolve(accessToken)

    // Un allarme che parte verso tre Parent Node chiede il token tre volte nello
    // stesso istante: con una promise condivisa il rinnovo è uno solo.
    refreshing ??= requestAccessToken().finally(() => { refreshing = null })
    return refreshing
  }

  return {
    enabled,

    /** Restituisce true se consegnato, false se il token va dimenticato. */
    async send(deviceToken, data) {
      if (!enabled) return false

      try {
        const url = `https://fcm.googleapis.com/v1/projects/${credentials.project_id}/messages:send`
        const post = (token) => fetchImpl(url, {
          method: 'POST',
          headers: {
            authorization: `Bearer ${token}`,
            'content-type': 'application/json',
          },
          body: JSON.stringify(buildMessage(deviceToken, data)),
          signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS),
        })

        const token = await getAccessToken()
        let res = await post(token)

        if (res.status === 401) {
          // Il token in cache è stato revocato o è scaduto prima del previsto:
          // se ne chiede uno nuovo e si riprova una volta sola.
          if (accessToken === token) accessToken = null
          res = await post(await getAccessToken())
        } else if (res.status === 429 || res.status >= 500) {
          await sleep(retryDelayMs)
          res = await post(token)
        }

        if (res.ok) return true

        // Nemmeno il 404 basta da solo: lo dà anche un project id sbagliato, e
        // per quello non si devono cancellare i token di tutti. Decide il corpo.
        if (res.status !== 403 && res.status < 500 && res.status !== 401 && res.status !== 429) {
          const statuses = await errorStatuses(res)
          if (statuses.some((status) => DEAD_TOKEN_STATUSES.has(status))) {
            log.warn(`token FCM rifiutato (${statuses.join(', ')}), verrà dimenticato`)
            return false
          }
        }

        // Un 403 è quasi sempre colpa della configurazione del progetto, non
        // del telefono: si segnala e il token resta dov'è.
        log.error(`invio FCM fallito: HTTP ${res.status}`)
        return true
      } catch (err) {
        log.error(`invio FCM fallito: ${err.message}`)
        return true
      }
    },
  }
}
