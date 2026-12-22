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

## Recovery slate qualification plan

Run solely against the trusted private receiver with a neutral moving test image. Enable the private-lab opt-in before preparing the USB source, with the corner overlay disabled; record continuous output. Confirm initial silence, then explicitly press Resume microphone and confirm a controlled test signal. Unplug the cable, confirm full opaque slate and silent audio, then replug the same camera and confirm actual frame motion on the same receiver connection while audio stays muted. Only an explicit Resume microphone should bring audio back. Check timestamps, frame cadence, and absence of stale camera imagery while reconnecting. Test intentional Sony-to-DJI and DJI-to-Sony swaps as well, with no new ingest session. Repeat without replug for automatic stop at the configured timeout and with user Stop, permission denial and network loss. A synthetic pattern may verify preview flow but is explicitly not a substitute for physical camera recovery.

### Private synthetic device evidence (2026-12-22)

On Moto G Play 2024 over Wi-Fi, two instrumented tests with a synthetic source and private RTMP receiver passed: clocked opaque slate, restore, and explicit Stop on one stream; and shortened timeout without a restarted session. The receiver captured 172 and 184 H.264 frames at 1280×720 with AAC respectively; both files decoded cleanly, and maximum inter-frame PTS gaps were 55 ms and 45 ms. The synthetic microphone was already muted. Physical camera pull, real microphone restore, Sony/DJI handoff, and full-duration timeout/thermal qualification remain unverified. A camera may have a startup delay between USB enumeration and first real frame; the current replacement path still needs physical gap qualification.
