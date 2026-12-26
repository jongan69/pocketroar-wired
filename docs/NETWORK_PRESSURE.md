# Live sender pressure and deliberate video bitrate relief

PocketRoar reports actual sender-side queue and packet-drop evidence in a
publishing session. This is not a promise of viewer playback or an RF
diagnostic. Current public streaming still has no automatic reconnect,
automatic frame deletion, or production automatic ABR.

## What changed

- Each publish attempt owns one bounded, process-local pressure monitor.
  It samples current queue bytes, requested video budget and cumulative
  dropped video/audio counters on the existing metrics tick. Stats are
  timestamped at callback arrival, not after UI dispatch; stale/out-of-order
  or repeated snapshots cannot manufacture sustained pressure/recovery.
- Queue pressure persisting for at least 1.5 s across fresh evidence triggers
  a link-pressure warning. A recent actual audio packet drop is surfaced
  promptly. Recovery requires sustained fresh low-queue/no-drop evidence
  for four seconds. Unknown/stale metrics are not "healthy"; a low-motion
  low-VBR send rate alone does not trigger a warning. Counter resets do not
  fabricate drops. The estimated queue delay uses the requested wire
  budget and is not actual latency.
- When a fixed-bitrate stream has fresh congestion/audio-loss evidence,
  the operator can deliberately request a single lower video target via
  the quality panel. The suggested step is roughly 25% (rounded down
  to 100 kb/s, floor 800 kb/s), with at least five seconds between requests.
  It is unavailable when there is no fresh relevant evidence, before
  publish acceptance, at floor, after a codec exception, or when the
  independent private ABR experiment is active.
- The existing RootEncoder video-only on-the-fly request changes the video
  target without intentionally changing microphone parameters, raw frame
  cadence, destination, start/stop/reconnect, or the chosen starting preset
  for future sessions. Hardware may ignore the request; report requested
  bitrate rather than claim measured codec output. If it throws, preserve
  the session/last requested setting and stop offering a request. The
  operator checks actual platform playback; the seven-second no-video
  watchdog and deliberate Stop are unchanged.
- No new network requests, uploaded telemetry, identifiers, endpoints,
  credentials, recordings, persistent diagnostics or analytics. The
  session summary exposes coarse status/change count only, freezes at Stop,
  and is cleared with the process. The existing private adaptive video
  bitrate-plus-frame-pressure experiment remains private and unchanged.

## Verification scope

Deterministic JVM tests cover fresh sustained queue pressure, low-motion
empty queue, audio drops, stale/repeated and out-of-order samples, counter
resets, transient video drop, explicit decrement/cooldown/floor and finished
local session diagnostics. The managed API34/API36 portable instrumentation
test uses the **real pinned RootEncoder local H.264 recording path** and
a deterministic pressure fixture to request a new video bitrate mid-record,
then checks encoded sample timestamps and full decode across the change.
The fixture uses synthetic frames and NoAudioSource, never starts RTMP or
microphone/camera/network. It tests a codec request and local decode, not
actual output bitrate, a private/live receiver, microphone A/V, cellular
handover, background execution or physical camera congestion.

Prior [private receiver studies](FIELD_TEST.md) reported promising reduced
sender drops for a private adaptive bitrate + frame pressure combination,
but real-camera repeat/thermal/audio continuity/receiver qualification
remain incomplete. Do not activate automatic public adaptation or imply
100x performance. The simpler manual lower target is opt-in by deliberate
tap and preserves control. Before broader automation, repeat matched
actual Sony/DJI camera→private receiver under realistic motion, measured
bandwidth steps, packet gaps and recovery, mic continuity, thermal/battery,
Wi-Fi/cellular changes and verified received cadence/quality. Any apparent
sender improvement with degraded decode or audio is not qualification.
