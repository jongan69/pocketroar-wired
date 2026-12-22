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
