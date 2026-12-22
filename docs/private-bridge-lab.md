# Private compositor bridge proof (instrumentation only)

`BridgeLabSource` is a RootEncoder `VideoSource` in the **test APK only**. The same GL worker and EGL output window send a green original, an amber slate for nine seconds, then a blue synthetic replacement. The replacement goes through a real, separate producer Surface → BufferQueue → external-OES SurfaceTexture → shader draw; the bridge only cuts after a fresh timestamp has been latched. Each phase has a moving white bar. The test supplies generated silence, not the microphone. No Canvas, per-frame bitmap, CPU readback, credentials, or real camera. Nothing changes in the main application.

## Explicit private test

Use an isolated local RTMP listener/recorder on the Mac, bound to loopback port 19355, with a wired ADB device. Do not reuse a provider URL or forward to public ingest.

```sh
adb reverse tcp:19355 tcp:19355
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e bridge_lab true \
  -e class com.pocketroar.wired.BridgeLabDeviceTest \
  com.pocketroar.wired.test/androidx.test.runner.AndroidJUnitRunner
adb reverse --remove tcp:19355
```

The test endpoint is fixed at `rtmp://127.0.0.1:19355/live/wired-bridge-test`, not configurable. Ordinary instrumentation skips this test without the explicit flag. Run using a debug APK with the lab enabled. Start recording before the test. After, inspect the full recorded capture for:

- Exactly one publish connection and video decode without errors.
- Green → amber (about nine seconds) → blue, with a moving bar in all three; no stale/black interval. This visual inspection proves that the blue packet data came from the second texture rather than stale output.
- Video packet/frame intervals around both changes, monotonic time, continued AAC with generated silence, and a replacement IDR after cutover.
- No worker/encoder leak during Stop/relaunch, and no receiving session left after test exits.

The instrumentation asserts local swaps, phase ordering, continued sender packet counts past seven seconds, one connection, one cutover, and the same RootEncoder source. It cannot identify encoded frame colors remotely or prove downstream A/V timing. The fake source shares a GL thread intentionally to keep the proof small; a physical UVC producer would run through CameraHelper on its own thread and can negotiate or fail asynchronously. This test does not exercise CameraHelper, real USB hardware, recovery timeout wiring, microphone permissions, detach races, network transitions, or public platforms. Initial implementation passed app/test APK compilation, JVM tests and lint. An opt-in private Moto loopback test subsequently verified the receiver below.

## Moto receiver evidence (2026-12-22)

The first run sent amber and blue, but the initial green marker was not independently decodable by the receiver before slate. The test now requests an initial keyframe and waits for a sustained original marker before handoff. The second run passed instrumentation and one private receiver connection: 358 decoded H.264 720p frames (65 green, 271 amber, 22 blue), 495 AAC packets of generated silence. Full decode clean; all captured video/audio PTS/DTS monotonically increasing; maximum video packet PTS gap 58 ms, audio 35 ms. 342 unique scaled frame hashes across 358 frames (moving marker; 10 adjacent repeat hashes). The amber period continued beyond the former 7-second watchdog gap; elapsed spans measured from receiver timestamps. This is test-only synthetic EGL/BufferQueue proof, not physical UVC handoff, thermal, real-mic, or public approval. ADB reverse mapping was removed and the existing combined development APK restored afterward.
