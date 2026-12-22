# Field reliability qualification

This is a test matrix, not a compatibility promise. Device status reads Android's active default network, system thermal severity (Android 10+), battery percentage, external power and Battery Saver every five seconds while foregrounded. It takes no speed tests, requests no new permissions, never changes or restarts a broadcast, and logs no stream data or device state. A validated network is not proof that ingest is reachable; an unvalidated link can still reach a local receiver. External power means Android reports a power source, not that a USB hub supplies enough current to increase charge. The phone's heat status says nothing about camera overheating. When a value is unavailable, the UI does not guess.

## First run: private receiver, no public broadcast

Use the debug lab with a private Wi-Fi receiver or adb reverse. Start at the same 720p30 profile for baseline and candidate, using the same devices, hub, cable, power, battery range and repeatable scene. Use motion plus visible flashes and audible claps for sync probes; a synthetic source is sufficient for transport and lifecycle but not UVC, camera audio or thermals. Record versions, negotiated UVC mode, configured and measured video bitrate, p95 capture-to-encode time where instrumented, encoder drops, receiver continuity/decode errors, first-video and recovery times, A/V drift and battery delta. Keep endpoint/keys and user content out of logs.

| Priority | Induced condition | Pass criteria / expected fallback |
| --- | --- | --- |
| P0 | Clean 20-minute Sony → hub → Moto → private ingest | Single ingest connection, decodable video/audio, no out-of-order video/audio timestamps; review motion, dropped frames and A/V drift at start/middle/end. Run the DJI path separately. |
| P0 | Turn Wi-Fi off and on; public-mode status only, no publish | Android network status settles within one 5-second sampling interval after the OS reports the new state. No attempt to start or alter a stream. Wired/loopback lab remains usable when Android reports no default link. |
| P0 | Connect to captive portal, VPN, Wi-Fi without WAN | Report transport and unverified Internet where applicable. Network state must not be interpreted as ingest success. Test router Wi-Fi local streaming separately. |
| P0 | Reject capture permission / USB attached but no frames | Clear existing error, nothing published. USB mass-storage recognition alone doesn't prove camera or host compatibility. |
| P0 | Revoked key, wrong server, DNS failure, TLS rejection | No retries for bad credentials or TLS failure, no secrets in logs, explicit Stop always works. Private receiver can simulate rejection; do not use a live provider to simulate bad auth. |
| P0 | Home button, USB permission dialog, rotation, app kill, preview surface recreation | Confirm existing foreground-only behavior: no broadcasting after Stop or app exit; no automatic restart on reopen. A status update must not resize the preview surface. |
| P1 | Power removed / reattached through powered hub; Battery Saver toggled | Battery/external-power state updates within one polling interval after OS recognition. Status changes cause no stream control changes. |
| P1 | Warm → severe/critical thermal state | Warning matches Android state; prefer controlled emulator/device overrides, not physically overheating the phone. Compare endurance with/without preview or overlay separately. Never equate the handset's readings to camera temperature. |
| P1 | Bandwidth staircase, burst loss, long socket stall, Wi-Fi to mobile | For a candidate adaptive build, validate bounded sender backlog, measured recovery, audio continuity and no oscillations on low-motion footage; inspect receiver frames. Main is not expected to adapt or auto-reconnect. |
| P1 | Battery dies in camera, USB unplug, same camera returns; Sony↔DJI | Current behavior and recovery candidate are separate. For candidate, verify one publish session, progressing slate and AAC, no PTS regression, bounded first-frame/keyframe recovery, then successful explicit Stop. |
| P2 | Call, Bluetooth routing, microphone conflict, sudden gain change | Confirm intentional audio source behavior or visible warning; do not infer audio continuity from a video preview. |
| P2 | Direct cable/hub combinations, near-empty battery, multiple cameras/capture cards | Record what really enumerates and sustains capture; treat USB link, camera battery, driver quirks and input resolution as separate constraints. No destructive experiments. |

Bench evidence should name the exact build/conditions. A faster isolated operation cannot establish an end-to-end speedup; compare visually equivalent received video and identical capture/bitrate conditions.
