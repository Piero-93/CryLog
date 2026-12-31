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

import { randomBytes } from 'node:crypto'
import { config } from './config.js'
import { openDatabase } from './db.js'
import { createFcmSender, loadCredentials } from './fcm.js'
import { createHub } from './hub.js'
import { createLogger } from './log.js'

const log = createLogger()

// Una promise rifiutata e dimenticata (una push, un fetch) non lascia lo stato
// del processo in dubbio: si registra e si va avanti, perché abbattere l'Hub
// per questo vorrebbe dire spegnere la sorveglianza di tutta la casa.
process.on('unhandledRejection', (reason) => {
  log.error(`promise rifiutata e non gestita: ${reason?.stack ?? reason}`)
})

// Un'eccezione sfuggita a ogni guardia invece lascia il processo in uno stato
// che non conosciamo (Node stesso sconsiglia di proseguire): si registra e si
// esce con codice 1. Il compose ha `restart: unless-stopped`, quindi l'Hub
// riparte in pochi secondi e i telefoni si riconnettono da soli, meglio di un
// Hub zoppo che sembra vivo.
process.on('uncaughtException', (err) => {
  log.error(`eccezione non gestita, esco: ${err.stack ?? err}`)
  process.exit(1)
})

const db = openDatabase(config.dataDir)

function resolveAdminToken() {
  if (config.adminToken) return config.adminToken

  const stored = db.getSetting('admin_token')
  if (stored) return stored

  const generated = randomBytes(24).toString('base64url')
  db.setSetting('admin_token', generated)
  log.info('admin token generato (serve per creare i codici di pairing):')
  log.info(`    ${generated}`)
  log.info('impostalo come CRYLOG_ADMIN_TOKEN per non dipendere dal database')
  return generated
}

const fcm = createFcmSender({ credentials: resolveFcmCredentials(), log })
function resolveFcmCredentials() {
  if (!config.fcmCredentialsPath) {
    log.info('FCM non configurato: le notifiche arrivano solo ai Parent Node connessi')
    return null
  }
  try {
    const credentials = loadCredentials(config.fcmCredentialsPath)
    log.info(`FCM attivo sul progetto ${credentials.project_id}`)
    return credentials
  } catch (err) {
    log.error(`service account FCM non caricata: ${err.message}`)
    return null
  }
}

const hub = createHub({ config, db, adminToken: resolveAdminToken(), fcm, log })

await hub.start()
log.info(`crylog-hub in ascolto su ${config.host}:${config.port}`)
log.info(`offline dopo ${config.offlineAfterMs / 1000}s senza segnali dal Nursery Node`)

let shuttingDown = false
for (const signal of ['SIGTERM', 'SIGINT']) {
  process.on(signal, () => {
    if (shuttingDown) return
    shuttingDown = true
    log.info(`${signal} ricevuto, chiusura`)
    hub.stop().then(() => {
      db.close()
      process.exit(0)
    })
    // Se un socket resta appeso non trasciniamo giu' il container con noi.
    setTimeout(() => process.exit(0), 5000).unref()
  })
}
