# Normal conservative video-only ABR: matched private receiver test

**Source-only harness; not a measured device pass.** The production normal
`PublicAdaptiveVideoBitrate` must be selected through the reviewed service launch
configuration even when the explicit debug private synthetic destination is
used. This is not the existing aggressive private lab ABR/frame-cadence
experiment. The test refuses a disabled normal control or missing normal
controller, and asserts the aggressive controller/frame regulator are absent.

Run only on an authorized idle device, with matching integrated debug/test
APKs and the normal Camera, Microphone, and Android 13+ notification permissions
already granted. The profile does not alter system network settings or public
destination credentials. The ordinary Settings UI selects the explicit
private LAN lab, the preset 3.5 Mb/s at 720p30, muted synthetic source, normal
adaptive enabled and experimental lab adaptation disabled, then returns Home
and uses visible Connect source. The test stages the moving fixture in
local preview, verifies at least 30 actual posted frames and only then
uses the visible Go live button. No real camera or audible microphone.

```sh
python3 tools/run_private_adb_lab.py --adb /path/to/adb \
  --serial '<explicit authorized idle test device>' --profile normal-adaptive \
  --output /absolute/new/private/results --plan
# Review the exact loopback-only commands then remove --plan.
```

The one-connection loopback relay forwards 18s at 8 Mb/s, 32s at 2.4 Mb/s,
then 75s at 8 Mb/s (no OS-wide network shaping). Actual transitions and
forwarded byte progression must appear in the relay log. The synthetic moving
scene fixture is installed and producing frames before opening the receiver
connection; the instrumentation then samples the actual mutable RootEncoder session, not an
injected fake telemetry stream, for 110 one-second intervals. It verifies
the same owner, normal controller, publisher, video source and audio encoder
throughout. Audio target 128 kb/s, sample rate 48 kHz, muted source and requested
30 fps remain invariant. The host requires actual fresh queue/throughput or
loss evidence, at least one exact bounded 25% downshift under the shaped
congestion and exact gradual recovery step after stabilization, 800 kb/s
floor, 3.5 Mb/s ceiling, no reset, no encoded packet drops, and continuous
audio/video sender counters. Sub-second jitter between sender samples and
relay is not interpreted as exact synchronization.

The independent local H.264/AAC receiver must contain ≥100s continuous decoded
audio and video, video packet gap ≤0.50s and audio ≤0.10s, ≥18 video packets/s
and ≥45 audio packets/s, no corruption/nonmonotonic timestamps and acceptable
A/V offsets. The single connection must finish after explicit Stop.
An idle low-throughput VBR scene with no proven recovery, skipped test, stale
sample, receiver gap/loss, or mock fixture is a failed qualification, not
evidence that adaptation works. Synthetic unit fixtures only validate the
offline parser; they do not satisfy hardware qualification.

The first actual run on the old fixture observed a 0.770 s video gap at
media PTS 1.275–2.045 s during the post-publish fixture transition; every
later gap was ≤0.089 s. Staging before publication removes that test-induced
transition without weakening any receiver threshold. This is a test-only
correction, not evidence of passing device qualification.
