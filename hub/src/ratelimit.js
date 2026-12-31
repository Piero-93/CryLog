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

// Limite di frequenza a finestra fissa, in memoria. Basta per un Hub solo, e un
// riavvio che azzera i contatori è un difetto accettabile: lo scopo è frenare
// chi prova codici o token a raffica, non fare contabilità.
//
// Senza `max` il limitatore non limita mai: è così che un test, o una
// configurazione che non lo chiede, lo lascia spento senza un ramo a parte nei
// chiamanti.
export function createRateLimiter({ max, windowMs = 60_000, now = Date.now } = {}) {
  const entries = new Map()

  // Senza potatura la mappa crescerebbe di una voce per ogni IP mai visto.
  const prune = (at) => {
    for (const [key, entry] of entries) {
      if (at - entry.start >= windowMs) entries.delete(key)
    }
  }

  const live = (key, at) => {
    const entry = entries.get(key)
    return entry && at - entry.start < windowMs ? entry : null
  }

  return {
    /** Conta un tentativo. Restituisce false se oltre il limite: va rifiutato. */
    hit(key) {
      if (max === undefined) return true
      const at = now()
      let entry = live(key, at)
      if (!entry) {
        if (entries.size >= 1024) prune(at)
        entry = { start: at, count: 0 }
        entries.set(key, entry)
      }
      entry.count++
      return entry.count <= max
    },

    /** Dice se la chiave ha già esaurito il limite, senza contare niente. */
    isLimited(key) {
      if (max === undefined) return false
      const entry = live(key, now())
      return entry !== null && entry.count >= max
    },

    get size() { return entries.size },
  }
}

// L'indirizzo con cui si raggruppano le richieste. Dietro un proxy l'indirizzo
// del socket è sempre quello del proxy, e un solo cliente insistente
// bloccherebbe tutti: con `trustProxy` si legge l'ultimo valore di
// X-Forwarded-For, cioè quello aggiunto dal proxy stesso. Senza proxy
// l'intestazione la scrive il cliente e non va creduta.
export function clientIp(req, trustProxy = false) {
  if (trustProxy) {
    const forwarded = req.headers['x-forwarded-for']
    if (typeof forwarded === 'string') {
      const last = forwarded.split(',').at(-1).trim()
      if (last) return last
    }
  }
  return req.socket.remoteAddress ?? 'sconosciuto'
}

// I limiti dell'Hub in un posto solo, perché http.js e ws.js devono condividere
// il conteggio dei token sbagliati: un attacco può alternare le due porte.
export function createRateLimits(config, now = Date.now) {
  const windowMs = 60_000
  return {
    trustProxy: config.trustProxy === true,
    pairing: createRateLimiter({ max: config.pairAttemptsPerMinute, windowMs, now }),
    authFailures: createRateLimiter({ max: config.authFailuresPerMinute, windowMs, now }),
    noise: createRateLimiter({ max: config.noiseEventsPerMinute, windowMs, now }),
  }
}
