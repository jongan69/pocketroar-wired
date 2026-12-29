# Architecture

## One session, one output

The application is a native Android studio, not a cloud transcoder. The source
is explicitly selected: a compatible USB camera (UVC/MJPEG) or a phone
camera. Stock RootEncoder owns the hardware H.264/AAC encoder and secure
ingest. No application-side per-frame bitmap conversion, duplicate encoder,
or mandatory relay. The direct UVC release path retains its existing pinned
native dependency. The explicitly selected engineering continuity path uses
one stable GL compositor: input Surface → compositor → existing encoder and
preview. It can stage one current source without changing session orientation
or encoder dimensions. No unsupported frame format is inferred from a USB
device identity.

| Boundary | Responsibility |
| --- | --- |
| MainActivity / StudioUi / StudioHomePolicy | Select source, destination and settings while idle; monitor state; request deliberate start/Stop; lifecycle-bound preview |
| StreamForegroundService / StreamSession | Own the explicitly started session, service notification, camera/audio/transport and wakelock; detach the UI monitor without retiring an active foreground session |
| UsbCameraSource / CameraProfile / UsbCaptureTopology / PreviewFrameEvidence | Permission, exact physical attachment, negotiated compatible modes and advancing input-frame readiness |
| PhoneCameraSource / NativeFallbackCameraSource / ExactCameraCloseFence | Deliberate phone input; exact closure and separate owner-only fallback admission |
| CameraRecovery / StableCameraCompositor / PhoneFallbackCoordinator | Bounded engineering slate, exact source-generation fencing and optional explicitly consented rear-camera handoff; no duplicate session |
| RecoveryMicrophoneRoute | Request the presented USB camera's microphone where attributable; fall back to phone on camera loss, retry enumeration; preference is not actual routed audio |
| PublicAdaptiveVideoBitrate / NetworkPressureMonitor | Conservative opt-in video-only bitrate adjustment, real sender/queue signals and bounded recovery; no automatic frame-rate changes |
| DestinationProfile / StreamPolicy / DestinationVault | Secure destination validation, redacted display, isolated local encrypted credentials; no provider login or secret embedding |
| LiveHealth / SessionDiagnostics / KickChatDock | Compact non-video monitoring, bounded local transition history, optional signed-out read-only public chat; no recording of credentials or private media |

Keep session state and source state separate. A bare connection or input
preview is not independent viewer playback. A camera that presents genuine
frames may still fail audio synchronization or remote delivery. Stream
orientation is fixed at session start; portrait UI monitoring is not proof
of portrait receiver output.

## Safety defaults

The opted-in recovery preference may persist, but actual camera recovery is
engineering-gated; the default release remains direct UVC. Phone fallback is
off on every session start and requires engineering eligibility, a supported
destination, a viable rear camera and specific current-session consent.
Owner public beta and native ARM dependency options are disabled unless
explicitly supplied. Ordinary adaptive bitrate defaults off; the private
lab controller and synthetic patterns cannot enter normal release builds.
No automatic restart, secret export, cloud sync, dynamic camera-side settings,
or multi-modem bonding. The existing release verifier rejects hidden lab
configuration and unreviewed native package bytes. Privacy-sensitive fallback
must never be silently enabled by a malformed or absent preference.

The foreground service is started from a visible deliberate user action, with
camera/microphone/connected-device types and a persistent Stop notification.
No concealed USB permission prompt: background recovery can proceed only with
the exact existing permission. Foreground continuity has a private synthetic
receiver test; it is not yet full hardware field qualification.

## Native supply chain and release selection

RootEncoder and UVC native components are pinned and independently reviewed.
Default release selects the original four-ABI AAR. The physically exercised
owner ARM debug candidate and reproducible held all-ABI candidate are
distinct artifacts, not interchangeable. Default shipping bytes are untouched.
The [rebuild and recipient instructions](RECIPIENT_NATIVE_REBUILD.md) cover
the optional exact UVC1.5/parser patch provenance, ABI and license packaging
and the separate unsigned recipient fixture. These are local engineering
proofs; actual recipient JNI load, 16KB runtime and legal distribution review
are still required.

## Product focus

Prioritize source reliability, actual microphone routing, receiver continuity,
mobile power/thermal behavior, a clear chat-first monitor and independent
playback. Additional platform login, relay/bonding, privacy/BRB, clip markers
and additional encoders are deliberately deferred. Any privacy feature must
prove queued video and audio have ceased at sender/receiver boundaries, not
merely a button, local preview or keyframe. Clip marks require an explicit
stream/VOD timebase. See [consolidated source status](CONSOLIDATED_RELEASE_STATUS.md)
and [release gates](RELEASE_GATES.md). No feature is promoted from an
engineering receipt without the corresponding actual qualification.
