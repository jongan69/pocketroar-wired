# Held dual-source release qualification

This engineering successor to the owner-debug source is **not** signed, uploaded, installed or approved for public distribution. The prior owner-debug build remains the handset version. The committed store-ready gate stays false. The current release variant still selects the previous pinned four-ABI UVC library, not the owner's ARM-only experimental library or the all-ABI successor. A genuine approved future Play version must use a previously unused versionCode and the reviewed non-lab version identity.

## Changes and checks

- Exact package verifier now recognizes the designed dual-source input: named USB host, camera.any, camera and camera.autofocus install features are optional (hardware validation is runtime), OpenGL ES 2 remains required, exact known permissions only, signature-scoped receiver permission, and a single private `StreamForegroundService` with no intent filter, task-stop semantics and exactly connected-device/camera/microphone types. No native ABI, 16 KB, notice, package identity, version/signing or store-approved evidence check was removed.
- New API 26–36 settings Back behavior uses AndroidX's lifecycle-bound dispatcher. The same already-pinned runtime AndroidX dependencies are explicitly made available at compile/test versions from the reviewed runtime inventory. The callback is enabled only while visible idle settings are open; active preview/broadcast and Home delegate Back to Android. No legacy `onBackPressed` override or lint suppression. Unit tests cover the exact callback policy and the private device instrumentation test exercises dispatcher Back and checks active preview does not intercept it. Physical device gesture execution remains unverified in this successor.
- `allowBackup=false` remains, with explicit legacy and Android 12+ XML exclusions covering all nine app-data domains, including credential storage and device-protected storage, for both cloud backup and device transfer. No cross-platform transfer destination is configured. The verifier checks exact source rule structure, manifest references, AAB resource entries, and decoded APK rules/IDs via the existing Android build-tools aapt2. This is package/configuration evidence, not a claim that every OEM transfer implementation has been physically tested.
- Runtime legal inventory, checked dependency digests, existing UVC AAR and secure RTMP/common dependency pins remain unchanged. Previous independent [API34/API36 receiver CI](ROOTENCODER_LOGGING_QUALIFICATION.md#exact-qualified-receiver-and-source-pinned-shipping-selection) passed both wrong-host and untrusted TLS rejection before application traffic, with no sentinel logs, for the exact secure vendored RootEncoder modules. [Dependency security record](DEPENDENCY_SECURITY.md) separately documents same shipping 1.87 Bouncy Castle graph and negative receiver qualification. This successor retains the exact AAR hashes and `setTlsHostVerification(true)`; no new physical TLS session is claimed. The 5 TrustAllX509TrustManager warnings refer to Bouncy Castle dependency classes, not newly introduced application trust manager code; do not generalize receiver proof to unrelated SDK paths.
- The foreground wake lock is acquired only after foreground launch authorization, and released in `finishForeground` on owner Stop, notification Stop, reset/error, failure to launch and service destruction; source-only review plus prior private [Home continuity](foreground-home-qualification.md) evidence. Timeout lint warning remains because a genuine user-initiated long IRL broadcast can exceed a fixed idle timer. No new indefinite background task, hidden lock, or service changes. Exact lifecycle, lock-screen and prolonged thermal device validation remain release gates.
- Remaining nonfatal lint findings: dependency TLS (5); removed storage declarations (3, permissions absent in exact merged manifest); wake lock timeout (1); text localization (15); portrait/large-screen orientation (2); custom view constructor (1); compat drawable (1). No warning suppression introduced.

## Reproducible local verification

Use the configured JDK 17, existing validated Android platform/build-tools 36, strict dependency verification and pinned official bundletool version/hash already documented in `tools/build_play_package.sh`. Test-only debug sentinel variables must be absent from the release BuildConfig and compiled DEX. Release flags for lab and owner phone fallback must remain false. Build an unsigned package only:

```sh
WIRED_DEBUG_MODE=true WIRED_LAB_SERVER=rtmp://127.0.0.1:19355/play-ci-sentinel WIRED_LAB_KEY=play-ci-lab-sentinel \
 ./gradlew --offline --no-daemon --max-workers=1 --dependency-verification strict \
 :app:testReleaseUnitTest :app:lintRelease :app:bundleRelease :app:assembleRelease \
 :app:testDebugUnitTest :app:assembleDebugAndroidTest
python3 -m unittest discover -s tools -p 'test_play_*.py' -v
```

The existing `verify_play_package.py` command validates the exact unsigned AAB/APK without `--require-store-ready` as an engineering qualification only. The production gate must still reject the existing lab identity and incomplete evidence.

Required before the actual release: qualified newer all-ABI camera path and physical reliability/audio plus Play-generated 16KB runtime, exact manifest/privacy/FGS declarations, current Play account/closed-test eligibility, dedicated existing upload signer and exact owner review; no public provider claim beyond observed evidence.
