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

// Il rilevamento del Nursery Node: le tre regolazioni.
export const DETECTION = `  // --- Il rilevamento del Nursery Node ------------------------------------
  //
  // Stesse tre regolazioni dell'app, con la stessa traduzione della soglia in
  // sensibilita' e gli stessi preset: lo stesso valore deve leggersi allo
  // stesso modo dal telefono in cameretta e da qui.
  const MOST_SENSITIVE_DB = -60
  const LEAST_SENSITIVE_DB = -5
  const SPAN = LEAST_SENSITIVE_DB - MOST_SENSITIVE_DB
  const MIN_DURATION_PRESETS = [['Poco', 200], ['Normale', 500], ['Molto', 1500]]
  const COOLDOWN_PRESETS = [['30 s', 30000], ['1 min', 60000], ['5 min', 300000]]

  const toThreshold = (percent) => LEAST_SENSITIVE_DB - Math.min(1, Math.max(0, percent / 100)) * SPAN
  const toPercent = (thresholdDb) =>
    Math.round(Math.min(1, Math.max(0, (LEAST_SENSITIVE_DB - thresholdDb) / SPAN)) * 100)

  // Il nome del preset se il valore è uno di quelli, altrimenti il valore
  // stesso: un Nursery Node può annunciare una regolazione fuori dai preset.
  const presetLabel = (presets, value, unit) => {
    const preset = presets.find(([, v]) => v === value)
    if (preset) return preset[0]
    return unit === 's' ? Math.round(value / 1000) + ' s' : value + ' ms'
  }

  const fillPresets = (id, presets, selected, onPick) => {
    $(id).replaceChildren(...presets.map(([label, value]) => {
      const button = document.createElement('button')
      button.type = 'button'
      button.textContent = label
      button.classList.toggle('on', value === selected)
      button.setAttribute('aria-pressed', String(value === selected))
      button.addEventListener('click', () => onPick(value))
      return button
    }))
  }

  const sendDetection = (changes) => {
    const current = detections.get($('nursery').value)
    if (!current || !ws || !greeted) return
    const settings = {
      thresholdDb: current.thresholdDb,
      minDurationMs: current.minDurationMs,
      cooldownMs: current.cooldownMs,
      ...changes,
    }
    ws.send(JSON.stringify({ type: 'configure', to: current.nurseryId, ...settings }))
    $('detectionState').textContent = 'inviata…'
    $('detectionState').className = 'state'
  }

  // I controlli mostrano quello che il Nursery Node ha annunciato, non quello
  // che si e' chiesto: se la richiesta non e' passata, non fingono che sia.
  function showDetection(changedBy) {
    const current = detections.get($('nursery').value)
    $('detectionBlock').hidden = !current
    if (!current) return

    $('detectionTitle').textContent = 'Rilevamento di ' + current.nurseryName
    $('sensitivity').value = toPercent(current.thresholdDb)
    $('sensitivityValue').textContent = toPercent(current.thresholdDb) + '%'
    // La riga che resta in vista a sezione richiusa: le tre regolazioni a parole.
    $('detectionSummary').textContent = 'sensibilità ' + toPercent(current.thresholdDb) + '%'
      + ' · rumori brevi ignorati: ' + presetLabel(MIN_DURATION_PRESETS, current.minDurationMs, 'ms')
      + ' · max 1 avviso ogni ' + presetLabel(COOLDOWN_PRESETS, current.cooldownMs, 's')
    fillPresets('minDuration', MIN_DURATION_PRESETS, current.minDurationMs,
      (value) => sendDetection({ minDurationMs: value }))
    fillPresets('cooldown', COOLDOWN_PRESETS, current.cooldownMs,
      (value) => sendDetection({ cooldownMs: value }))
    $('detectionState').textContent = changedBy ? 'cambiate da ' + changedBy : ''
    $('detectionState').className = 'state' + (changedBy ? ' live' : '')
  }

  $('sensitivity').addEventListener('input', () => {
    $('sensitivityValue').textContent = $('sensitivity').value + '%'
  })
  $('sensitivity').addEventListener('change', () => {
    sendDetection({ thresholdDb: toThreshold(Number($('sensitivity').value)) })
  })`
