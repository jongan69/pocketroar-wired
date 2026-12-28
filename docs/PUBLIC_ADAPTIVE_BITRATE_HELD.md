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
not establish constrained capacity. Slow additive recovery requires a fresh
clean queue, advancing video and near-budget wire output; the selected preset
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

The combined owner engineering build wires the normal video-only controller from the persisted Adaptive video bitrate preference (default on). It can be exercised against an explicitly selected private lab endpoint with the aggressive private Lab Adaptive experiment off; the aggressive experiment takes precedence only when separately selected. Neither normal policy nor its disabled-after-error instance can race manual relief. Physical receiver qualification remains outstanding; no public provider traffic, phone mutation or release was performed in this source worktree.
