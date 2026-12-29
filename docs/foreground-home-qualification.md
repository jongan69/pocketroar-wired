# Home/background broadcast qualification (private synthetic test)
 
Status: **source-only regression harness**, not a claimed passing device run.
Use the matching integrated debug app and instrumentation APK pair and an explicitly
authorized idle test device only. Do not run this on an active stream, install
anything automatically, change permissions, or publish to a public ingest.

`ForegroundContinuityDeviceTest#homeAndActivityRecreationKeepOnePrivatePublisherUntilStop`
uses the app's normal private synthetic quick-start (loopback
`rtmp://127.0.0.1:19355/live`, disposable fixture key `wired-test`, no physical
camera, muted microphone). It observes the Android lifecycle callbacks and
actual tracked SurfaceView validity, presses Android Home, verifies the Activity
stops for at least 12 seconds, returns to it, recreates it, and uses the visible
Stop button. The receiver must continue to grow while the Activity is stopped
and following recreation before Stop. The single-connection host relay and
receiver provide evidence, not a UI status alone.

On the explicitly authorized idle device, after the owner installs
the matching debug and Android-test APKs with the ordinary permission flow
(camera, microphone, and Android 13+ notifications granted before the test),
run from repository root:

```sh
python3 tools/run_private_adb_lab.py --adb /path/to/adb \
  --serial '<explicit test device serial>' --profile home \
  --output /absolute/new/private/result/directory --plan
# Review the exact loopback-only commands, then remove --plan.
```

The host runner refuses an already running app or an existing reverse port,
owns only its temporary tunnel, and does not alter user credentials. It requires
the exact instrumentation lifecycle markers, at least 12 seconds of background,
observed receiver growth over at least 6 wall-clock seconds across at least three
intervals, and additional receiver growth after recreation before Stop.
The single capture must contain at least 20 seconds of decodable H.264/AAC
with no timestamp regression/corruption; video gap ≤0.5 s, audio gap ≤0.1 s,
video ≥18 packets/s and audio ≥45 packets/s. Receiver must end after Stop.
A skipped test, UI-only pass, stalled file, single delayed write, or partial
capture is not success. Retain the generated `report.json` and capture;
never include stream credentials in shared reports.

The separate opt-in
`ForegroundContinuityDeviceTest#unstartedPreviewDoesNotBecomeBackgroundBroadcast`
can be run on the same idle test build via instrumentation's
`-e foreground_home_lab true` flag, without a receiver. It verifies a
synthetic preview is canceled rather than silently starting any publication
when leaving the foreground.

A pass is synthetic private RTMP continuity evidence only. Real Action 6
over USB, source reconnection, native phone camera and microphone behavior,
notification Stop, device screen lock/power conditions and provider playback
require separate authorized device qualification.
