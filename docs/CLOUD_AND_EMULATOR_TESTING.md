# Portable Android media testing (private, no cloud billing by default)

This is an additional test-only lane, independent of existing ADB-reverse Wi-Fi/RTMP/SRT lab tests and native UVC parser replay. It exercises the actual app's synthetic PatternSource, RootEncoder H.264 720p30 profile, local recording, MediaExtractor/MediaCodec decode and two-frame visual-motion check. The synthetic source is not a physical camera; NoAudioSource produces a video-only recording without microphone access. It never calls startStream, uses disposable loopback build configuration only, writes an ephemeral app-cache file and deletes it afterward. A passing result is a functional source/encoder/decode smoke on that device/build, not a 30fps/thermal/USB/RTMP delivery qualification. The existing accessibility startup smoke is also portable. Only tests annotated PortableMediaLab are eligible.

## Local/CI

AGP manages and provisions two local AOSP virtual devices, wiredApi34 and wiredApi36. They are not Firebase devices and require no Google billing project. The pinned AAR includes x86/x86_64 and ARM libraries. Use SDK/JDK as in the README; a local emulator requires a supported hardware acceleration setup and downloaded system image. The managed task is not run by ordinary assemble/unit/lint.

```bash
./gradlew :app:wiredApi34DebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.annotation=com.pocketroar.wired.PortableMediaLab \
  -PwiredDebugMode=true -PwiredLabServer=rtmp://127.0.0.1:19355/live -PwiredLabKey=wired-test
```

Use wiredApi36 for the newer API. On headless CI use the official SwiftShader flag. The opt-in Portable Android media lab GitHub Actions workflow targets a standard Linux runner (requires KVM), no Google cloud credentials or device-farm calls. Dispatch runs the selected API; a PR labeled portable-media-emulator runs both APIs independently; ordinary CI still compiles the instrumentation APK. The reusable [release test gate](RELEASE_TEST_GATES.md) requires both APIs once on the exact release candidate; it verifies exact successful XML cases and is separate from Play package signing or distribution. Reports are synthetic only, not actual camera artifacts or credentials. Confirm GitHub runner eligibility/cost before dispatch; no paid larger runner or remote services.

## Google hosted options (official documentation as of December 2026)

The existing Firebase Test Lab Spark quota is 10 virtual and 5 physical test runs per project/day; Blaze has 60 virtual and 30 physical test minutes/day at no charge followed by $1/hour virtual and $5/hour physical. Android Device Streaming offers 30 minutes/project/month; paid extra time is $0.15/min. Google’s Firebase-console test guide now requires Blaze, so verify a genuinely no-billing Spark project and CLI capacity without upgrading before reserving any device. Never enable billing or assume budget alerts cap charges. Firebase Test Lab was deprecated December 2026 and is scheduled to end September 30, 2027; its replacement Developer Device Platform (DDP) is in preview. Automated Device Run uses Cloud Billing, and current preview rates are $0.083/min physical, $0.017/min emulator; the published standard pricing beginning April/May 2027 is $0.20/min physical and $0.06/min emulators. DDP's Device Streaming API separately documents 30 physical-device minutes per month in non-billed projects; availability and exact quota must be checked. DDP artifact buckets and retries may also incur billing. Do not create resources, enable a paid plan, or reserve cloud devices without explicit approval.

Notably Google's catalog lists the actual Moto G Play 2024 (fogona-34, API 34), both Automation and Streaming. This is a useful potential physical-device **synthetic** compatibility target if free capacity is verified; check supported ABI and availability instead of assuming the model remains offered. Pixel/API36 and other listed physical devices can broaden codec/UI capability evidence. A remote ADB session does not attach Sony/DJI hardware or grant control over its USB port. The standard Android Emulator lacks virtual USB hardware; a historical local emulator release documents QEMU physical USB passthrough, which is not a cloud mechanism or proof of real electrical negotiation. Camera-enabled catalog variants do not promise external UVC hardware. No hosted test should be described as physical Sony/hub hot-swap or cellphone RF/audio qualification.

If the owner authorizes a no-billing hosted project after local smoke:
- build debug/test APKs with just the disposable default lab configuration, never a real platform endpoint or credentials;
- use the exact PortableMediaLab class/annotation filter in Test Lab instrumentation or DDP Device Run, a single device and bounded timeout; no orchestrator/retry/matrix expansion until quota is confirmed;
- do not run host-dependent LabQuickstartDeviceTest/WifiLabDeviceTest/SRT tests in unattended cloud runs. They require explicit host lab receivers/ADB reverse. This portable test records/decodes inside the device itself and does not need the host receiver.

Example existing FTL CLI syntax, only after verifying project and model ID:
```bash
gcloud firebase test android models list
gcloud firebase test android run --type instrumentation \
  --app app/build/outputs/apk/debug/app-debug.apk \
  --test app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk \
  --device model=VERIFIED_MODEL,version=34,locale=en,orientation=portrait \
  --test-targets annotation=com.pocketroar.wired.PortableMediaLab --timeout 3m
```
The DDP successor uses gcloud beta device-run sessions submit instrumentation, explicit catalog ID, --target-app, --test, --test-targets annotation=..., and --instrumentation-timeout. See its official guide. No account/project/device was provisioned for this change.

## Separate physical gates

Record distinct evidence for UVC payload replay, actual camera/phone/hub enumeration and first-frame, failed negotiation, real cable detach/attach, Sony-to-DJI switch, mic routing, network RF/failover, and sustained thermal/battery. The portable test cannot establish any of these. Google Play pre-launch reports crawl actual uploaded test/release artifacts and are supplementary only, not a substitute for explicit instrumentation; never upload a Play artifact just to get a report without approval.

Primary references:
- [Gradle build-managed devices](https://developer.android.com/studio/test/managed-devices); [AGP 8.13 ManagedDevices](https://developer.android.com/reference/tools/gradle-api/8.13/com/android/build/api/dsl/ManagedDevices)
- [Emulator limitations](https://developer.android.com/studio/run/advanced-emulator-usage); [Android USB host](https://developer.android.com/develop/connectivity/usb/host)
- [FTL quotas](https://firebase.google.com/docs/test-lab/usage-quotas-pricing); [FTL CLI](https://firebase.google.com/docs/test-lab/android/command-line); [FTL migration FAQ](https://firebase.google.com/docs/test-lab/migrate-faq)
- [DDP pricing](https://cloud.google.com/products/developer-device-platform); [Device Catalog](https://docs.cloud.google.com/developer-device-platform/device-run/device-catalog); [Device Run instrumentation](https://docs.cloud.google.com/developer-device-platform/device-run/android-instrument); [Device Streaming quota](https://docs.cloud.google.com/developer-device-platform/device-streaming)
- [RootEncoder v2.8.2 StreamBase](https://github.com/pedroSG94/RootEncoder/blob/2.8.2/library/src/main/java/com/pedro/library/base/StreamBase.kt)
