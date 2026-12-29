# Optional phone fallback (held integration)

The coordinator is a session-confined decision machine. It grants no
camera permission and is not wired to public streaming. The existing USB
recovery/slate path and installed application are unchanged.

The stable compositor currently has exactly one camera BufferQueue/GL texture,
USB-only identity/approval callbacks, and a USB-only `cameraAvailable()` check.
`warmUsb` requires SLATE. A second concurrent camera cannot be added safely by
calling the existing direct Camera2 source. In particular the Camera2 source's
orientation config belongs to RootEncoder, not the stable compositor's mesh.

A first implementation should use a bounded sequential switch:
1. Capture explicit per-session fallback consent, already-granted camera
   permission and successful camera foreground service type at visible prepare.
   Never start a permission prompt from the foreground service.
2. Instantiate after a previously presented wired stream loses camera, with
   its existing absolute recovery deadline, not at initial preview.
3. Execute START_PHONE on compositor owner, with a fresh single candidate
   BufferQueue, correct sensor/output transform, Camera2 readiness AND actual
   newer timestamp and successful output swap. Retain existing encoder/audio.
4. Execute RETIRE_INPUT by returning to slate and actually closing the previous
   camera and queue before acknowledging retired(epoch). No overlapping camera
   opens. USB may be enumerated during phone fallback but cannot be staged until
   retirement acknowledgement. USB identity is exact, not a generic device flag.
5. Route only matching epoch, typed candidate, exact USB identity and before
   deadline through presented. Phone presentation must not mark USB ready or
   adopt USB microphone; use existing microphone fallback policy and do not
   auto-unmute. Stop recovery on timeout/cancel; no encoder restart/reconnect.
6. Verify actual device permission revocation, rapid detach/attach, stale
   callbacks, phone orientation, fresh output frames, foreground/background
   behavior and receiver continuity. The current private beta requires successful visible activity
   CAMERA foreground promotion; the same authorized session may subsequently
   open or continue the phone while Studio is hidden.

Do not enable a public control merely because a policy test passed. The actual
camera adapter, dedicated typed compositor callbacks, orientation transform,
foreground type promotion, teardown ack and receiver test are prerequisites.

## Compositor adapter (separate held source)

`StableCameraCompositor.warmPhone(context, token, timeout, permit)` uses the
existing single candidate queue; it rechecks the current owner-visible service
permit before posting, at worker execution, and immediately before camera
start. `PhoneFallbackOpenPermit` carries immutable consent plus current
visibility and actual successful foreground CAMERA type; its close is terminal.
This permit is not an Android permission grant. The direct PhoneCameraSource
checks real CAMERA permission and facing/sensor readiness. New typed
`phonePresented(token)`, `phoneRetired(token)`, `phoneAvailable(token)`,
and token-fenced `retirePhone(token)` distinguish phone from USB callbacks.
The USB-only cameraAvailable predicate cannot adopt a phone as USB.
Phone UV mapping uses negotiated actual sensor input dimensions, output-relative
quarter-turn and crop in rotated coordinates, followed by actual SurfaceTexture
producer transform in the existing shader. Unit fixtures exercise synthetic
quarter-turn corner vectors and aspect; they do not prove physical sensor
orientation or that a camera-specific producer transform does not already
include another rotation.

The public owner integration remains held; the private beta below exercises this. At successful initial visible USB publishing
start, only if pre-live explicit fallback consent and recovery enabled, add
CAMERA to CONNECTED_DEVICE + MICROPHONE type in startForeground. Publish
permit.cameraForegroundType(true) only after Android actual success. Close on
service reset or type loss; publish visibility changes. Never try to promote
while backgrounded. Keep coordinator original CameraRecovery absolute deadline.
Phone-only typed callbacks must not call cameraRecovery.presented or trigger
USB microphone preference. On phone→USB transition wait phoneRetired before
new warmUsb and verify current exact attachment. After explicit hardware
orientation/receiver qualification, integrate the optional UI switch with
visible permission/consent explanation; default OFF. Existing main and normal
service path remain unchanged.

## Private receiver service integration

The separate private beta branch now wires the coordinator to the actual service,
without enabling public destinations. Setting is fresh OFF every activity/session;
available only for a real USB source with recovery selected, engineering build,
Private Wi-Fi lab, Android 30+, and a detected rear camera. Explicit Go dialog
describes background rear-camera capture and is tied to current exact session,
mode and endpoint; normal permission request occurs before preview. Only a
successful visible foreground service promotion adds CAMERA (with existing
CONNECTED_DEVICE and MICROPHONE). Its current permit is revoked on reset. Home
may hide Studio after that successful visible type grant; the same running
foreground session may then open the phone camera without a permission prompt.
Notification identifies the consent and current rear-camera fallback; Home
badge identifies actual phone presentation. No automatic unmute or new encoder.

Physical acceptance (owner-approved private Wi-Fi receiver only):
1. Confirm real wired Action6 receiver frames and normal audio; inspect explicit
   fallback OFF default. Start a control run without opting in: USB loss must
   produce slate, not a phone image. Stop and confirm foreground ends.
2. Choose private lab, real USB recovery, opt in, confirm the new dialog while
   visible. Verify notification/actual running camera-service type. Home then
   disconnect USB; keep same one receiver stream, verify rear phone target with
   physically labeled upright left/right markers in both output orientations.
   Require distinct live frames (move marker), no mirrored/stretched sensor
   image, no stale USB after transition. Verify no background permission prompt.
3. With existing mic muted, fallback must remain muted; with unmuted route,
   verify receiver audio continuity/phone preference, not just UI label.
4. Reconnect known approved USB while Home hidden. Verify phone closes before
   exact new camera begins, slate gap allowed, one stream/encoder retained,
   fresh UVC frames and existing USB mic attribution. New ungranted USB must not
   prompt until Studio visible. Repeat rapid retries and exact detach/replug.
5. Confirm owner Stop via notification while phone opening/presenting and after
   USB reacquisition. No camera or receiver after Stop, no revival after late
   callback. Revoke camera permission safely in separate fixture, confirm slate
   or terminal OS stop rather than new permission request.
6. Only after actual Camera2 teardown/receiver trace and physical sensor
   orientation are proven may public destination enablement be reviewed.

## Owner-debug opt-in candidate on safe foreground baseline

A separate owner-only compile flag `-PwiredOwnerPhoneFallback=true` permits the
same explicit experimental opt-in on real USB public-destination sessions in
debug engineering builds. It is false by default and hard-coded false in the
release variant. Ordinary engineering builds keep the private receiver-only
lane. The setting resets OFF each session, requires a real USB recovery source,
and the actual launch carries a separate affirmative confirmation tied to the
current generation/destination. Public consent explicitly explains that the
rear phone camera could broadcast surroundings while Studio is hidden. No
other behavior changes; the safe baseline leaves unqualified normal ABR off.

For the owner build the private receiver protocol above is still a prerequisite
before actual use. The pinned RootEncoder 2.8.2 bytecode's Camera2 close path
calls CameraCaptureSession.close and CameraDevice.close, then clears running
and device fields, but does not await an onClosed callback. The held candidate
therefore also fences new staging until conservative Android CameraManager
availability evidence for the exact relinquished camera ID: an unavailable
observation followed by that same ID's available callback after close request.
No inferred timeout or SDK running flag grants release; missing/ambiguous
evidence keeps slate until the original bounded recovery ends. This is not
physical HAL verification; actual Action6→phone→USB receiver and orientation
testing is still required. The owner flag is not suitable for public release.

## Native exact-device closure successor (owner debug, still held)

The fallback-only rear-camera adapter now uses Android Camera2 directly. The
standalone phone source, UVC transport, audio routing and single RTMP/encoder
instance are unchanged. Its supported rear camera must advertise a landscape
16:9 SurfaceTexture size at <=1080p, a known 90/270-degree sensor orientation and
a positive advertised AE frame range not exceeding the 30-fps output. It never
claims unsupported camera/format capability. A real configured repeating
capture still does not qualify a presentation without a new latched producer
timestamp and successful compositor swap.

The exact device callback object is fenced on a dedicated camera looper, which
outlives compositor teardown if a native open is pending. Cancellation after
open submission never treats an absent device object as closed. A late opened
device is immediately closed; no new UVC or phone input until onClosed from
the exact delivered object, or a proven no-request/synchronous rejection
condition. If closure is not acknowledged within 12 seconds the stream is
stopped safely rather than opening competing inputs. The user still has the
original 20-minute absolute recovery deadline. Permission/permit is checked
for each composed phone frame (with actual Android foreground camera type read
back after promotion); revocation yields slate/retirement, never re-prompts
from the service. Foreground source-change badges and transient in-preview
messages follow only actual session state edges; attach, background and metric
callbacks do not replay them.

Build locally with the existing offline Android SDK/JDK/Gradle:
```
./gradlew --offline --no-daemon --max-workers=2 \
  -PwiredOwnerPhoneFallback=true -PwiredOwnerUvc15=true \
  testDebugUnitTest assembleDebug assembleDebugAndroidTest
```
The owner debug opt-in remains OFF every fresh activity/session. Release
builds hard-code the owner flag false. No public destination, fallback feature
release or physical proof is implied by building APKs. For the first physical
trial, use a disposable private Wi-Fi receiver; confirm stopped/no existing
stream and owner consent, verify exact APK/signing key before installation,
and use the real Studio Connect source/Go live dialog. The physical steps
above require owner-controlled USB detach/replug and receiver proof:
same connection, actual distinct rear-camera frames and orientation markers,
muted/unmuted audio, frame timestamps, exact UVC reacquisition, cancellation
during pending camera open, and notification Stop. Keep stable installed
APK recoverable; do not deploy on evidence from host tests alone.
