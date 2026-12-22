# Field test

## Existing evidence

Dec. 22, 2026: installed on a physical Moto G Play (2024), Android 14, without using root. A debug instrumentation test drove the actual screen through synthetic preview, start, private Wi-Fi RTMP publish to FFmpeg on a Mac, and Stop. The Mac recorded and fully decoded 270 H.264 frames at 1280×720/30 fps with muted test AAC (48 kHz stereo container). File duration 9.138 s. Hardware video encoder selected and CBR mode requested. Six policy unit tests passed at this checkpoint. This is not a latency, microphone, long-run, USB camera, public platform, or cellular claim. The short synthetic load is not representative of a crowded club scene.

## Physical A6700 check

1. Use a data cable from the Sony to the Moto. Sony: USB Streaming mode, 720p30. Moto: Wi-Fi, no cellular dependency. No root action or phone security change needed. Accept only the Android permission for the named camera.
2. Private Wi-Fi lab is a debug-only target; supply the IP/port and an ephemeral test key for a receiver on a trusted isolated network. Leave Synthetic video off. Open preview and wait for the app's verified-frame indicator. If the phone powers the camera, monitor drain separately before trying a powered adapter. The Sony exposes different controls in this mode; no Picture Profile controls in the app.
3. Use a neutral moving test pattern in view of the real camera and a clap to measure audio/video, with no unrelated people or private room visible. Send to the local receiver only. Save capture outside Git. Verify complete decode, codec, actual frame count, dimensions, sync, and a visible moving image. Repeat with a physical cable pull and a deliberate new preview.
4. Only after Sony Wi-Fi proof, compare against the same receiver (low motion / club-like motion), then run an owner-approved Kick session at 720p30. Verify the independently received playback and stop state separately.

## Latency and stability

For glass-to-glass latency, frame both the scene clock and a separate receiver display with a third camera; obtain median and p95 across multiple transitions, include receiver buffer settings. Track measured bitrate, dropped packets, reconnect behavior, thermal status and audio drift over 30/90 minutes. Compare against the phone's native camera at the same destination, frame rate and target bitrate. Do not infer end-to-end latency from an encoder counter or socket RTT.

## Kick dashboard input compatibility

On Dec 22 the real Kick test on Jon's own channel stayed in preview; the app displayed a generic server/key validation message and no provider playback was verified. Kick's [official troubleshooting guide](https://help.kick.com/en/articles/14994318-obs-or-streamlabs-not-connecting-to-kick) documents RTMPS ingest and the `:443/app` suffix. A dashboard server URL with no path previously failed locally. Normalize the documented Kick ingest hostname with optional port 443 and optional /app into the canonical secure endpoint, keep the stream key in a separate masked field, and report missing key, invalid host, protocol and path separately without echoing credentials. Do not accept a combined key pasted into the visible server input. Regression tests cover both documented forms, duplicate path/key, lookalike hosts and insecure transport. The actual buyer/creator's credential is never needed in development logs. Remote playback was subsequently confirmed as described below.

## Second LAN benchmark and Kick playback (December 22, 2026)

The corrected startup-keyframe build was installed on the same Moto. A 20.014 s private LAN capture contained 597 decoded 1280×720 H.264 video frames at 30.002 fps and 938 AAC frames, with no decode errors. Largest video interframe PTS gap was 40 ms; first video timestamp was 101 ms after audio versus 1,752 ms before the change. This is a 94% reduction in initial audio-first startup span, not a glass-to-glass latency or steady-state A/V sync result.

The Kick URL normalization build then passed its physical public-video test. The owner chose and manually started the short stream on their own channel. An independently opened logged-out Kick channel page showed LIVE, rendered the actual camera image, and reported videoWidth 1280, videoHeight 720, paused=false, readyState=4; player time advanced from 6.234 to 8.568 s. The public viewer path was verified, not merely ingest acknowledgement. The owner stopped the test; the channel returned offline and a replay was present. Remote audio, long-duration motion and thermal metrics, cellular uplink, account OAuth and rolling chat are not verified. No stream key, footage or public account details were recorded in the repo. The evidence qualifies a short video path, not sustained deployment.

## Saved destinations

The private app remembers an entered and validated URL/key for Kick, custom RTMPS and the experimental debug TikTok target independently. Use Save without broadcasting, or explicitly start a stream to save its current valid destination. Each platform has its own Android Keystore encryption key and authenticated ciphertext; a switch clears/reloads fields rather than copying a different platform's credentials. Forget operates locally on only the selected platform. No private-lab keys, plaintext preferences, sync, backup, logging or automatic broadcast. The device-only test uses disposable fixture credentials.

The Moto's device-only vault test passed: two distinct platform fixtures were saved and restored independently; neither plaintext fixture nor server appeared in the preference values; forgetting one preserved the other; lab saves were rejected. A separate disposable Kick fixture was seeded, the same signed APK was installed in place, and the encrypted fixture was recovered by a new instrumentation process and then removed. This is direct evidence of update persistence, not an assertion that an uninstall, a different signer, or a compromised rooted device retains or protects keys.

## Adaptive bitrate experiment

The private-lab-only adaptive bitrate checkbox uses RootEncoder 2.8.2's queue-aware controller, fed by the active session's wire statistics. The selected preset is the video ceiling, the floor is 800 kb/s and the 128 kb/s AAC allocation is subtracted before setting the live encoder's video target. Neither resolution, frame rate, GOP, nor ingest destination is changed. It is off by default. Fixed-rate public publishing remains unchanged.

Qualification: run a 720p30 private test with a repeatable high-motion source through a local rate-limited relay. Capture a stable link, brief and prolonged bandwidth drops, and recovery. Track video-target and actual wire bitrate, queue bytes, dropped video/audio packets, receiver frame cadence and monotonic timestamps; include a low-motion scene so naturally low VBR output is not mistaken for congestion. Compare fixed vs adaptive at the same settings and repeat with a real camera during a 20-minute thermal soak. No arbitrary encoded-frame deletion or automatic public reconnect. Do not promote the feature before the constrained receiver tests pass.

Technical references: [RootEncoder queue-aware controller](https://github.com/pedroSG94/RootEncoder/blob/2.8.2/library/src/main/java/com/pedro/library/util/QueueAwareBitrateAdapter.kt), [LifeStreamer RTMP saturation research](https://github.com/dimadesu/LifeStreamer/blob/main/app/src/main/java/com/dimadesu/lifestreamer/bitrate/RtmpSendDurationBitrateRegulator.kt), [KrinikCam RTMP session controls](https://github.com/MikalaiKryvusha/KrinikCam/blob/main/feature/streaming/src/main/kotlin/com/kriniks/kcam/feature/streaming/rtmp/RtmpStreamer.kt). No competitor source code was copied.

Initial evidence (2026-12-22): three local regression tests passed (low-motion with empty queue, bounded reduction, and paced recovery). A Moto G Play 2024 low-motion private Wi-Fi instrumented smoke test retained the 3.5 Mb/s ceiling and stopped cleanly; receiver captured 213 H.264 720p30 frames and 342 AAC frames, full decode clean. No constrained-link or physical high-motion result yet.

### Reproduce the constrained-link test

Build a debug APK with a disposable private endpoint (`WIRED_LAB_SERVER=rtmp://<private-receiver-address>:19360/live`, `WIRED_LAB_KEY=shapetest`); never embed a real platform key. Install the matching instrumentation APK. On the receiver computer, start FFmpeg bound only to loopback and the test relay bound only to a private interface:

```sh
ffmpeg -listen 1 -timeout 120 -i rtmp://127.0.0.1:19361/live/shapetest -map 0:v:0 -map 0:a:0 -c copy run.mkv
python3 tools/private_rtmp_shaper.py --bind <private-receiver-address>
```

Run the instrumentation test `com.pocketroar.wired.LabQuickstartDeviceTest#adaptiveConstrainedHighMotion`, then repeat with a fresh file and `#fixedConstrainedHighMotion`. The stress source is built only into the instrumentation APK, generates precomputed synthetic color-noise frames, and keeps microphone muted. The relay provides a stable 8 Mb/s uplink, 32 s at 1.3 Mb/s, then recovery; no public services or OS-level network settings are touched. The `LAB_ABR` log rows contain elapsed milliseconds, video target (bps), queue bytes, sent video packets, dropped video, dropped audio, requested raw-frame FPS cap. Record source/receiver timestamps and decode errors, not solely the sender's policy decision. The relay shapes TCP backpressure, not RF/network handover, and the synthetic stimulus deliberately exceeds typical real content complexity.

First high-entropy stress run (Moto, 2026-12-22): the bitrate-only controller requested the floor (800 kb/s) yet the sender accumulated >3 MiB of queued data and dropped 834 video and 1,373 audio packets, including drops before the throttled phase. Receiver had 862 decoded video frames and 1,534 audio frames. This is a **failed continuity/quality gate**, despite the instrumentation assertion confirming the target changed. The deliberately extreme source plus userspace relay scheduling do not represent a real camera; target values are requests, not hardware-enforced output. The next private-only experiment also reduces raw video frame admission before encoding under sustained queue/drop pressure and restores it gradually. Packet integrity, queue drain, received cadence and audio must be measured before promotion.

Second stress run (same 8/1.3/8 Mb/s nominal ladder, more efficient 8 KiB relay pacing, raw-frame pressure control enabled): 51 video and 244 audio packets dropped; peak queue 2,309,366 bytes, drained to zero after recovery; final requested video target 906,816 b/s and raw admission recovered from 10 to 20 fps. The first bitrate-only run used a smaller relay chunk, so its 834/1,373 drops are not a controlled A/B comparator. The Matroska receiver capture had header/duplicate-element warnings, even though first video packet PTS/DTS were strictly increasing; maximum PTS gap 1.437 s. No quality pass: this is evidence that raw admission helps drain pressure, not a production-qualified stream. Repeat fixed and adaptive with identical relay settings and a clean FLV receiver container; verify A/V continuity, no packet loss and actual cadence with realistic motion.

Matched relay control (8 KiB pacing; same nominal 8/1.3/8 Mb/s schedule and 66-second stress source): fixed 3.5 Mb/s mode dropped 737 video and 1,183 audio packets, ending with 3,004,886 queued bytes; adaptive bitrate + frame pressure dropped 51 video and 244 audio packets and ended with zero queued bytes. This is ~93.1% fewer sender video drops and ~79.4% fewer sender audio drops in one synthetic comparison, at the cost of reduced video cadence during congestion. The fixed FLV capture decoded 992 H.264 frames and 1,768 AAC frames; the adaptive MKV capture is not clean enough to compare receiver quality. These are not runtime speed gains or a production approval. Repeat both as FLV and with realistic motion; require no sustained audio drops and validate real cameras before broad activation.

For a clean FLV capture and its matching, single-session `LAB_ABR` log, run `python3 tools/summarize_private_bench.py log.txt run.flv` to report sender counters and receiver timestamp distributions. The script rejects probe errors and mixed session resets; its three standard-library unit tests run from `tools/` with `python3 -m unittest test_summarize_private_bench.py`. A separate full decode check is still required.

Emergency-cadence experiment, same nominal relay and stress stimulus, FLV receiver: 5 sender video drops vs 737 fixed (~147× fewer), 69 sender audio drops vs 1,183 fixed (~17× fewer), 0 bytes remaining queue vs 3,004,886, peak 2,439,344 vs 3,557,311 bytes. The video cap reached 5 fps temporarily and recovered to 10 by the test end, with a requested target of 881,293 b/s. 571 H.264 frames and 3,087 AAC frames decoded cleanly; no non-increasing video or audio PTS/DTS; max video gap 1.406 s and audio gap 0.555 s (fixed 1.42 and 1.344 s respectively). This is a quality/latency trade-off in an intentionally extreme one-run synthetic scene, not a 100× runtime speedup, and audio continuity still fails a zero-drop goal. More realistic repeatable scene motion, earlier reserved audio headroom, prolonged link recovery and physical cameras remain to qualify.

A second test-only fixture is `fixedConstrainedMovingScene` / `adaptiveConstrainedMovingScene`: a deterministic textured pan and two moving foreground objects, with spatial continuity rather than unrelated random frames. It is a controlled proxy for motion, not real-camera footage or a claim of equivalent image quality. Both use the same one-minute link ladder and FLV receiver. The next bitrate policy adds a fast safety cap only after consecutive queue-pressure samples, reserving AAC plus protocol margin using observed delivered rate; recovery remains paced and capped by the chosen preset and upstream controller. Low-motion low measured throughput with an empty queue does not trigger the cap.

Coherent moving-scene matched pair, 2026-12-22, same Moto and nominal 8/1.3/8 Mb/s relay, 66 one-second sender samples each (actual stable traffic 4.68 vs 4.64 MB, constrained traffic 4.56 vs 4.51 MB):

| Metric | Fixed 3.5 Mb/s | Adaptive + early audio reserve |
|---|---:|---:|
| Sender video packet drops | 459 | 0 |
| Sender audio packet drops | 730 | 0 |
| Peak queue bytes | 2,413,482 | 567,360 |
| Final queue bytes | 0 | 7,600 |
| Receiver video packets | 1,466 | 919 |
| Receiver AAC packets (muted fixture) | 2,420 | 3,154 |
| Maximum video PTS gap | 1.375 s | 0.780 s |
| Maximum audio PTS gap | 1.344 s | 0.024 s |
| Non-increasing video/audio PTS or DTS | 0 | 0 |
| Requested frame cap at end | 30 fps | 20 fps |

Both FLV recordings decoded cleanly. Adaptive temporarily requested 5 fps and 800 kb/s; reduced video packet count reflects intentional pre-encode cadence reduction, not an improvement in total runtime or full-quality delivery. Peak queue fell ~76.5%, and no sender packets dropped in this single matched synthetic pair. The muted AAC fixture validates packet continuity, not real microphone acoustic quality. The 0.78 s video gap and incomplete frame-rate recovery remain improvement targets; repeat with real cameras/thermal/cellular conditions and meaningful motion before considering public activation. The stricter all-66-samples/same-publisher test guard was compiled after these runs; both runs actually recorded all 66 samples. Restored the existing combined recovery/quickstart/device-status debug APK after the temporary test.

Faster recovery candidate, 2026-12-22, exact same coherent fixture and nominal 8/1.3/8 Mb/s relay. Four clean samples for raw-cadence probing rather than eight, 15-second upstream ceiling probe rather than 300, and capped 20%/200 kb/s video-budget recovery. Congestion attack, audio reserve, floor and preset ceiling unchanged. All 66 samples asserted the same active publisher and muted mic.

| Metric | Prior adaptive | Faster recovery |
|---|---:|---:|
| Sender video / audio packet drops | 0 / 0 | 0 / 0 |
| Peak queue bytes | 567,360 | 315,504 |
| Final queue bytes | 7,600 | 0 |
| Lowest / final requested FPS | 5 / 20 | 10 / 30 |
| Final requested video bitrate | 866,168 b/s | 2,103,860 b/s |
| Receiver video packets | 919 | 1,547 |
| Receiver AAC packets | 3,154 | 3,152 |
| Maximum video / AAC PTS gap | 0.780 s / 0.024 s | 0.753 s / 0.027 s |
| Non-increasing PTS or DTS | 0 | 0 |

The faster candidate returned to a 30 fps cap by the 47.1-second sender sample and maintained it to the end (relay recovery began at ~44 seconds after TCP acceptance; clocks are independently elapsed, not synchronized). Both FLV decodes clean; a separate real Moto low-motion private test kept its configured 3.5 Mb/s preset as expected. Stable/limited forwarded bytes were similar across runs. One matched synthetic repeat is not production evidence; raw frame gaps and actual encoder bitrate/receiver quality remain to verify with real cameras, longer varied networks, and real audio. No public stream was opened; prior combined development APK restored.

## Native studio workspace visual check

Launch the debug build without starting any source. Confirm that the standby
badge, 16:9 monitor, and Connect source / Go live / Stop actions are visible;
only Connect source is enabled. Compare a cutout landscape handset, a compact
handset with larger system text, and a tablet or letterboxed window. Check
both gesture and three-button navigation insets, the keyboard on the two
credential fields, and TalkBack focus order. Confirm that Go live/Stop and the
settings dropdowns have at least 48dp touch targets and remain distinguishable
in dim light. Credentials must stay masked/excluded from screen captures.

On the existing private synthetic test only, confirm the monitor size/position
does not jump when status messages or packet metrics change. Confirm Preview,
Connecting, Ingest ready, Lab feed, and Stopped are not conflated. Tap the
status area to read the full message and telemetry, including adaptive
target/queue/FPS; check standard and large font sizes. Capture the receiver
and verify no preview UI, letterbox matte, or status badge is encoded into
the outgoing 720p video. Repeat on release without enabling a camera or
broadcast; debug-only controls must not be visible.

## Private synthetic uplink reconnect (experimental)

Only the debug **Private Wi-Fi lab** with **Synthetic video** and an explicit
**Reconnect after uplink loss** opt-in can retry. It also requires a plain
RTMP private receiver and the app's original muted pattern/microphone pair.
The option is off by default. Normal real-camera, RTMPS, public, and release
flows keep the existing stop-on-failure behavior. Changing a selected
destination is disabled while reconnecting, and the transport retries only
the exact endpoint that was validated and explicitly started.

The app requires the initial connection to have sent video, waits 1, 2, then
4 seconds at most before transport retries, and allows at most three attempts
over the entire explicitly started session. An outage expires after 15
seconds even if a retry receives ingest acceptance but no new video. The
app owns the backoff so Stop, unchecking the option, loss of foreground,
permission loss, or surface destruction can fence pending work. The SDK
still owns an already-running socket operation: Stop invokes normal SDK
disconnect/cancellation, rather than restarting the engine. The status does
not return to sending until fresh video packets are counted. This is a new
RTMP publisher connection on the receiver, not an uninterrupted receiver
session and not a buffer that replays lost content.

Pinned RootEncoder 2.8.2's `RtmpStreamClient.reTry(0, reason, endpoint)`
requests a keyframe and disconnects/reconnects only its transport; the
local source and codecs stay allocated. The SDK's own discriminator mostly
excludes malformed endpoints. The app allows only narrow, known socket I/O
failure text from that version, and an unclassified failure, publish rejection,
auth failure, or handshake/TLS error ends the stream. The exact failure strings
and receiver continuity still require Android qualification.

For physical qualification use a disposable trusted private RTMP receiver that
accepts a second publish on the same path, preferably recording each
connection separately. Grant the existing synthetic test permissions and run
`LabReconnectDeviceTest` with instrumentation args `reconnect_lab=true`,
`reconnect_receiver=rtmp://<private-receiver>:<port>/live`,
`reconnect_key=<throwaway>`. The test terminates only its own loopback
relay's connection, then checks new video counters on a second socket with the
same app publisher/source, or zero additional sockets after Stop/revocation.
Capture both receiver sessions and check decodable H.264 keyframes,
silent AAC, monotonic timestamps within each session, and the actual gap.
Also test repeated flapping, expiry, auth rejection, wrong destination,
and pressing Home during backoff. Do not test on a public channel.

At reconnect-only commit `614c5ed`, the Moto passed the short-outage,
Stop, and opt-in revocation instrumentation cases. The two captured video
connections each decoded 30 H.264 video frames and 48 AAC frames; both
started with a video keyframe and had monotonic timestamps within the
individual capture. This confirms recovery onto a new receiver connection,
not seamless playback over the gap. After combining with studio diagnostics,
repeat the same smoke and confirm one on-device attempt summary retains the
previous publisher's sampled counts and adds the resumed publisher's counts.
The sender counters shown in the compact stream monitor are for the current
transport; the detailed summary spans the explicitly authorized lab attempt.
