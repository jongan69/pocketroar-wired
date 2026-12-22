# Release gates — early engineering alpha

| Gate | Evidence required | Status |
| --- | --- | --- |
| Build | Debug build, unit tests, lint, reproducible wrapper, private CI | Passed for the tested build |
| Physical phone → Wi-Fi receiver | Moto G Play (2024), actual H.264/AAC, full decode, clean start/stop with test content | Passed one short run; see field test |
| A6700 → Moto → Wi-Fi receiver | Negotiated 720p30, actual Sony frames, useful mic audio, no upscaling, full decode | Passed two short Satechi hub runs; see Sony USB compatibility notes |
| A6700 → Moto → Kick | Named owner-authorized exact channel; external playback and stop; no screen/key leakage | Independent public 1280×720 video playback passed; stop verified; remote audio pending |
| DJI Pocket 4P → Android | Webcam negotiation, real frames, clean end-to-end 720p30 downscaled output, correct aspect ratio and A/V sync | Owner-confirmed preview; measured broadcast qualification pending |
| Reconnect slate | Existing authorized session only; opaque slate and muted audio; replug/swap with explicit frame gate; configurable timeout and stop; no new ingest | Private-lab-only opt-in; two private synthetic Moto receiver tests passed (slate/restore/Stop and shortened timeout); physical cable pull, camera swap and real microphone restore pending |
| Robustness | Cable pull, denied USB, reconnect, permission detach, lost uplink, 30/90 min thermals and A/V sync | Not yet verified |
| Creator controls | Preset truth, static overlay bounds, one deliberate go-live, packet warnings; OAuth and rolling chat separate | Partial |
| Supply chain | Pin actions and dependency hashes; review all native dependencies and their notices/source obligations, secret scan; no environment data/signing secrets | Native license texts and corresponding source documented; binary-release audit pending |
| Publication | Review clean history, no secret/capture assets, owner approves the exact public release after functional Kick | Owner approved existing history; anonymous public source access verified |

Source availability is not a production release or a qualified public APK. Do not ship a release binary until the remaining verification and license gates close. Do not claim Moto cellular verification: this handset has no service.
