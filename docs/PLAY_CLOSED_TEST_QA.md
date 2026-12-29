# Closed-test QA: PocketRoar Wired

**Purpose:** gather useful, reproducible feedback on the actual Play-distributed Android build before production. Current evidence is an engineering alpha, not a promise of seamless hot swaps, background broadcasting, cellular failover or every USB camera. This guide is for consenting testers; no payment, rooting, account sharing, public broadcast or purchase of equipment is required.

## Before inviting testers

- Record the approved Play track, exact version code/name and Git revision. Use the Play opt-in/install links supplied privately by the organizer. Do not replace the Play build with a debug APK: debug and release intentionally expose different capabilities.
- For affected new personal developer accounts, [Google requires a closed test](https://support.google.com/googleplay/android-developer/answer/14151465) with at least 12 testers continuously opted in for 14 days before applying for production access. Check the actual Console eligibility counter; changing tracks or interrupting opt-in may affect it. This is not an automatic approval, and feedback/engagement matters.
- Invite people who will actually exercise the app. A useful mix is several Android models/OS versions and USB-host chipsets, with a camera-equipped subgroup and a no-equipment subgroup. Neither a bot install nor a synthetic emulator substitutes for a genuine Play tester.
- Check the advertised limitations, [camera conformance](CAMERA_USB_CONFORMANCE.md), [release gates](RELEASE_GATES.md), the exact candidate [automated qualification](RELEASE_TEST_GATES.md), and the privacy preflight below. Do not start the closed-track rollout before required Play submissions and signing verification.

## Tester quick start (5–10 minutes, no camera required)

1. Install/update through Play; keep the opt-in active throughout the test. Note version from app settings or Play and Android model/OS; don't share serial numbers.
2. Open the portrait studio; choose Landscape or Portrait stream output before connecting. Confirm controls are legible at default and larger system font size, including TalkBack where used; the studio should not jump or clip. Release should offer Kick and Custom RTMPS; **Private Wi-Fi lab, Synthetic video, adaptive bitrate and experimental TikTok are engineering-only**. Neither a Kick login nor a stream key is necessary to test idle UI.
3. With nothing attached, tap **Check USB connection** while idle. Tap **Connect source**, deny camera permission, then retry and deny microphone permission. Neither case should broadcast or crash. Grant permissions only for later deliberate camera tests. A user who chose “don't ask again” can change permission in Android Settings > Apps > PocketRoar Wired > Permissions; never bypass OS prompts.
4. With both permissions granted, no source should produce a clearly bounded failure (the current preview watchdog is approximately 20 seconds after preview starts). Go live must not become enabled without verified source frames. Stop when available. No silent fallback to phone camera, no surprise mic transmission.
5. Test **Save/Forget** without a real account: choose Custom RTMPS, enter a syntactically valid reserved `rtmps://fixture.invalid/live` and a disposable non-secret string; tap Save only. Switch to Kick: its fields must not inherit the other mode. Switch back, close and reopen, check the fixture returns without broadcasting, then use Forget and confirm. Repeat the independent destination test only with another disposable syntax-valid value. Never press Start broadcast with these fixtures, and don't overwrite an existing real saved destination. A bad/missing URL or missing key should be rejected without echoing values. Forget is local; it does not change a provider's key. An update with the same signed app identity should preserve saved destinations; clearing data or uninstall should not be needed.
6. Optional: draft a fictional Kick title/category/tags with **Draft Kick metadata**; verify the unsigned preview and local persistence, not a remote update. Open creator setup if desired; it launches the external official dashboard. Stay signed out if you do not have an account. No OAuth or account linking claim. On a clean test device, toggle Show chat with no channel and verify the unchanged preview, no network, and accessible Stop. A separately authorized read-only public channel check may verify the official signed-out dock; it is not authorization to post or broadcast.
7. Try **Graphics** with a small neutral test image: choose a file, cancel the picker, select Overlay off, then choose again. An unreadable/oversized image should produce an understandable error. A picked overlay can be visible in an outgoing stream.
8. Put the app in background and return, rotate the phone, lock/unlock. Confirm it remains stopped and doesn't silently start. In this release, leaving the foreground or losing the preview surface stops an active session; it is not an advertised background service.

## Camera-equipped subgroup (safe preview first)

Use a normal data-capable USB-C cable and Android USB-host/OTG support. Set Sony A6700 to USB Streaming (720p30 for USB2) or DJI Pocket 4P to Webcam. With current Moto G Play (2024) a hub was necessary in earlier tests; that does not establish a general requirement. Record exact camera model/firmware if known, direct cable vs hub, powered vs unpowered, and USB2/USB3 if known. Don't change firmware, disable security protections or attempt root to make a test pass.

| Check | Expected on this release | Record |
| --- | --- | --- |
| First Connect source | Permission for named USB device, visible moving preview, Go live enabled only after received frames | Prompt, elapsed seconds to first frame, visible lag |
| Deny USB permission | Clear failure; no transmission; clean retry after explicit allow | Device error text/count |
| Editing in preview | Server/key/destination remain editable; quality and graphics require Stop before change | UI behavior, no credential values |
| Disconnect during preview | Stops or gives bounded failure; reconnect and explicitly tap Connect source | Timeouts, stale image, error codes, attempts |
| Camera off/on, same camera; Sony↔DJI | Repeat preview after explicit Stop/new Connect; no auto-broadcast; seamless live swap not qualified | Tests separately, 3 cycles each if available |
| No frames after USB open | Wait for watchdog, Stop, disconnect/retry once; don't continuously cycle a stuck camera | Exact stage/error, whether fresh reconnect restores |
| Phone mic denied/revoked | No unexpected disclosure or broadcast; safe recover with Stop and permissions | Prompt/stop status; no audio recording needed |
| Overlay preview | Neutral graphic confined to intended corner, not stretched or obstructing subject | Visible issue, no screenshots of credentials |

Report a failure rather than endlessly retrying. No real USB board/descriptor access is required for baseline closed-test feedback. **Preview success is not proof of a working broadcast.**

## Optional private receiver qualification (engineer-assisted, no public channel)

Do not use a public Kick/TikTok/channel for this QA. Test only a user-owned, authorized, access-controlled receiver; use neutral moving patterns, consenting participants or a metronome/clap, no private background scenes or third-party media. Sender “Ingest ready” or “Sending” alone does not prove viewing or decoding.

- Play release supports **Custom RTMPS**, requires a secure endpoint, and rejects private IPv4/localhost. Only testers with an existing access-controlled RTMPS ingest, real trusted certificate/hostname, and disposable credential should use release Go live. Confirm the receiver is private before Start broadcast; cancel if privacy is uncertain. Don't expose a receiver to the internet, downgrade TLS, or use public platforms as a shortcut. Without suitable equipment skip actual broadcast and do preview testing.
- A separate engineer-built debug app can select **Private Wi-Fi lab**, using only trusted isolated LAN/loopback and a disposable test key. Debug-only synthetic source mutes microphone; real USB preview and streaming can require the phone mic. See [field test](FIELD_TEST.md), [automated lab](AUTOMATED_QUALIFICATION.md) and [cloud/emulator limits](CLOUD_AND_EMULATOR_TESTING.md). Debug ADB harness/local SRT is not a Play feature or permission to send public media.
- A first 2–5 minute steady run should confirm independent receiver decoding, actual 720p30 H.264/AAC profile, moving image, neutral test audio (if mic explicitly allowed), no initial corruption, no substantial A/V drift, Stop and no later reconnect. Try all three configured 2.5/3.5/4.5 Mb/s ceilings only if equipment supports them; report actual wire rate, not assumed quality.
- For real USB capture, test cable pull and power loss during a private stream separately; current release should stop, not continue with a slate or broadcast automatically on reattach. Reconnect only after reviewing Stop and selecting the private destination. For foreground/background or network loss, verify the receiver truly stops; controlled link interruption should fail safely, not switch destinations. Cellular tests optional on devices with existing service, no purchase or expensive data needed.
- Opt-in 20–30 and 90-minute endurance runs only while safe and supervised; record temperature status, battery start/end, power source, interruptions and A/V sync. Stop if unusually hot, unstable, low battery or repeated error. Device state warning is not a hardware certification.
- Engineer-only receiver gate: retain test media locally outside Git; `python3 tools/qualify_receiver.py /path/to/private-capture.flv --minimum-seconds 1800 --min-video-pps 29 --min-audio-pps 45` for the documented 30-min steady profile. See [field test](FIELD_TEST.md#receiver-qualification-local-files-only) for stress-specific limits. Choose thresholds before each run; a synthetic pass cannot certify USB transport, actual audio, battery/cellular behavior or physical hot swap.

## Meaningful two-week schedule

| Days | Activity | Evidence |
| --- | --- | --- |
| 1–2 | Real Play install, startup/accessibility, no-camera and denied permissions | Device/OS/version, one completed report |
| 3–5 | Save/Forget, local metadata/graphics; with equipment, real camera connection and preview | Actual pass/fail/blocked cases, steps |
| 6–8 | Camera subgroup reconnect/USB denial and independently confirmed private receiver if possible | Repeatable successes/failures, source and receiver evidence separately |
| 9–11 | Try a normal upgrade if provided; rerun broken cases and foreground/network safely | Version pair, before/after result |
| 12–14 | Realistic session/retest; verify open bugs and finish survey | Concrete usability changes, remaining issues, intent to continue use |

Testers should remain opted in continuously if they consent. No need to open the app every day solely to manufacture activity. If someone opts out, respect that choice and use the actual eligibility count. An engineer may release improved closed-test versions, but track version and re-test; do not treat a days counter as quality evidence.

### Copy-ready private feedback template

```text
Test day/date and app version:
Phone model and Android version (no serial/IMEI):
Camera model/firmware or none:
Cable/hub/direct/powered and USB speed if known:
Network type (Wi-Fi/cellular/none; no IP/SSID):
Cases attempted and real/synthetic/preview/receiver:
PASS / FAIL / NOT TESTED (reason) by case:
What I expected / what actually happened:
Steps to reproduce, repeat count (e.g. 2 of 3):
Time to first frame / failure stage / exact redacted message:
Private stream only: duration, receiver decode/profile, actual bitrate, A/V drift:
Optional local diagnostics: packets sent/dropped, peak queue, thermal and battery:
Was app easy to use? What confused me? What feature would I use next?
Can developer reproduce? Did the updated build fix it?
```

Use Play's private testing feedback or the organizer's verified support channel (not a public issue for private details). Do not submit login credentials, real server/key strings, tokens, account handles, IP/SSID, recordings of others, identity/OS identifiers, or full logcat. The app's **Session diagnostics** is process-local text (no developer upload or save); transcribe only non-sensitive counters and sanitized status messages. Screen capture is intentionally blocked by FLAG_SECURE; don't bypass it or photograph a credential field. Report suspected exposure privately; rotate a leaked key at its provider. See [security notes](../SECURITY.md).

## Organizer release-quality checklist

- [ ] Exact closed release version and continuous opt-in/engagement evidence; private feedback received from real users, not synthetic accounts; no fabricated statistics.
- [ ] Automated [release test gates](RELEASE_TEST_GATES.md) and package verification pass exact SHA; native replay and managed emulators are useful but not claims about physical camera support.
- [ ] Verify no-camera, permission denial, Save/Forget isolation, restart/update, UI accessibility, cancellation/no unexpected transmission; all severe security/privacy/crash/incorrect destination bugs resolved and retested.
- [ ] Actual camera first-frame/reconnect stability and receiver decoding verified for advertised models; record hardware variation, missing capabilities and supported mode limitations. No claim of seamless swap, background service, cellular stability, public TikTok, full 4K output, audio quality or long runs before measured proof.
- [ ] Track failure severity, reproduction, fix revision, re-test result, unresolved issue and public limitation. If an important feature cannot be validated, restrict or clearly disclose it rather than declare pass.
- [ ] Summarize actual tester engagement, coverage, concrete feedback, resulting changes and unresolved limitations for Play's production application. Keep opt-in active during the application where testers consent; only Play decides approval.

## Privacy and Play Data safety preflight (developer, not tester)

Code audit at baseline `b0b0220`: [manifest](../app/src/main/AndroidManifest.xml), [MainActivity](../app/src/main/java/com/pocketroar/wired/MainActivity.java), [DestinationVault](../app/src/main/java/com/pocketroar/wired/DestinationVault.java), [SessionDiagnostics](../app/src/main/java/com/pocketroar/wired/SessionDiagnostics.java), [StreamPolicy](../app/src/main/java/com/pocketroar/wired/StreamPolicy.java), [creator controls](CREATOR_CONTROL_PLANE.md) and [release dependency/build configuration](../app/build.gradle).

| Data/function | Observed source behavior / declaration checks |
| --- | --- |
| Camera image and microphone | Camera/record-audio permissions are requested on Connect; real camera media and microphone audio are encoded and sent to selected external ingest only on deliberate Start broadcast. Preview alone is not intended to send media. The live warning explicitly says channel may become public. Review video/audio types, purpose, optionality, collection and sharing according to actual recipient; neither local preview nor test mute proves live mic is silent. |
| Destination URL, key, platform | Save or deliberate Start stores URL and stream key encrypted per platform using Android Keystore AES-GCM; UI preference retains platform; backup disabled. The key is used to authenticate ingest, so it and network endpoint are not exclusively on-device. Review credentials as authentication information, third-party transfer and retention; do not claim end-to-end encryption across provider processing. |
| Kick draft / dashboard | Title, category ID and tags are stored locally as an unsigned draft; no account linking or metadata API call in current Wired source. Dashboard opens external browser only on request; its sign-in/cookies/data follow its own policy. |
| Optional Kick chat | The public handle/visibility preference are local; the signed-out official dock requests the public channel and normal web metadata. No stream key, login, posting, file access, cookies, or chat in the encoded output. Hide/Stop releases it. Independently capture release-variant network behavior for the authorized read-only test; do not infer the provider’s handling or tracking. |
| Graphics | Android document picker reads selected image into in-memory graphic; no broad storage permission; may be composited in streamed video. Do not say selected image cannot leave device when used in broadcast. |
| Diagnostics/network | App samples connectivity/validation, thermals, battery, power, counters; session summary held in process/UI memory, no app upload/save path found. Real ingest sees normal network connection metadata; SDK and actual packet/log audit still required. |
| Transport | Release RTMPS enforced and hostname verification enabled; private lab plaintext RTMP is separate debug-only. This is transport encryption, not a promise that media is unreadable to the receiving platform or cannot be recorded. |
| Retention and deletion | Forget removes local ciphertext/key for selected platform, not remote data; clear data/uninstall removes local app state. Provider/receiver may retain streamed content and metadata under its own policy. No automatic developer cloud sync or analytics integration found in app source; not a certification of all SDKs. |

Use [Google Data safety instructions](https://support.google.com/googleplay/android-developer/answer/10787469) and [User Data policy](https://support.google.com/googleplay/android-developer/answer/10144311). Evaluate user-initiated expected third-party transfer exception separately from collection; it is not a blanket exemption for all transfers. Ephemeral off-device processing may still require form responses. Do not infer a no-collection/no-sharing answer from an absence of a developer backend. Inspect actual resolved SDK/network/log behavior on the **release variant**, including RootEncoder, UVC AAR and runtime dependencies. Use only disposable data to test credentials/log redaction and unexpected network egress.

Existing privacy draft is in [Google Play release readiness](GOOGLE_PLAY_RELEASE.md#privacy-policy-draft--not-published-or-certified); this checklist is an audit aid, not a second published policy. Before submitting, confirm identity/contact, effective date, data types/purposes/recipients, retention/deletion, security, provider transfer, accessible public URL and in-app policy link. Verify the policy and every Data safety answer against exact shipped runtime. No privacy form was submitted or certified by preparing this guide.
