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

## Staged UVC candidate follow-up

The optional physical test uses the app's existing `UsbCameraSource` with a **new, attempt-specific decoder input SurfaceTexture**, not the RTMP encoder's texture. The amber slate continues during CameraHelper start. The RAW "ready" callback is ignored for cutover; a texture timestamp must advance, and the bridge must successfully swap that image into the same encoder-facing surface. A nine-second warmup deadline retires an empty candidate, and one second without a fresh frame on the active camera returns to the slate. Each new attempt owns its own generation token and GL texture/queue; retiring one does not change the output or restart the encoder or publish connection. This is still internal instrumentation, not the app's actual main/source chooser logic.

Run case-by-case, keeping the same loopback receiver setup (pass test method explicitly so receiver recordings remain distinct):

```sh
adb shell am instrument -w -e bridge_timeout_lab true \
  -e class 'com.pocketroar.wired.BridgeLabDeviceTest#emptyCandidateTimesOutWithoutInterruptingSlate' \
  com.pocketroar.wired.test/androidx.test.runner.AndroidJUnitRunner

adb shell am instrument -w -e bridge_uvc_lab true \
  -e class 'com.pocketroar.wired.BridgeLabDeviceTest#usbPrewarmAndExplicitSwapStayOnOnePrivatePublisher' \
  com.pocketroar.wired.test/androidx.test.runner.AndroidJUnitRunner
```

Pre-grant UVC permission using the local preview setup before the physical case. Connect the first camera by itself. When the first real feed is visible at the receiver, unplug it; wait for the slate to be visible and the USB port to be vacant before attaching the replacement camera. Test Sony→DJI and DJI→Sony independently. Deliberately try a camera in file-transfer rather than webcam mode as a separate failure case. Sender assertions are useful but verify the decoded receiver capture, timestamps, slate and audio boundaries as above. Confirm that same-device reattach works after asynchronous helper teardown; the helper API does not acknowledge removal completion. Benchmark the extra GLES stage against direct UVC before enabling for everyday streams.

### Audio and user slate release criteria

- Both fixture tests use `SilenceAudioSource`, regardless of the connected camera. No microphone audio is collected or sent. The existing PR #20 path defaults to muting during the slate and preserving the prior mute preference on return; this follow-up does not change it.
- For real use, keep the already-authorized AAC/phone-mic path alive across the camera changes. Offer a clearly labeled **Keep phone microphone on during camera loss** option, off by default. Do not silently enable a previously muted mic, or activate a different audio route on disconnect. An existing phone mic selection must be verified at runtime (check the routed input after USB attach/detach; a camera or hub may be a USB audio device). Test gate: receiver captures clearly agreed speech through both transitions with consent-on, and no speech with consent-off or previously muted. Log no audio. The production switch still needs a user-visible mute state and an immediate mute action.
- Load a user-selected slate graphic before the session can start, validate bounds, upload it once as a texture, and keep a built-in fallback if the configured graphic cannot render. Avoid capturing the last personal camera frame as an implicit default. A built-in amber marker is intentionally used only in this fixture; custom images and user audio settings have not been implemented.
- Stop, background exit, and the overall recovery deadline must end the original session and invalidate all queued candidates and retries. The fixture exercises bounded *candidate* timeout and cleanup in `finally`; it does not prove the real Activity Stop or its overall recovery deadline integration.

`RecoverySlatePolicy` is a tested, non-integrated contract for these future UI features: only a decoded nonanimated image within device texture limits and an 8 MiB RGBA budget is eligible; everything else falls back to a built-in slate. Audio instructions can only request mute or preserve the current state, never unmute a muted mic. Before loading any user file, its header bounds still need to be inspected to avoid unbounded decoding; this pure rule does not perform decoding, texture upload or route detection.

## Full-screen recovery image and microphone controls (private Activity candidate)

The private-lab Activity can choose a **full-screen recovery image** separately from the normal corner overlay. Both use the Android document picker, but the recovery import accepts only JPEG and static PNG, caps the actual bytes read at 6 MiB and pixel/side limits before decode, rejects animated PNG chunks, and atomically stores a normalized 1280×720 JPEG in app-private no-backup storage. No persisted URI grant, broad storage permission, provider file path, original metadata, or network permission is added. The renderer reuses one normalized bitmap without decoding or allocating each frame. “Use built-in recovery slate” removes the private copy. Corrupt/missing data uses the built-in slate. This is a flattened static composition; an existing stream-wide corner graphic can still render over it, and EXIF orientation and animation are not retained. Provider I/O is off the UI thread but the document provider controls responsiveness.

The option is available only for the debug private destination with no open publisher, and the image is injected only if the existing private-lab camera recovery gate is armed. The marker receiver tests still use synthetic images; the opted-in Activity passes this chosen graphic to its stable compositor. Verify the private Activity results and inspect the receiver capture before considering the whole experience ready.

Privacy default: in opted-in private camera sessions, the existing RootEncoder microphone starts muted. The operator explicitly selects “Resume microphone” after the first camera is live or after a restored camera is visible. New PCM is zeroed by a thread-safe pre-encoder gate before slate is drawn; a camera return does not reopen the gate. The button does not appear for synthetic lab input, during the slate, in public streams, after Stop, or in release. It opens the SDK’s active audio route, not a verified built-in phone mic. Already queued encoded audio is outside this PCM gate; receiver-side A/V and privacy evidence is required before claiming a quiet transition on a real device. Keeping the mic open under the slate is not enabled. The test-only owned recorder below is not used by the Activity.

## Owned phone audio route experiment (test APK only, not selectable)

The pinned [RootEncoder 2.8.2 MicrophoneSource](https://github.com/pedroSG94/RootEncoder/blob/2.8.2/encoder/src/main/java/com/pedro/encoder/input/sources/audio/MicrophoneSource.kt) exposes a preferred-device setter, not its actual AudioRecord route or recorder handle. A preferred device is only a hint. [Android's AudioRouting API](https://developer.android.com/reference/android/media/AudioRouting) only reports a recorder's route while actively recording; on API 36+ the experiment requires precisely one routed device, while older supported APIs expose one reported route.

The instrumentation-only adapter owns the recorder and can be supplied **once when constructing** the private-lab RootEncoder publisher. It owns no AAC encoder; the normal RootEncoder AudioSource PCM callback continues feeding the same encoder for verified audio and silence. It is not wired to any Activity, settings, USB fixture or instrumentation method that calls start. It only accepts the exact fixed loopback fixture endpoint, is absent from application APKs, and starts forwarding silence. Real PCM would additionally require an explicit user action, one verified built-in microphone route before/after the read on the actual recorder, and evidence that one input buffer's worth of frames has drained on the now-stable route. Unknown/external/ambiguous routes, any routing-change callback, manual mute or Stop latch silence; observing the prior device return never unmutes. Camera loss preserves authorization only if the separately requested mic-on-slate option is true and the current route still verifies. No source swap is involved when camera video changes.

This does not prove instantaneous downstream muting: Android delivers route notifications asynchronously, HAL buffers can straddle route changes, and previously handed-off PCM may still be in RootEncoder's encoder or sender queue. The adapter discards the current block when either observed guard fails, zeros following frames, requires a stable-buffer drain before any *new explicit* enable, and does not inspect or log audio content. Physical qualification must place distinguishable signals near the phone and USB/Bluetooth mic during a private capture, verify the phone-only signal and the size of the mute-to-receiver tail, check user mute/Stop and permission loss, and inspect AAC PTS/continuity over a long switch test. Also measure CPU and partial reads; the simple fixed 10 ms nonblocking reads intentionally substitute silence on short reads and are not a production-quality latency guarantee. If any external pulse reaches the fixture output or the route API is unreliable on a target phone, keep this feature disabled there. No microphone, device, receiver or relay was run for this implementation.
### Opt-in private Activity with one compositor

`StableCameraCompositor.privateLab(...)` is a debug/private-Wi-Fi-only RootEncoder
video source. It starts on an opaque, clocked slate (the selected image, if
provided). The publisher owns one video source for its entire lifetime.
`warmUsb` stages one caller-selected device identity on a separate fresh
SurfaceTexture/BufferQueue for 1–30 seconds. A RAW UVC callback does not cut
over: only a new positive texture timestamp, a successful external-texture
draw, and a successful output swap can signal camera-ready. Loss, stalled
frames, a failed candidate draw, or deadline expiry returns output to slate.
This source does not auto-select or retry another camera. A deliberate switch
uses `showSlate()` and a separate caller-approved candidate. Stop invalidates
the worker before it retires the candidate; stale worker/input callbacks
cannot activate a new source.

The existing opt-in receiver tests now use the same compositor with the
instrumentation marker inputs. A separate `bridge_static_lab` case uses an
explicit selected graphic through the real private factory and SilenceAudioSource
and checks that the same source continues publishing on the private receiver.
The markers and empty input modes are not available from the real factory.

To use this experimental Activity path, pick **Private Wi-Fi lab**, leave synthetic
video off, select **Overlay off** so the full-screen slate is not obscured, and
explicitly check **Keep stream open during camera loss or swap** before
**Connect source**. The opt-in defaults off; only this debug route uses the
compositor from its first preview frame. Changing provider while it owns the
preview is prohibited; press Stop to choose another destination. Start is
accepted only after a real rendered UVC frame. On loss the existing publisher
holds the selected graphic for the configured interval. Automatic recovery
accepts only the last camera model. A deliberate **Switch camera** requires
observing the old model absent, and accepts only one connected UVC camera.
The Activity does not restart the ingest, and Stop, preview surface destruction,
foreground exit, deadline, or terminal video/ingest failure invalidate the
session and prevent late callbacks from reopening it.

Actual handset/receiver validation must still cover Sony and DJI output
crops/colors, device detach and stalls, deliberate swaps in each direction,
selected slate pixels, continuous decoded output and timestamps, PCM/mute
ordering at the receiver, and no capture or publisher revival after Stop.
An in-flight EGL swap cannot be cancelled; an overdue swap never signals
ready, and the next submitted output is slate. An output EGL failure is
terminal, rather than silently rebuilding the active publisher. The public
and release routes keep their existing camera sources and stop on loss.
