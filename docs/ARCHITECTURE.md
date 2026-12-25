# Architecture

## Pass video once through the phone

Sony A6700 (UVC / MJPEG at 1280×720/30) → Android USB permission and camera helper → native Surface → one GL path for preview/optional static texture → hardware H.264 → RTMPS directly to the chosen provider. Phone microphone → AAC, clocked by the same session. No JPEG conversion in application code, per-frame bitmap work, screen capture, local transcoding relay, or duplicate encoder. The preview is not proof of a received stream. The source reports its negotiated input and uses either a one-shot native frame callback or two advancing input SurfaceTexture timestamps to establish actual preview readiness; the callback is removed and timestamp polling stops rather than copying frames continuously.

Native Android Activity instead of a second cross-platform runtime is a deliberate choice for this slice. RootEncoder owns the media engine; the Android source owns USB session identity and permission. Pattern generation is reachable only in the private Wi-Fi lab on debug builds. The public destination flow requires explicit per-session confirmation.

## The parts worth borrowing

- [LifeStreamer](https://github.com/dimadesu/LifeStreamer): one USB session for preview plus encoder, a separate uplink policy, and an on-device comparison for weak-network behavior. GPL-3.0 app code is not copied. No SRT relay in the baseline; consider it only if measured loss/recovery beats direct Wi-Fi RTMPS at the same upstream cost.
- [KrinikCam](https://github.com/MikalaiKryvusha/KrinikCam): source state separate from UI, exact attach/detach handling, and pragmatic static graphics. Its field bug reports are test cases, not reasons for global exception suppression. No competitor app code copied.
- [RootEncoder](https://github.com/pedroSG94/RootEncoder/tree/2.8.2) plus [UVCAndroid](https://github.com/shiyinghan/UVCAndroid): versioned dependencies for the engine and camera. License, native ABI and transitive audit before external distribution.
- PocketRoar stays untouched. Its larger source registry and provider modules are useful boundaries if we later integrate instead of duplicating.

## Operation and recoverability

The UI is an operator monitor: actual USB feed, selected preset, whether ingest connected, and sent/dropped packets. A bare socket acknowledgement is not Live. There is no automatic restart; unplug and reconnect require a new verified preview and deliberate start. A foreground service with a persistent Stop control is proposed for screen-lock survival, but only after lifecycle and restart tests. Current foreground-only behavior is documented, not hidden.

Preset targets: 2.5 / 3.5 / 4.5 Mbps, 720p30 only. The handset selected its hardware Qualcomm encoder and requested CBR in the local benchmark. Requested bitrate is not a measurement; real motion scenes, provider playback, frame clocks and long-duration thermal tests decide final settings. Do not output upscaled 1080p from a 720p capture. Headroom and stalls matter more than sending the biggest number.

## Kick account connection and chat

Kick provides an official [stream-key scope](https://github.com/KickEngineering/KickDevDocs/blob/main/scopes/scopes.md), [app setup](https://github.com/KickEngineering/KickDevDocs/blob/main/getting-started/kick-apps-setup.md) and [webhooks](https://github.com/KickEngineering/KickDevDocs/blob/main/events/introduction.md). Review the existing PocketRoar control plane before building another. A secure deployment needs the approved app registration, an HTTPS OAuth callback, and a server-held secret if required by Kick's exchange. Never embed a confidential client secret in an APK. Scope only what is necessary; no passwords, public chat scraping, or credentials in diagnostics. Chat is a bounded, off-video view populated by a verified webhook relay only if granted. No chat/overlay loop should touch the encoder path.

## Network and reliability research backlog

Prioritize measured improvements rather than speculative pipeline complexity:

1. **Queue-aware bitrate (current private experiment):** use RootEncoder's byte-accurate sender-report callback and bounded encoder updates; validate with a shaped local link, not low-motion wire bitrate. A growing queue is a latency risk even before its frame capacity is exhausted. Reserve AAC budget and do not drop arbitrary encoded reference frames.
2. **Camera continuity:** use clocked slate frames with the existing encoder/audio/ingest lifecycle. Hold the slate until the next source provides a current frame, guard stale callbacks by source generation, and request a new keyframe once the replacement feeds actual video. Physical hub swaps remain a release gate.
3. **Network interruption:** investigate a session-scoped reconnect policy with jittered, bounded backoff and a persistent Stop action. Never restart a stopped or ended public session implicitly. Separate network loss from camera loss so receiver state stays predictable.
4. **Battery and thermals:** measure screen-on/off, sustained encode and queue drops at identical settings before proposing foreground services, wake locks or adaptive frame rates. Keep wake locks session-scoped if supported; avoid a second media encoder or continuous CPU frame copies. The separately gated native UVC optimization needs physical A/B evidence.

See the actual [LifeStreamer RTMP regulator](https://github.com/dimadesu/LifeStreamer/blob/main/app/src/main/java/com/dimadesu/lifestreamer/bitrate/RtmpSendDurationBitrateRegulator.kt), [KrinikCam RTMP session](https://github.com/MikalaiKryvusha/KrinikCam/blob/main/feature/streaming/src/main/kotlin/com/kriniks/kcam/feature/streaming/rtmp/RtmpStreamer.kt) and [KrinikCam compositor](https://github.com/MikalaiKryvusha/KrinikCam/blob/main/feature/streaming/src/main/kotlin/com/kriniks/kcam/feature/streaming/gl/CompositorVideoSource.kt) for architectural evidence, not copied implementations.
