# Release gates — do not publish yet

| Gate | Evidence required | Status |
| --- | --- | --- |
| Build | Debug build, unit tests, lint, reproducible wrapper, private CI | Passed for the tested build |
| Physical phone → Wi-Fi receiver | Moto G Play (2024), actual H.264/AAC, full decode, clean start/stop with test content | Passed one short run; see field test |
| A6700 → Moto → Wi-Fi receiver | Negotiated 720p30, actual Sony frames, useful mic audio, no upscaling, full decode | Passed two short Satechi hub runs; see Sony USB compatibility notes |
| A6700 → Moto → Kick | Named owner-authorized exact channel; external playback and stop; no screen/key leakage | Independent public 1280×720 video playback passed; stop and remote audio readback pending |
| DJI Pocket 4P → Android | Webcam negotiation, real frames, clean end-to-end 720p30 downscaled output, correct aspect ratio and A/V sync | Experimental; physical testing pending |
| Robustness | Cable pull, denied USB, reconnect, permission detach, lost uplink, 30/90 min thermals and A/V sync | Not yet verified |
| Creator controls | Preset truth, static overlay bounds, one deliberate go-live, packet warnings; OAuth and rolling chat separate | Partial |
| Supply chain | Pin actions and dependency hashes; verify all native dependencies and their notices/source obligations, secret scan; no environment data/signing secrets | In progress |
| Publication | Review clean history, no secret/capture assets, owner approves the exact public release after functional Kick | Explicit hold |

Never remove the visibility hold merely because a local synthetic benchmark or an ingest acknowledgement passed. Do not claim Moto cellular verification: this handset has no service.
