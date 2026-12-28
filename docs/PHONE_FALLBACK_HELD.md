# Optional phone fallback (held integration)

The coordinator is a source-only, session-confined decision machine. It grants no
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
   behavior and receiver continuity. A phone start requires visible activity
   in this conservative policy; a previously started phone may continue while
   properly typed foreground service remains authorized.

Do not enable a public control merely because a policy test passed. The actual
camera adapter, dedicated typed compositor callbacks, orientation transform,
foreground type promotion, teardown ack and receiver test are prerequisites.
