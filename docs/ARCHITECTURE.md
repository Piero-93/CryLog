# Architecture

This document records *why* CryLog is built the way it is. For what it does and how to install it,
see the [README](../README.md).

## Components

```
                    ┌──────────────────────────────┐
                    │   Hub (Docker, homelab)      │
                    │   crylog.<tailnet>.ts.net    │
                    │                              │
   noise event      │  ┌────────────────────────┐  │   WS (app in foreground)
   ───────────────► │  │ notification fan-out   │ ─┼──────────────────────────►
                    │  │ device registry        │  │   FCM (fallback)
                    │  │ WebRTC signaling       │ ─┼──────────────────────────►
                    │  │ offline watchdog       │  │
                    │  │ event log (SQLite)     │  │
                    │  └────────────────────────┘  │
                    └──────────────────────────────┘
        ▲                                                        ▲
        │ persistent WS (heartbeat)                              │ WS
        │                                                        │
┌───────┴────────┐                                      ┌────────┴───────┐
│  Nursery Node  │ ◄══════ WebRTC media, P2P ══════════►│  Parent Node   │
│                │         DTLS-SRTP inside             │                │
│  mic + camera  │         WireGuard/Tailscale          │  audio/video   │
└────────────────┘                                      └────────────────┘
```

The Hub never sees or relays media. It brokers the connection and then gets out of the way.

## Decisions

### Noise detection runs in its own foreground service, separate from streaming

This is the load-bearing decision of the whole design. A baby monitor that only alerts you while
someone happens to be watching a stream is not a baby monitor. Detection therefore has no dependency
on streaming: its foreground service starts when the Nursery Node is armed and stops when it is
disarmed, regardless of whether any Parent Node is connected.

The corollary is that a dropped stream degrades the experience but never the safety property.

### Two audio captures, and it should be one

Noise detection is always running and WebRTC also wants the microphone, so while a stream is open
the Nursery Node holds **two** `AudioRecord` instances. It works — verified on Android 14 — and it
is why `minSdk` is 29, where concurrent capture became officially supported. It is also fragile by
construction, and depends on a device being willing to grant the second one.

The fragility is real but has not bitten yet, and that is worth recording precisely, because the
symptom it would produce is easy to blame it for. On a Redmi Note 13 running Android 14,
`dumpsys audio` reports both clients — `src:MIC` for detection and `src:VOICE_COMMUNICATION` for
WebRTC — as `not silenced` at the same time, and stopping detection while a Parent Node listens
changes nothing about the stream. When a stream once arrived carrying only silence, this design was
the first suspect and it was innocent; the cause was a sink that outlived its session.

The intended design is a single capture with two consumers: the WebRTC SDK's
`JavaAudioDeviceModule` owns the microphone and the `NoiseDetector` reads the same buffers through
`SamplesReadyCallback`. It is not written yet. This section used to claim it was.

The two captures are not the same audio, and merging them has to choose. Detection opens `MIC`, raw.
WebRTC opens `VOICE_COMMUNICATION`, which on many phones carries the manufacturer's voice processing,
and then applies its own software echo cancellation, gain control and noise suppression, which are
on by default because the audio source is created without constraints. Only the hardware echo
canceller and noise suppressor are switched off. On the Xiaomi and Poco phones tried, breathing and
bedding rustle still come through, so the stream is left as it is. `SamplesReadyCallback` hands
over the samples before WebRTC's processing but after the phone's, so a single capture fed from
`VOICE_COMMUNICATION` would move detection off raw audio. Thresholds tuned on `MIC` would then
have to be checked again.

### WebRTC has to be told about the tailnet

WebRTC's Android network monitor enumerates the networks `ConnectivityManager` reports, and the
Tailscale `tun` is not among them. With the monitor on, the ICE candidates contain only physical
interfaces: the media then travels over the local LAN and works **only while both phones are on the
same Wi-Fi**, which is easy to mistake for working everywhere.

`WebRtcFactory` therefore disables that monitor, which sends WebRTC back to enumerating interfaces
from the system, `tun` included. Both tailnet addresses then appear, v4 and v6, and a Parent Node on
mobile data alone reaches a Nursery Node on someone else's Wi-Fi.

The trade is that WebRTC no longer receives network-change notifications. `ListenService` watches
connectivity itself and knows what to reopen, so a network change costs a few seconds of silence
instead of no connection at all away from home.

### Monitoring cannot resume on its own

Since Android 14 a foreground service of type `microphone` will not start from a background process
— the constraint is on `RECORD_AUDIO` being a while-in-use permission, so it applies to
`BOOT_COMPLETED` and to every other broadcast alike. Attempting it does not even leave an error to
handle: `startForegroundService` succeeds and queues the start, then the service dies with a
`SecurityException` and the system backs off for half an hour.

So the Nursery Node warns instead, on its own high-importance channel, and waits to be reopened. The
platform is right to forbid the rest: an app that turns the microphone back on by itself, quietly,
is exactly what these rules exist for.

### WebRTC only, behind a transport interface

The original design called for RTSP *and* WebRTC. RTSP was dropped:

- A multi-client RTSP server on Android means writing RTP packetisation, session handling and RTCP.
  The maintained Android libraries in this space (RootEncoder) are *publishers*, not servers.
- Its only real advantage — not needing the Hub — is moot, because the Hub is needed for
  notifications anyway.
- WebRTC gives sub-second latency, congestion control, and talk-back essentially for free.

`StreamTransport` still exists as an interface, so a second transport can be added without touching
the UI or the domain logic. It has exactly one implementation today.

### Two notification channels, deduplicated by event id

A WebSocket to the Hub is instant but dies when Android puts the app to sleep. FCM survives Doze but
is not instant and depends on Google. So: the WebSocket carries events whenever it is open, FCM
covers everything else, and the Parent Node discards duplicates by event id.

Snoozing alerts lives on the Parent Node and nowhere else: it stores the instant the snooze ends,
and the three places where a noise event becomes a notification compare it with the clock. The push
still arrives and is discarded, on purpose — the Hub would otherwise have to know which phone is
asleep, and a snooze it forgot to lift would be a silence nobody can see. Only noise is snoozed. A
Nursery Node that stops or vanishes, and a stream gone mute, keep raising their alarms, because
muting a noise must never be mistaken for nobody watching.

The FCM payload carries only an event id. No audio, no measurements, no content — the notification
is a doorbell, not a message.

### The APK travels inside the Hub image

Phones update from the Hub, so they only ever talk to the Hub, at home or over the tailnet. The Hub
could have fetched the APK from GitHub at run time, and the release workflow bakes it into the image
instead: the Hub never needs the internet, there is no cache, token or rate limit to manage, and the
APK is always the same version as the Hub that serves it. The cost is the order — update the Hub,
then the phones — and 22 MB of image. `release.yml` therefore builds the APK first and the image after
it, and a failed APK means no image: the two must not diverge. The Hub checks size and hash against
`manifest.json` before offering anything, and the phone checks them again before asking Android to
install. Replacing the package kills the process, so the install outcome comes back to a receiver and
not to the code that started it.

### The Parent Node has no foreground service by default

Continuous listening is opt-in. Without it, the Parent Node holds no wakelock and no service: the
WebSocket lives only while the app is in the foreground, and FCM covers the rest. Turning on
continuous listening starts a `mediaPlayback` foreground service that keeps both the audio and the
WebSocket alive with the screen off.

### Silence must never be ambiguous

The dangerous failure mode of a baby monitor is not a crash — it is a connection that is technically
alive but carrying nothing, which is indistinguishable from a quiet room.

Therefore the watchdog does not trust ICE state; it checks that audio frames are actually arriving.
It ticks every two seconds and reads one timestamp, `StreamLevel.lastFrameAtMs`, written by the sink
attached to the remote audio track. Ten seconds without a frame and the session counts as mute;
thirty and the Parent Node raises an audible alarm on a notification channel exempt from Do Not
Disturb.

Recovery is a full session teardown and reopen, not an ICE restart — `ListenService.reopenSession`
calls `stop()` then `start()` — with backoff doubling from two seconds to thirty. Separately, the
Hub watches Nursery Node heartbeats, every thirty seconds, and notifies every Parent Node when one
goes ninety seconds without reporting.

**What this makes load-bearing, and it is not obvious**: that timestamp is only as trustworthy as
the sink writing it. A sink left attached to a session that no longer exists keeps delivering 10 ms
blocks of digital silence, which update the timestamp exactly like real audio — so a dead session
can hold the watchdog open and keep the alarm quiet while nothing is arriving. That is not a
hypothetical: it shipped, and it is why `WebRtcTransport` now keeps the sink in `remoteAudioSink`
and detaches it both in `stop()` and before attaching a new one in `onTrack`.

The invariant to preserve is therefore narrower than "call removeSink": **no sink may outlive the
session that created it**, because the alarm this whole document is built around is disarmed by its
silence.

### The Hub has one runtime dependency

Node 24's standard library covers nearly everything the Hub needs: `node:http`, `node:crypto` for
pairing tokens and the FCM JWT, `node:sqlite` for storage. `node:sqlite` is a release candidate
rather than fully stable, so all database access is confined to `hub/src/db.js`; if the API shifts,
one file changes.

The exception is **`ws`**, and it is deliberate: Node ships a WebSocket *client* in its standard
library but no *server*, and the Hub needs to accept connections rather than open them. So the rule
is an intention rather than a count — every dependency has to justify itself against the
maintenance it costs — and `ws` is the one that does.

### Pairing

The Hub issues a single-use code of eight characters, typed by hand — there is no QR code, and the
app has no scanner. The alphabet has 32 symbols and leaves out `I`, `L`, `O` and `U`, so nothing in
it can be misread as a digit or turn into a word; the app shows it split 4-4 for the same reason.
A device exchanges the code for a permanent token, of which the Hub stores only a SHA-256 hash, and
marks the code used. Every WebSocket connection presents its token.

Codes are generated from the Hub's own page, and an already-paired device can issue one too — which
is what makes it possible to add a phone without a terminal and without the admin token.

Tailscale already restricts who can reach the Hub, but network position alone is not authentication:
anything on the tailnet could otherwise register itself as a Parent Node and receive alerts.

## Testability

Domain logic is kept free of Android and network types so it can be tested without an emulator or a
live connection:

- `core/` in the Android app is plain Kotlin — threshold logic, pairing state, Hub protocol types.
- Hardware sits behind `NoiseDetector` and `StreamTransport`.
- `parent/StreamLevel` is a plain object too, which is why the watchdog's input can be tested
  without a device.
- On the Hub, fan-out and pairing are pure functions over the registry; transport is injected.

The regression that matters most here is a silent one in detection: nobody notices until the night
it is needed.

### The blind spot, stated plainly

`WebRtcTransport` is not reachable from a JVM test, and the sink lifecycle lives inside it. It calls
`android.util.Log`, the module sets no `testOptions { unitTests.isReturnDefaultValues = true }`,
there is no Mockito or Robolectric, and `addSink`/`removeSink` are native calls on `org.webrtc`
types inside a private inner class. There is no seam.

So the tests around the sink bug cover what it *did* — silence updating the watchdog timestamp,
a second sink hollowing out the chart — and not the detach that fixes it. Remove `removeSink` again
and the suite stays green. Today that gap is covered by a manual check: with a session cycled a few
times, the level chart must still draw every slot, one bar every 5.7 px at the width it renders at,
rather than every second or third.

Closing it properly means extracting the sink's lifecycle into a plain Kotlin class. That would also
turn the invariant above — no sink outlives its session — from a convention held in two places into
something the type system keeps. It has not been done, and this paragraph exists so the omission is
a decision rather than an oversight.
