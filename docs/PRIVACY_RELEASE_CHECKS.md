# Privacy policy and release qualification

The public policy is served from the project-only GitHub Pages site at
https://jongan69.github.io/pocketroar-wired/. The source is
`site/privacy/index.html`; `.github/workflows/privacy-pages.yml` builds and
deploys **only** that folder on main. It does not deploy other repository docs,
software, credentials or artifacts. The page itself is static, accessible,
script-free and does not submit forms or load third-party resources. GitHub
hosts it and handles normal request metadata. The developer-approved public
contact is the app-specific address in the policy. MainActivity opens the
same URL with Android's external viewer only when explicitly tapped while
idle.

## Evidence: source audit, not a Data safety certification

Baseline 99189a3 plus the policy link; recheck every release candidate.

- Android manifest requests Internet, camera, mic, network state; broad
  storage permissions from the UVC AAR are removed. The dependency manifest
  additionally declares foreground-service permission, but current Wired
  does not implement background broadcasting. Release package inspection
  guards against unintended high-risk permissions and debug configuration.
- MainActivity's only app-directed network paths observed are the manually
  selected RTMPS ingest (RootEncoder), official creator dashboard via ACTION_VIEW,
  and the new explicitly selected privacy website. No developer backend,
  tracker, advertising integration, account linking or automatic metadata
  API call was found in application-owned production source. User-selected
  media can be composited into the stream; connection credentials and normal
  protocol metadata necessarily go to the ingest destination. Local encryption
  protects saved credentials at rest, not the endpoint's downstream handling.
- Exact pinned RootEncoder 2.8.2 upstream source:
  [RtmpClient.kt](https://github.com/pedroSG94/RootEncoder/blob/2.8.2/rtmp/src/main/java/com/pedro/rtmp/rtmp/RtmpClient.kt),
  [CommandsManagerImp.kt](https://github.com/pedroSG94/RootEncoder/blob/2.8.2/rtmp/src/main/java/com/pedro/rtmp/rtmp/CommandsManagerImp.kt).
  RTMP connect uses user-selected host, port, app, stream name, tcUrl and
  authentication; payload metadata includes encoder string, video size/fps,
  codec, audio sample rate/bits/stereo. The app ignores detailed callback
  errors and enables TLS hostname verification. **Upstream setLogs(false)
  is not an absolute no-logging guarantee:** this method forwards to
  sender logs, while RtmpClient also has exception, parser-failure and
  server-supplied error-description Log.e calls outside that sender control.
  A malicious/rejecting endpoint might echo sensitive information. Do not
  promise credential-free raw logcat or submit it. Verify and, if necessary,
  sanitize/fix upstream through a compatible, qualified dependency before
  considering the failure-path security gate closed.
- Shipped UVC AAR SHA-256
  `4f12863b00c3410c766e22bcd98d6cf38c145998aff8d43a7cab1f05d0d162d9`.
  Inspected its manifest and source-mapping evidence in
  [camera conformance](CAMERA_USB_CONFORMANCE.md) and pinned native replay
  tests. Camera transport is USB host and local decoding. In inspected
  source there is no observed developer telemetry destination; ordinary USB
  SDK diagnostic logging remains possible. AndroidX, Hutool and all
  resolved runtime dependencies still require exact release package
  inspection. This audit is not a runtime proof that every dependency
  avoids unexpected network requests.

## Repeat before Play privacy/Data safety submission

1. Build exact release APK/AAB; record SHA, dependency lock/manifest, and
   inspect actual packaged runtime. Ensure no private-lab keys or cleartext
   mode, no additional tracking or unexpected permission.
2. Use an isolated instrumented device/emulator and controlled network
   capture with **disposable** data: observe idle, permission denial,
   preview, local metadata Save, Save/Forget, policy-link cancellation,
   authorized private ingest start/stop, and provider connection/auth
   failure. Attribute packets by app/process rather than other OS traffic.
   The official dashboard and policy are external browser requests only
   after explicit selection. Do not use real credentials or public media.
3. Force an ingest rejection containing a disposable sentinel string on
   a controlled receiver. Inspect local logcat in the isolated test solely
   for sentinel leakage; save only counts/pass/fail, never raw logs. Verify
   RTMPS rejects invalid hostname/certificate without falling back. No
   claim that log redaction or TLS negative paths were runtime-qualified
   until those tests actually pass on release-relevant code.
4. Use the already-reviewed [closed-test QA](PLAY_CLOSED_TEST_QA.md#privacy-and-play-data-safety-preflight-developer-not-tester)
   and [official Google Data safety instructions](https://support.google.com/googleplay/android-developer/answer/10787469).
   Check collection/sharing and user-initiated transfer exceptions per
   data type and recipient; current policy describes actual functionality,
   not a zero-data declaration. Verify the public policy returns HTTPS 200
   anonymously and the in-app link points to that exact URL. Record the
   review and submit truthful form responses only in the owner's authorized
   Play Console workflow. No third-party form is submitted by this guide.
