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

On Dec 22 the real Kick test on Jon's own channel stayed in preview; the app displayed a generic server/key validation message and no provider playback was verified. Kick's [official troubleshooting guide](https://help.kick.com/en/articles/14994318-obs-or-streamlabs-not-connecting-to-kick) documents RTMPS ingest and the `:443/app` suffix. A dashboard server URL with no path previously failed locally. Normalize the documented Kick ingest hostname with optional port 443 and optional /app into the canonical secure endpoint, keep the stream key in a separate masked field, and report missing key, invalid host, protocol and path separately without echoing credentials. Do not accept a combined key pasted into the visible server input. Regression tests cover both documented forms, duplicate path/key, lookalike hosts and insecure transport. The actual buyer/creator's credential is never needed in development logs. Remote playback remains a separate live verification.
