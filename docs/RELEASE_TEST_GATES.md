# GitHub Actions release test gates

The no-secret reusable workflow is
`.github/workflows/release-test-gates.yml`. A release candidate pipeline calls
it once against the exact immutable source revision, in parallel with its
separate unsigned Play package verification. It does not sign, upload,
publish, or access any Google account. A later owner-approved draft or
promotion can rely on the successful qualification of the same exact
candidate, not rerun expensive emulators for a byte-identical bundle.

| Trigger | Required evidence |
| --- | --- |
| Ordinary PR/main | Verify Android debug tests/lint/APK/test APK, normally unsigned release APK, Python tools, actual loopback synthetic RTMP sender/relay/receiver at 720p30 H.264/AAC, pinned native replay/control wire tests, secret scan; existing separate unsigned Play package workflow |
| Release candidate | Same fast checks (omit duplicate release APK because mandatory package job validates release unit/lint/AAB/APK), plus API 34 and API 36 local managed emulators. Both must execute and pass all three portable cases exactly once. |
| Native dependency candidate | Separate path-triggered / manually dispatched pinned NDK qualification; native ABI identity and actual replay. Routine PR/main/release tests characterize the actual currently shipping native source; a candidate AAR is not silently substituted. |
| Later sign/draft/promote | Separate protected owner-controlled workflow verifies exact candidate qualification and package requirements. No automatic secrets or Google API calls from these tests. |

Example caller job (no secrets inheritance):

```yaml
jobs:
  qualification:
    uses: ./.github/workflows/release-test-gates.yml
```

The release candidate workflow uses normal GitHub-hosted Linux runners and
the existing two AGP local managed devices, with bounded jobs and no paid
device farm. Ordinary PRs do not run emulators unless explicitly labeled
`portable-media-emulator`; manual lab dispatch still selects one API.
Changes to the reusable gate itself exercise the full caller graph in a PR.
An actual host-only synthetic RTMP sender sends 3 s of deterministic generated
video and silence to the local relay/receiver; the gate requires complete
H.264/AAC decode, ≥2.5 s per-track span, ≥29 video and ≥45 audio packets/s,
monotonic timestamps, max video/audio gap ≤250/100 ms, and timestamp offsets
≤250 ms. This is not actual Android networking or hardware input. Each
managed emulator XML must prove precisely the accessibility launch and
both landscape and portrait synthetic H.264 recording, decode and motion checks, with no misses,
duplicates, skips, failures, or unexpected tests. Gradle returning zero
alone is not enough.

The private native replay lane deliberately distinguishes baseline
characterization (including four documented shipping-source deficiencies)
from strict candidate qualification. A green baseline report means the
pinned artifact/known failures have not silently changed, **not** that USB
camera reliability or release gate has passed. The native draft, current
physical-release gate file, and owner review remain independent safeguards.

## Optional physical Android cloud path, not part of automatic release

Google's [Developer Device Platform catalog](https://docs.cloud.google.com/developer-device-platform/device-run/device-catalog)
was checked 2026-12-23: `fogona-34` is the Motorola moto g play 2024,
physical Android API 34, with Automation and Streaming. That catalog entry
does not establish a device is available for reservation, free capacity,
the correct installed ABI, or attached camera/USB hub. If a project and
budget are explicitly approved, use the read-only device-list/describe
commands from [Google's instrumentation run guide](https://docs.cloud.google.com/developer-device-platform/device-run/android-instrument)
to check availability and ABI, then run only the portable annotation on
one device with a bounded timeout. See [cloud/emulator limits](CLOUD_AND_EMULATOR_TESTING.md).
No project, paid service, quota reservation, remote ADB or cloud session
is needed by this workflow; no Google Cloud billing is enabled.

A hosted Moto can verify its OS/codec/UI on synthetic source. A hosted
emulator can verify app lifecycle and codec behavior; neither provides
the owner's actual Sony/DJI camera, hub, physical attach/detach, USB role
negotiation, real microphone or cellular uplink. Those field tests remain
separate explicit gates, and no workflow result should assert them.
