# Conservative video-only adaptive bitrate (held qualification)

The source policy is independently testable and does not own the encoder,
transport, camera, audio, frame rate, or reconnect lifecycle. This is not public
receiver certification.

Use the pinned RootEncoder 2.8.2 per-second sender stats
([StreamingStatsReport](https://github.com/pedroSG94/RootEncoder/blob/2.8.2/common/src/main/java/com/pedro/common/StreamingStatsReport.kt)),
including actual queued bytes, combined wire bitrate and cumulative
video/audio-drop and sent-video counters. Timestamp each report at arrival
with elapsedRealtime, not after it reaches the UI/session thread. Reject stale,
repeated, out-of-order, negative and counter-reset samples. Sustained sender
pressure triggers a conservative video-only decrease; low motion alone does
not establish constrained capacity. Slow additive recovery requires a full 15-second continuously low-queue, progressing-video and loss-free window with time-weighted near-budget wire output (each sample capped at budget, so a short burst cannot disguise sustained low motion); the selected preset
is the ceiling and 800 kb/s is the existing minimum. A synchronous codec
failure disables further requests for that session without reconnecting.
The requested target remains a request: RootEncoder offers no hardware
acknowledgement of the actual output rate.

The existing private lab bitrate/cadence experiment is separate. Do not
activate both controllers simultaneously or race the public controller with
manual bitrate relief. This implementation makes no change to camera frames,
microphone, orientation, scheduled FPS, destination, public stream key,
reconnect policy, no-frame watchdog or actual platform playback status.

## Qualification before claiming production adaptive bitrate

1. Existing portable local H.264 decode during an in-place target change is
   relevant but is not a real transport qualification.
2. Compare fixed vs adaptive under matched authorized private receiver
   tests, no public broadcast or paid service. Capture ordinary physical
   camera motion, then vary actual link capacity below and above preset.
3. Verify queue samples, sent/dropped counts, proposed/requested video
   rate, actual receiver packet rate, verified decoded 720p30 continuity,
   audio continuity and no transport restart. Include stale metrics,
   counter resets, brief congestion, sustained pressure, recovery,
   minimum target, thermal/device behavior and an explicit Stop.
4. Repeat representative cameras, orientation and Wi-Fi/cellular changes.
   Never classify sensor telemetry alone as receiver success.

The combined owner engineering build wires the normal video-only controller from the persisted Adaptive video bitrate preference (experimental, default off for absent settings; explicit stored choices are retained). It can be exercised against an explicitly selected private lab endpoint with the aggressive private Lab Adaptive experiment off; the aggressive experiment takes precedence only when separately selected. Neither normal policy nor its disabled-after-error instance can race manual relief. Physical receiver qualification remains outstanding; no public provider traffic, phone mutation or release was performed in this source worktree.

### Actual private qualification failure and bounded follow-up

The prior 2026-12-28 local receiver run was not a pass: one 3.5 → 2.6 Mb/s request at 51.114 s, no observed recovery, full decode but one 770 ms startup video gap. Sender queue stayed low until late in the relay-spaced interval; the controller cannot infer hidden TCP/relay buffering from throughput alone. The actual queue drained at callback 52.412 s; fresh low queue and advancing/no-drop video then continued, but normal one-second VBR fluctuations repeatedly fell below instantaneous near-budget thresholds. The revised window uses time-weighted, capped actual wire rate across a complete 15 seconds, resets on queue pressure, loss, nonprogress or stale evidence, and preserves all previous downshift/step/cooldown/floor limits. Offline replay of the previous actual sender trace reproduced the downshift at 51.114 s and proposed an initial counterfactual recovery to 2.86 Mb/s at 68.407 s. This is not a real recovery result: the test must rerun with the new controller. Stop counterfactual replay at the first increase, because later samples were produced under the old rate. Actual receiver evidence still must meet the unchanged 0.5 s gap and recovery checks. The previous startup-only gap was caused by changing the synthetic source after publishing; the follow-up harness stages moving frames before Go Live and tests the same actual receiver.

Second local receiver run (2026-12-28): full 3,331-frame decode and max video gap 0.075 s/audio 0.074 s passed. It did not observe sender downshift or recovery; the requested rate stayed 3.5 Mb/s and encoded drops were zero. The configured host relay was not a sufficient demonstration of actionable sender pressure in that run. The normal adaptive option therefore remains explicitly experimental and defaults OFF where no saved preference exists. Prior explicit stored settings are preserved. The fixed preset remains the recommended normal mode until a genuine measured pressure-and-recovery receiver run passes unchanged gates.
