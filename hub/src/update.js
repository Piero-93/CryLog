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


import { createHash } from 'node:crypto'
import { createReadStream, readFileSync, statSync } from 'node:fs'
import { join } from 'node:path'
import { pipeline } from 'node:stream'

const MANIFEST = 'manifest.json'
export const APK_FILE = 'crylog.apk'

const sha256Of = (path) => createHash('sha256').update(readFileSync(path)).digest('hex')

/**
 * L'APK che questa immagine porta con sé, se c'è.
 *
 * Sta dentro l'immagine e non si scarica da GitHub a runtime, così l'Hub non
 * esce mai su internet e APK e Hub hanno sempre la stessa versione. Il
 * manifest lo scrive la release; qui si controlla che il file ci sia e che
 * dimensione e hash tornino, perché un APK troncato o un manifest di un'altra
 * build installerebbe una versione sbagliata, o niente, su un telefono in camera.
 *
 * Restituisce null, e il motivo in `reason`, quando non c'è nulla da offrire:
 * è il caso normale di un'immagine costruita a mano.
 */
export function loadAppRelease(dir) {
  try {
    const manifest = JSON.parse(readFileSync(join(dir, MANIFEST), 'utf8'))
    const path = join(dir, APK_FILE)

    const { version, versionCode, size, sha256 } = manifest
    if (typeof version !== 'string' || !version) return { release: null, reason: 'manifest senza versione' }
    if (!Number.isInteger(versionCode) || versionCode <= 0) return { release: null, reason: 'manifest senza versionCode' }
    if (statSync(path).size !== size) return { release: null, reason: 'dimensione dell\'APK diversa dal manifest' }
    if (sha256Of(path) !== sha256) return { release: null, reason: 'hash dell\'APK diverso dal manifest' }

    return { release: { version, versionCode, size, sha256, path }, reason: null }
  } catch (err) {
    return { release: null, reason: err.code === 'ENOENT' ? 'nessun APK nell\'immagine' : err.message }
  }
}

/** Il file in streaming: 22 MB non si tengono in memoria per ogni telefono. */
export function sendApk(res, release) {
  res.writeHead(200, {
    'content-type': 'application/vnd.android.package-archive',
    'content-length': release.size,
  })
  // pipeline e non pipe: se il telefono si disconnette a metà download, pipe
  // lascia il file aperto, un descrittore perso per ogni download interrotto.
  pipeline(createReadStream(release.path), res, (err) => {
    if (err) res.destroy()
  })
}
