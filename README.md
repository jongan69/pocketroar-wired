# PocketRoar Wired

<img src="assets/banner.svg" alt="PocketRoar Wired — camera on a cable, phone on the uplink" width="100%">

[![Android verification](https://github.com/jongan69/pocketroar-wired/actions/workflows/verify.yml/badge.svg?branch=main)](https://github.com/jongan69/pocketroar-wired/actions/workflows/verify.yml)

**Physical proof:** Sony A6700 • Moto G Play (2024) • 720p30 • USB hub • Kick viewer playback.

**Leave the streaming backpack at home.** A camera-first Android IRL livestreaming encoder for USB video cameras (Sony Alpha verified, DJI Osmo Pocket experimental), Kick, and secure custom RTMPS. Plug a compatible mirrorless camera into an Android phone (use a USB-C OTG hub when necessary), and let the phone hardware-encode H.264/AAC and send the stream directly to your platform. No laptop, dedicated hardware encoder, cloud transcoding service, or additional cellular modem in the verified Wi-Fi setup.
Independent of PocketRoar's existing application; unofficial, not affiliated with Sony, DJI, Kick, or TikTok.

**Status: early engineering alpha.** Short Sony-to-Kick viewer playback is verified, not production certification. This consolidated source includes owner engineering features and release qualification tooling, not a new distributed build. [Current source status and exact evidence](docs/CONSOLIDATED_RELEASE_STATUS.md) distinguish the installed owner build, default unsigned release and held all-ABI native candidate. Sustained quality, physical recovery, platform and Play release gates remain open.

## Follow development or request beta information

This repository contains the early verified engineering source. A separately held owner-debug candidate explores DJI UVC 1.5 compatibility, explicitly armed USB camera recovery, optional rear-phone fallback (off by default), portrait chat monitoring, background foreground-service continuity and a compact local sender-health/activity monitor. These changes are **not a public release** and have distinct hardware, runtime and distribution gates. The [owner candidate source](https://github.com/jongan69/pocketroar-wired/tree/held/irl-reconnect-history) and [release-preparation review](docs/LAUNCH_PATH_REVIEW.md) distinguish tested code from actual public distribution.

- [Verified field tests](docs/FIELD_TEST.md) and [hardware requirements](docs/SONY_USB_COMPATIBILITY.md).
- [Beta information](mailto:jongprofile@gmail.com?subject=PocketRoar%20Wired%20beta%20interest) — share your phone model, camera model and streaming service only. Do not send keys, passwords, private footage or sensitive information. This is not a test invitation or guarantee of availability.
- [Project privacy policy](https://pages.jongan.com/pocketroar-wired/) and [independent camera integration services](https://pages.jongan.com/services/).

There is no verified public Play Store listing or qualified downloadable public APK. Do not obtain an unofficial build from a third-party mirror. See the [draft product overview](site/overview/index.html); publication is separately reviewed.

## What this build does

- Uses a stock Sony camera in USB Streaming mode, a USB data cable, and Android USB host permission. No root, nearby network camera, laptop encoder, or vendor cloud is needed in the intended capture path.
- Starts with H.264 1280×720, 30 fps, two-second keyframe target, three bitrate presets, and phone-mic AAC. The Moto has USB 2.0, so the A6700's native USB Streaming input is targeted at 720p. A short 30 fps physical test passed; sustained reliability and mobile uplink are still test gates.
- Requires advancing input frames before broadcast. Users explicitly select USB or supported front/rear phone camera. The foreground service owns an explicitly started session; Home detaches the monitor rather than recreating the encoder. Engineering USB recovery can preserve the session on a reconnecting slate; automatic rear-camera fallback is default off, separately gated and requires explicit consent. Release defaults retain the direct UVC path pending physical qualification. No unattended restart.
- Studio’s **Session diagnostics** summarizes the current or most recent broadcast attempt: sent/dropped video and audio packets, requested bitrate/FPS, measured upload, peak queue, and coarse network/power/thermal changes. The sampled, local-only state belongs to the active session, including a bounded recent transition history. The previous stopped attempt is frozen until the next starts; no upload, persistent file, credentials, identifiers, or media are included. Packet counts do not prove viewer playback.
- Has opt-in static watermark/custom graphic. Default is no overlay. No video-encoded chat, camera-side profile changes, screen capture, or analytics.
- Takes an RTMPS server and stream key from the selected platform's dashboard. The URL and key can be remembered separately per platform using Android Keystore encryption; use Save for setup and Forget to remove one platform. Destination and credentials can be edited during camera preview; encoder settings remain locked until Stop and destination settings lock at broadcast start. The private lab never remembers credentials. **This is not platform login.** Kick account linking and chat posting are not implemented. The optional signed-out read-only public Kick dock is separate from video; its physical delivery is unverified. If Android reclaims the chat renderer, the dock releases it and retries with the existing bounded budget while visible; a crashing page or access restriction never retries automatically. YouTube and Twitch have separately held secure destination profiles without provider playback qualification. TikTok is a [documented research spike](docs/TIKTOK_LIVE_SPIKE.md) with an experimental private debug-only external-encoder target; account eligibility and actual playback remain unverified. See the [creator control plane](docs/CREATOR_CONTROL_PLANE.md) for the metadata and account-linking implementation gates.

## Why Wired?

A mirrorless-camera stream can offer real optical depth, manual exposure and the lens you already own. An Android handset can replace the separate encoder for a lightweight rig, with one native media pipeline and a local viewfinder. IRL streamers, creators, event videographers, mobile broadcasting developers and camera enthusiasts can inspect the physical evidence rather than rely on a feature checklist.

| Capability | Current evidence |
| --- | --- |
| Sony A6700 direct UVC via USB-C/OTG → Android | Physical Moto G Play 2024, Satechi hub; direct C-to-C negotiation failed on this handset |
| DJI Osmo Pocket 4P Webcam mode | Owner-confirmed camera preview on Moto; end-to-end broadcast qualification pending |
| 720p30 H.264 / AAC hardware encoding | Two physical private Wi-Fi recordings, full decode passed |
| Kick RTMPS livestream | Real short owner-started stream; independent logged-out 1280×720 viewer playback |
| Local destination memory | Android Keystore AES-GCM, isolated by platform, no backup or cloud sync |
| TikTok LIVE external encoder | Experimental debug route; requires account eligibility and a secure official ingest; playback unverified |
| Kick metadata / account linking / rolling chat | Manual creator dashboard; optional read-only signed-out dock in engineering source, physical delivery pending |
| IRL cellular bonding, prolonged thermal endurance, automatic reconnect | Not validated; do not claim parity to a bonded backpack |

## Quick start (development build)

1. Set the A6700 to USB Streaming, 720p30, and USB Power Supply Off. Use the proven hub if the phone does not enumerate the camera directly.
2. Connect the phone to Wi-Fi; open the app and select Kick or another supported destination. Enter the official RTMPS server and separate stream key. Save if you want to retain the destination.
3. Choose a camera source and connect. Wait for actual advancing preview frames, not merely a connected cable.
4. Set the stream title and category in the official creator dashboard. Press Go Live only when ready for real streaming; confirm independently from another viewer.
5. Tap Stop to end, and check the provider's offline state. A saved key will not start a stream automatically.

See [automated private qualification](docs/AUTOMATED_QUALIFICATION.md), [verified field results](docs/FIELD_TEST.md), [Sony USB compatibility](docs/SONY_USB_COMPATIBILITY.md), and the [release gates](docs/RELEASE_GATES.md). Creator controls and the demo qualification checklist are documented separately.

## Frequently asked questions

**Do I need root?** No. The tested Moto happened to be rooted; normal Android USB host permission and standard Sony UVC were sufficient.

**Can I livestream in 4K?** Not on the validated USB 2.0 Moto/A6700 path. Sony caps its USB 2.0 streaming mode at 720p, and this build does not upscale.

**Is this a replacement for LiveU-style cellular bonding?** It is an alternative compact camera-to-phone encoder for the verified Wi-Fi path, not a certified multi-modem or bonded cellular system. Those links and sustained thermal behavior need independent testing.

**What happens if a camera disconnects?** Main stops the stream. The separate owner-debug recovery candidate keeps a compatible, explicitly armed encoder alive on a reconnect slate and can optionally use the phone camera. Replacement USB/phone-camera readiness and actual audio routing remain hardware-specific. Do not assume every camera or network outage is covered.

**Does PocketRoar require a subscription?** The intended initial Play model is a one-time paid app, not a subscription or cloud relay. No public price or purchase is verified. Test availability, final pricing and markets depend on the owner-reviewed Play release and regional rules.

**Does it work with TikTok LIVE?** Only eligible accounts can obtain official external encoder credentials; the debug target is not a certified TikTok integration. See the research spike and release gates.

## Build

JDK 17, Android SDK platform 36, configured SDK path, and the checked-in Gradle wrapper:

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Use a development Moto without unrelated active sessions for hardware tests. Review prompts and permissions on the handset. See [field testing](docs/FIELD_TEST.md), [architecture](docs/ARCHITECTURE.md), [release gates](docs/RELEASE_GATES.md), and [security](SECURITY.md).

The original application code is intended under MIT; upstream libraries keep their own terms. See [third-party notices](THIRD_PARTY_NOTICES.md). This does not grant permission or imply readiness to distribute a dependency-combined APK.

---

### Field notes for a lightweight IRL rig

- **USB host / hub:** The Moto G Play (2024) did not enumerate the A6700 over a direct USB-C-to-C cable, but worked through a Satechi USB-C hub. This is specific to our tested phone/cable combination, not a universal hub requirement. Other compatible Android phones may connect directly; check actual preview before buying an adapter.
- **Resolution:** Sony's A6700 USB 2.0 streaming mode is limited to 720p. USB 3.2 SuperSpeed (5 Gb/s) on both ends can enable higher native camera output, but Wired currently qualifies only 720p30. It will not upscale that input or claim 1080p/4K streaming support.
- **Power and sound:** Start with a charged camera battery and Sony USB Power Supply Off. A hub draws power, so check battery and temperature; powered hubs need separate testing. The opt-in engineering camera-recovery path requests a single USB audio input when the camera presents frames, falls back to the phone microphone during camera loss, and retries when USB audio enumerates after video. Android controls the actual route; this is not a physical USB audio or A/V-sync qualification. Test microphone placement and A/V sync before a long stream.
- **Uplink:** Wi-Fi-to-Kick playback is verified on this handset. Cellular service, network bonding, weak-signal recovery, long outdoor sessions and background operation are still separate qualification gates. Verify foreground-service/notification continuity and Stop on your own controlled receiver before relying on background behavior. Monitor dropped frames and thermal status before field use.

See Sony's [A6700 USB Streaming specifications](https://helpguide.sony.net/ilc/2320/v1/en/contents/211h_usb_streaming.html) and our [hardware compatibility notes](docs/SONY_USB_COMPATIBILITY.md).

### DJI Osmo Pocket 4P (experimental)

DJI documents landscape 1080p and 4K webcam output at 24/25/30 fps, plus portrait modes. Connect a single camera with a USB data cable, select Webcam mode, and start a preview. The experimental UVC path requests lower-bandwidth 720p30 MJPEG initially, then uses the exact camera’s advertised safe landscape modes and library mode readback. A camera advertising only 1080p30 MJPEG can still be opened at that mode while the encoder keeps its session dimensions. One alternate advertised mode may be tried before admission if no real frames arrive. The owner confirmed camera preview worked on the Moto. Independent transport, negotiated input format, framing, audio and long-run reliability remain unverified. A USB 3-capable phone/cable does not guarantee 4K platform output. See [DJI’s Pocket 4P FAQ](https://www.dji.com/uk/osmo-pocket-4p/faq?set_region=GB).

### TikTok LIVE eligibility

TikTok LIVE support is experimental and requires an official external encoder server URL and key from an eligible account. Normal LIVE access alone does not imply external encoder access. No TikTok playback has been verified. See the [research notes and related projects](docs/TIKTOK_LIVE_SPIKE.md).

### One-press private testing

Debug builds use the committed `wiredDebugMode=true` Gradle switch; set it
to false with `WIRED_DEBUG_MODE=false` or `-PwiredDebugMode=false` to hide all test-only controls. Release
variants always disable these controls and contain empty lab defaults. Debug
only: set `WIRED_LAB_SERVER` and `WIRED_LAB_KEY` locally before building
(or use `-PwiredLabServer=...` / `-PwiredLabKey=...`). The committed defaults
are a loopback URL and non-secret fixture key, never production credentials.

Choose **Private Wi-Fi lab** to prefill a valid private receiver. **Connect &
start private test** explicitly prepares the selected camera, waits for a real
frame, and starts only that private ingest. Synthetic test patterns are
permitted solely in this lab. Ordinary Connect source remains preview-only;
changing destinations, leaving the app, or Stop cancels pending quick-start.

A private-lab adaptive bitrate experiment is being evaluated against throttled Wi-Fi links. It treats the quality preset as a ceiling, preserves the audio and video session, and responds to send-queue congestion rather than simply treating low measured bitrate as a bad connection. See [field qualification](docs/FIELD_TEST.md#adaptive-bitrate-experiment). Ordinary video-only adaptation defaults off; explicit opt-in remains held pending physical qualification. Fixed bitrate is the conservative default.

### Portrait studio and read-only chat dock

The handset layout can keep chat large while the camera remains a small confidence monitor. Use **Show chat**, then **Channel** to enter a public Kick username (never the RTMP key); **Show setup** reopens settings while idle; setup locks during a connected session. Show/Hide chat changes only the reserved dock content while the camera SurfaceView remains attached and at the same dimensions. Kick documents this [signed-out browser dock](https://help.kick.com/en/articles/7978574-how-to-create-a-kick-chat-dock-in-obs); its messages are not part of the encoded stream. The view is deliberately noninteractive (no login, send, file access, mixed content, cookies, or external navigation); hide it to release web resources. Kick may display its own signed-out status or consent banner, and loading the page alone is not evidence that incoming chat messages work on a particular handset. If chat cannot load or the provider changes its dock, use Kick on another device; Do not assume background visibility or playback until the exact foreground session is qualified. Physical handset chat delivery and thermal/network overhead remain release qualification items.
