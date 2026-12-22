# PocketRoar Wired

<img src="assets/banner.svg" alt="PocketRoar Wired — camera on a cable, phone on the uplink" width="100%">

[![Android verification](https://github.com/jongan69/pocketroar-wired/actions/workflows/verify.yml/badge.svg)](https://github.com/jongan69/pocketroar-wired/actions)

**Physical proof:** Sony A6700 • Moto G Play (2024) • 720p30 • USB hub • Kick viewer playback.

A wired Android encoder for IRL video. **Camera on a cable. Phone on the uplink.**
Independent of PocketRoar's existing application; unofficial, not affiliated with Sony, Kick, or TikTok.

**Status: private engineering build.** Do not change GitHub visibility, distribute a release APK, or market this as Kick-compatible until the [release gates](docs/RELEASE_GATES.md) close. Physical Sony A6700 → Satechi USB-C hub → Moto G Play (2024) → private Wi-Fi receiver and independently viewed Kick 720p playback have been verified in short tests. Sustained quality, automatic account linking, chat and release qualification are not complete.

## What this build does

- Uses a stock Sony camera in USB Streaming mode, a USB data cable, and Android USB host permission. No root, nearby network camera, laptop encoder, or vendor cloud is needed in the intended capture path.
- Starts with H.264 1280×720, 30 fps, two-second keyframe target, three bitrate presets, and phone-mic AAC. The Moto has USB 2.0, so the A6700's native USB Streaming input is targeted at 720p. A short 30 fps physical test passed; sustained reliability and mobile uplink are still test gates.
- Uses an actual USB-frame gate before enabling broadcast; no silent phone-camera or dummy-frame fallback. Stops on cable loss, connection failure, extended packet stall, or leaving the foreground. No unattended restart.
- Has opt-in static watermark/custom graphic. Default is no overlay. No video-encoded chat, camera-side profile changes, screen capture, or analytics.
- Takes an RTMPS server and stream key from the selected platform's dashboard. **This is not platform login.** Official Kick account linking and a rolling in-app chat feed are not yet implemented. TikTok is a [documented research spike](docs/TIKTOK_LIVE_SPIKE.md) with an experimental private debug-only external-encoder target; account eligibility and actual playback remain unverified. See the [creator control plane](docs/CREATOR_CONTROL_PLANE.md) for the metadata and account-linking implementation gates.

## Build

JDK 17, Android SDK platform 36, configured SDK path, and the checked-in Gradle wrapper:

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Use a development Moto without unrelated active sessions for hardware tests. Review prompts and permissions on the handset. See [field testing](docs/FIELD_TEST.md), [architecture](docs/ARCHITECTURE.md), [release gates](docs/RELEASE_GATES.md), and [security](SECURITY.md).

The original application code is intended under MIT; upstream libraries keep their own terms. See [third-party notices](THIRD_PARTY_NOTICES.md). This does not grant permission or imply readiness to distribute a dependency-combined APK.
