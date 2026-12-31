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

// Il grafico dei livelli.
export const GRAPH = `  // --- Il grafico dei livelli ----------------------------------------------
  //
  // Stessa domanda a cui risponde il grafico dell'app: una cameretta silenziosa
  // e uno stream che non porta niente suonano identici, un grafico piatto e uno
  // che si muove no. Stessa geometria: 150 fette su trenta secondi, quindi una
  // lettura ogni 200 ms, e le barre al pavimento non si disegnano affatto.
  const SILENCE_DB = -100
  const SLOTS = 150
  const history = new Float32Array(SLOTS).fill(SILENCE_DB)
  let audioCtx = null
  let meter = null

  // Il livello che vede il rilevatore del Nursery Node, con la sua soglia,
  // dal canale dati che il Nursery apre accanto all'audio. Quello misurato qui
  // e' l'audio arrivato, dopo codec ed elaborazione: una soglia disegnata
  // sopra quello mentirebbe. Come nell'app, vale solo finche' arrivano sia i
  // livelli sia i pacchetti audio: un canale vivo accanto a un audio fermo
  // mostrerebbe una cameretta che si muove mentre non si sente niente.
  const detectorHistory = new Float32Array(SLOTS).fill(SILENCE_DB)
  let detectorThreshold = null
  let detectorAt = 0
  let audioAt = 0
  let audioPackets = 0
  let statsTimer = null
  const FRESH_MS = 2000

  const detectorFresh = () => {
    const now = Date.now()
    return detectorThreshold !== null && now - detectorAt < FRESH_MS && now - audioAt < FRESH_MS
  }

  const cssVar = (name) =>
    getComputedStyle(document.documentElement).getPropertyValue(name).trim()

  const drawChart = () => {
    const canvas = $('level')
    const ratio = window.devicePixelRatio || 1
    const width = canvas.clientWidth
    const height = canvas.clientHeight
    if (!width || !height) return
    if (canvas.width !== width * ratio || canvas.height !== height * ratio) {
      canvas.width = width * ratio
      canvas.height = height * ratio
    }

    const ctx = canvas.getContext('2d')
    ctx.setTransform(ratio, 0, 0, ratio, 0, 0)
    ctx.clearRect(0, 0, width, height)

    const slot = width / SLOTS
    const bar = Math.max(1, slot * 0.7)
    const toY = (db) => height * Math.min(1, Math.max(0, 1 - (db - SILENCE_DB) / -SILENCE_DB))
    const fromDetector = detectorFresh()
    const levels = fromDetector ? detectorHistory : history
    const threshold = fromDetector ? detectorThreshold : null
    const barColor = cssVar('--bar') || '#2f6fed'
    const overColor = cssVar('--danger') || '#c0362c'

    for (let i = 0; i < SLOTS; i++) {
      const level = levels[i]
      const top = toY(level)
      if (top >= height) continue
      ctx.fillStyle = threshold !== null && level >= threshold ? overColor : barColor
      ctx.fillRect(i * slot, top, bar, height - top)
    }

    if (threshold === null) return
    const y = toY(threshold)
    ctx.strokeStyle = cssVar('--muted') || '#5b6472'
    ctx.lineWidth = 1.5
    ctx.setLineDash([6, 4])
    ctx.beginPath()
    ctx.moveTo(0, y)
    ctx.lineTo(width, y)
    ctx.stroke()
    ctx.setLineDash([])
  }

  const stopMeter = () => {
    if (meter) { clearInterval(meter); meter = null }
    if (statsTimer) { clearInterval(statsTimer); statsTimer = null }
    if (audioCtx) { audioCtx.close(); audioCtx = null }
    history.fill(SILENCE_DB)
    detectorHistory.fill(SILENCE_DB)
    detectorThreshold = null
    detectorAt = 0
    audioAt = 0
    audioPackets = 0
    drawChart()
  }

  // L'analizzatore restituisce silenzio anche quando non arriva niente: per
  // sapere se l'audio scorre davvero si contano i pacchetti ricevuti.
  const watchAudio = (conn) => {
    statsTimer = setInterval(async () => {
      try {
        const stats = await conn.getStats()
        stats.forEach((report) => {
          if (report.type !== 'inbound-rtp' || report.kind !== 'audio') return
          if (report.packetsReceived > audioPackets) {
            audioPackets = report.packetsReceived
            audioAt = Date.now()
          }
        })
      } catch {
        // Una connessione gia' chiusa non ha statistiche: ci pensa stopMeter.
      }
    }, 500)
  }

  const onLevel = (event) => {
    try {
      const level = JSON.parse(event.data)
      detectorHistory.copyWithin(0, 1)
      detectorHistory[SLOTS - 1] = level.levelDb
      detectorThreshold = level.thresholdDb
      detectorAt = Date.now()
    } catch {
      // Un livello illeggibile si perde: il prossimo arriva fra 200 ms.
    }
  }

  const startMeter = (stream) => {
    stopMeter()
    const Ctx = window.AudioContext || window.webkitAudioContext
    if (!Ctx) return
    audioCtx = new Ctx()
    const analyser = audioCtx.createAnalyser()
    analyser.fftSize = 2048
    audioCtx.createMediaStreamSource(stream).connect(analyser)
    const samples = new Float32Array(analyser.fftSize)

    meter = setInterval(() => {
      analyser.getFloatTimeDomainData(samples)
      let sum = 0
      for (let i = 0; i < samples.length; i++) sum += samples[i] * samples[i]
      const rms = Math.sqrt(sum / samples.length)
      const level = rms > 0 ? Math.max(SILENCE_DB, 20 * Math.log10(rms)) : SILENCE_DB
      history.copyWithin(0, 1)
      history[SLOTS - 1] = level
      drawChart()
    }, 200)
  }

  addEventListener('resize', drawChart)

  const play = async () => {
    try {
      await $('audio').play()
      setState('in ascolto', 'live')
    } catch {
      // L'autoplay puo' rifiutare se il gesto dell'utente e' ormai scaduto:
      // dirlo, invece di restare muti senza spiegazioni.
      setState('audio bloccato dal browser: tocca di nuovo Ascolta', 'bad')
    }
  }

  const openPeer = () => {
    // Nessun server ICE: sulla tailnet i due capi si vedono direttamente, e un
    // TURN non c'e' comunque.
    const conn = new RTCPeerConnection({ iceServers: [] })

    conn.ondatachannel = (event) => {
      if (event.channel.label === 'level') event.channel.onmessage = onLevel
    }

    conn.ontrack = (event) => {
      $('audio').srcObject = event.streams[0]
      // Il grafico legge lo stesso stream che sta suonando: in Chrome un
      // MediaStream non scorre finche' qualcuno non lo riproduce davvero.
      startMeter(event.streams[0])
      play()
    }

    conn.onicecandidate = (event) => {
      if (!event.candidate) return
      sendSignal({
        kind: 'ice',
        candidate: event.candidate.candidate,
        sdpMid: event.candidate.sdpMid,
        sdpMLineIndex: event.candidate.sdpMLineIndex,
      })
    }

    conn.onconnectionstatechange = () => {
      if (conn.connectionState === 'failed') stopListening('connessione fallita')
      if (conn.connectionState === 'disconnected') setState('connessione persa', 'bad')
    }

    return conn
  }

  const onOffer = async (payload) => {
    pc = openPeer()
    watchAudio(pc)
    await pc.setRemoteDescription({ type: 'offer', sdp: payload.sdp })
    const answer = await pc.createAnswer()
    await pc.setLocalDescription(answer)
    sendSignal({ kind: 'answer', sdp: answer.sdp })
  }

  const onHubMessage = async (message) => {
    if (message.type === 'welcome') {
      greeted = true
      if (listening) requestStream()
      return
    }

    if (message.type === 'detection') {
      detections.set(message.nurseryId, message)
      if (message.nurseryId === $('nursery').value) showDetection(message.changedBy)
      return
    }

    if (message.type === 'nursery-offline') {
      detections.delete(message.nurseryId)
      showDetection()
      return
    }

    if (message.type === 'error' && message.code === 'nursery_offline') {
      $('detectionState').textContent = 'Nursery Node non collegato'
      $('detectionState').className = 'state bad'
      return
    }

    if (message.type === 'signal-undelivered') {
      stopListening(message.reason === 'offline'
        ? 'il Nursery Node non è collegato'
        : 'destinatario sconosciuto')
      return
    }

    if (message.type !== 'signal' || message.from !== nurseryId) return

    const payload = message.payload || {}

    if (payload.kind === 'offer') return onOffer(payload)

    if (payload.kind === 'ice') {
      if (!pc) return
      try {
        await pc.addIceCandidate({
          candidate: payload.candidate,
          sdpMid: payload.sdpMid,
          sdpMLineIndex: payload.sdpMLineIndex,
        })
      } catch {
        // Un candidato rifiutato non affonda la sessione: ne arrivano altri.
      }
      return
    }

    if (payload.kind === 'busy') stopListening('il Nursery Node ha già il massimo di ascoltatori')
    if (payload.kind === 'stop') stopListening('sessione chiusa dal Nursery Node')
  }

  function stopListening(why) {
    if (listening) sendSignal({ kind: 'stop' })
    listening = false
    stopMeter()
    if (pc) { pc.close(); pc = null }
    $('audio').srcObject = null
    $('listen').textContent = 'Ascolta'
    $('listen').classList.remove('ghost')
    $('listen').disabled = false
    setState(why || '', why ? 'bad' : '')
  }

  const startListening = async () => {
    $('listenError').hidden = true
    nurseryId = $('nursery').value
    if (!nurseryId) return listenError('Nessun Nursery Node accoppiato.')

    $('listen').disabled = true
    setState('accoppiamento…')

    let token
    try {
      token = await ensureDevice()
    } catch (err) {
      $('listen').disabled = false
      setState('')
      return listenError(err.message)
    }

    listening = true
    $('listen').textContent = 'Interrompi'
    $('listen').classList.add('ghost')
    $('listen').disabled = false

    // La connessione all'Hub e' gia' aperta se questo browser era accoppiato;
    // altrimenti si apre ora, e la richiesta parte al benvenuto.
    if (ws && greeted) return requestStream()
    setState("connessione all'Hub…")
    connectHub()
  }

  const requestStream = () => {
    setState('richiesta inviata')
    sendSignal({ kind: 'request', video: false, talkBack: false })
  }

  /**
   * La connessione all'Hub resta aperta finche' la pagina e' aperta, non solo
   * mentre si ascolta: le impostazioni del rilevamento arrivano da li', e
   * regolarle non deve costare l'apertura di uno stream.
   */
  const connectHub = () => {
    const token = localStorage.getItem(DEVICE)
    if (!token || ws) return

    greeted = false
    const scheme = location.protocol === 'https:' ? 'wss://' : 'ws://'
    const socket = new WebSocket(scheme + location.host + BASE + '/ws?token=' + encodeURIComponent(token))
    ws = socket

    socket.onmessage = (event) => {
      try {
        onHubMessage(JSON.parse(event.data))
      } catch {
        // Un messaggio illeggibile non deve buttare giu' la sessione.
      }
    }

    socket.onclose = async (event) => {
      if (ws !== socket) return
      ws = null
      const wasGreeted = greeted
      greeted = false
      detections.clear()
      showDetection()

      if (!wasGreeted && await tokenRejected(token)) {
        // Rifiutato davvero: il token si butta via, cosi' il prossimo
        // Ascolta riaccoppia invece di ripetere per sempre lo stesso errore.
        localStorage.removeItem(DEVICE)
        showPairBox()
        if (listening) stopListening('questo browser non è più accoppiato: premi di nuovo Ascolta')
        return
      }

      if (listening) stopListening(wasGreeted ? closeReason(event) : 'Hub non raggiungibile')
      setTimeout(connectHub, 5000)
    }
  }

  // Una chiusura prima del benvenuto puo' essere un token rifiutato o solo
  // un Hub che non risponde, e il browser non dice quale: lo si chiede. Senza,
  // un Hub in riavvio faceva dimenticare a questo browser il suo accoppiamento.
  const tokenRejected = async (token) => {
    try {
      const res = await fetch(BASE + '/devices', { headers: { authorization: 'Bearer ' + token } })
      return res.status === 401
    } catch {
      return false
    }
  }`
