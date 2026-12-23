# Automated private qualification ladder

Keep the test harness local, use disposable credentials and one explicit target device. Do not use a public platform to qualify a candidate. Tests are evidence for the specific build and source actually exercised.

## One-command hardware encoder transport

Build matching debug and instrumentation APKs with the **default** disposable loopback fixture, not a real platform endpoint. Install them only on an explicit lab handset, with app closed, and grant its normal test permissions. Run from the host with USB ADB and FFmpeg installed in the same host network namespace (do not mix a Windows ADB server with a separate WSL loopback receiver):

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb -s DEVICE install -r app/build/outputs/apk/debug/app-debug.apk
adb -s DEVICE install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
python3 tools/run_private_adb_lab.py --serial DEVICE --profile quick --output /tmp/wired-quick
python3 tools/run_private_adb_lab.py --serial DEVICE --profile adaptive-endurance --output /tmp/wired-adaptive-01
python3 tools/run_private_adb_lab.py --serial DEVICE --profile disconnect --output /tmp/wired-disconnect-01
```

Use a new directory on every run; retain privately. Append `--plan` to print commands without touching a device. The harness refuses an existing app process or ADB mapping, uses a single loopback reverse route and removes only that route. Instrumentation verifies the exact disposable endpoint before it opens the app, chooses the synthetic source and private destination, keeps audio muted, and starts a single session. Its structured status metrics avoid broad logcat collection. The resulting report requires both instrumentation success and predeclared receiver bounds; a completed test can still fail quality. Fixed-moving is the matched comparator for adaptive-moving. The endurance profile is 210 samples of changing backpressure and requires no encoded packet drops, bounded queue and recovery to 30 requested FPS; the fixed comparator is not assumed to pass. The deliberate receiver-disconnect test verifies stop, not recovery. No public network is used.

## What can actually run unattended

| Layer | Automated evidence | Does not prove |
|---|---|---|
| Host pure JVM | Existing CameraProfile, StreamPolicy, DeviceReadiness, adaptive bitrate/frame-pressure and session diagnostics tests | USB transport or hardware encoders |
| Host receiver | Python unit tests and FFmpeg actual full-decode/cadence gates | Camera input, mic acoustics, public playback |
| Physical Android with synthetic fixture over USB ADB reverse | Actual app instrumentation, real MediaCodec hardware encode, bounded RTMP relay, fixed/adaptive comparison, deliberate socket failure, sender and receiver timing | Wi-Fi/cellular RF, USB camera/real microphone |
| Physical Android with synthetic fixture via private LAN | Existing private RTMP and SRT instrumentation, deterministic moving scene and relay link ladder | Long-term thermal/battery or camera reconnect |
| UVC replay (next test layer) | Record consented sanitized standard descriptors and synthetic UVC payload sequences; generate deterministic MJPEG frames with FID/EOF, header sizes, short/zero-byte bulk transfers, failed PROBE/COMMIT, detach and generation boundaries; inject into the **same** native assembler in the SDK pinned source, compare complete output bytes and transition traces, fuzz bounded header lengths | Electrical role negotiation, camera firmware, actual timing |
| Physical Sony / DJI | Single active USB host, actual frame proof, private receiver, measured slate/reconnect and same-camera/replacement tests with repeatable target and timestamps; 20/90-minute soak | Other handset/hub/firmware combinations |

ADB cable topology is fundamental: the Moto's USB-C port is the peripheral when attached to a Mac/PC; to ingest Sony or DJI, the Moto must become the USB host and the camera the peripheral. Merely plugging both into the same Mac or its hub cannot make the Sony appear on the Moto. Switching USB roles/cameras is not simulated by reconnecting both devices to a computer. Use a known-good OTG host hub arrangement with camera connected to the phone and an already-authorized private Wi-Fi ADB session for remote instrumentation (no new wireless-debug exposure, no root or forced role changes). A physical USB disconnect/camera swap requires an actual controlled physical switch/fixture or human action; avoid presenting process kills or fake frames as electrical unplug tests. The previously verified Sony-to-Moto path used a Satechi hub and 720p30. Source replay and synthetic receiver tests can proceed without any camera attached.

Before claiming field-ready recovery, implement a source-generation lifecycle with explicit first-frame timeout, serialized close/open, stale callback rejection, bounded retry and slate substitution while preserving one authorized receiver session. Test stale callbacks and restart races with fake events; prove live physical hot swap, real phone-mic routing and timestamp continuity separately. No public streaming or forced reconnect is implied by these tests. Thermal overrides in an isolated emulator or explicitly enabled lab device may exercise state transitions; real hardware thermal and battery qualification uses passive monitoring and safe limits. Do not heat the device or alter USB kernel roles.

References: [Android USB host](https://developer.android.com/develop/connectivity/usb/host), [ADB](https://developer.android.com/tools/adb), [Sony A6700 USB Streaming](https://helpguide.sony.net/ilc/2320/v1/en/contents/211h_usb_streaming.html), [USB-IF UVC specification](https://www.usb.org/document-library/video-class-v15-document-set).

## Native Sony parser baseline (host C, actual pinned source)

```sh
git clone https://github.com/jongan69/expo-sony-camera.git /tmp/wired-sdk
python3 tools/replay_pinned_uvc.py --sdk-checkout /tmp/wired-sdk --characterize-pinned-baseline
# Strict qualification intentionally exits 2 until known native defects are addressed:
python3 tools/replay_pinned_uvc.py --sdk-checkout /tmp/wired-sdk
```

This compiles the exact `_uvc_process_payload`, `uvc_probe_stream_ctrl`,
`_uvc_stream_params_negotiated`, and `uvc_stream_ctrl` functions from the
SDK's pinned source commit and hash, uses a minimal fake stream structure
and observed publishing/control boundaries, and generates a real 720p MJPEG
image locally. It verifies the current shipping AAR SHA separately; it does
not rebuild that AAR or prove native binary-to-source equivalence on-device.
The sanitizer build passes exact full-frame bytes across 16 KiB transfers
and EOI split, premature UVC EOF, malformed short/zero payloads, reset and
PROBE/COMMIT control results. Four reproduced deficiencies remain (see
[manufacturer and UVC conformance](CAMERA_USB_CONFORMANCE.md)): a second UVC
payload header within one JPEG is included in the image bytes; reaching the
frame cap can publish a JPEG without EOI, splitting SOI between transfers
loses the frame, and failed PROBE SET/GET results can falsely return success
on unchanged control data. Baseline characterization only treats these exact
documented defects as expected; the normal release gate remains failed.
This is not actual USB/libusb scheduling, descriptor enumeration, production
callback synchronization or a certification of the camera.

## Portable synthetic encoder check

See [local managed emulators and optional cloud testing](CLOUD_AND_EMULATOR_TESTING.md) for the test-only device-local synthetic recording/decoder lane. It needs no camera, host ADB reverse, platform account, or Google Cloud billing, and does not replace native UVC or physical USB/streaming qualification.
