# Play App content and Data Safety review worksheet

Source baseline: exact main c1e35c534b45280029abde4f1863908c8514c97e.
This worksheet is preparation, not a certification, declaration or an
actual Play submission. Confirm the actual signed/installed release variant
and current Console questions before answering. An app exclusively on the
internal test track is exempt from completing the Data Safety form under
[official Google Data Safety guidance](https://support.google.com/googleplay/android-developer/answer/10787469).
Closed, open and production tracks require truthful disclosure. The
internal exemption does not remove privacy policy, actual consent,
third-party licensing or other applicable Play policy requirements.

## Source and evidence

- [Manifest](../app/src/main/AndroidManifest.xml): Internet, camera,
  microphone, network state, USB host required; broad media/storage
  permissions removed, no location permission, no backup, no cleartext
  traffic. Dependency foreground-service permission does not create a
  background streaming feature; MainActivity stops on leaving foreground.
- [MainActivity](../app/src/main/java/com/pocketroar/wired/MainActivity.java)
  directly selects streaming destination, permission-gated USB preview,
  phone microphone, H.264/AAC; deliberate Go live then Start broadcast.
  Preview/no source/cancel do not start sending. Release has only Kick and
  Custom RTMPS, no test mode/synthetic stream/TikTok/RTMP, no API OAuth,
  account linking or developer-hosted ingest. Optional public Kick chat is a signed-out
  noninteractive provider browser dock, separate from the encoder. The external creator dashboard
  is an explicitly tapped external HTTPS browser intent only.
- [StreamPolicy](../app/src/main/java/com/pocketroar/wired/StreamPolicy.java)
  validates recognized Kick ingest host or authorized Custom RTMPS;
  explicit user-entered URL/key and validated TLS. Custom release rejects
  localhost/private IPv4. No automatic fallback to plaintext; no
  nonuser-selected service. Credential and technical metadata are sent
  to the selected ingest. Receiver sees normal protocol/network metadata
  (e.g. IP), resolution, requested fps/codec/sample rate, encoder.
- [DestinationVault](../app/src/main/java/com/pocketroar/wired/DestinationVault.java)
  saves URL+key on explicit Save or Start, AES-256-GCM Android Keystore,
  private preferences, per-platform key and ciphertext, no export or
  backup. Forget removes local key/ciphertext, not provider token or VOD.
- [KickDraftEditor](../app/src/main/java/com/pocketroar/wired/KickDraftEditor.java)
  saves title/category/tags in local app-private preferences; preview JSON
  only, no network/API request/copy to third party, no OAuth from the draft editor/linked
  social account and no developer-owned account. Clear draft by clearing
  fields and saving, or Android app storage clear/uninstall.
- Optional [Kick chat dock](../app/src/main/java/com/pocketroar/wired/KickChatDock.java)
  uses a user-selected public handle and Kick’s documented HTTPS public page.
  The only saved data is the public handle and visibility preference; no login,
  stream key, message submission, bridge, cookies, DOM storage or media overlay.
  Provider web assets may receive normal request metadata. Observe exact release
  network behavior, including third-party provider resources; do not assume
  no tracking based solely on app source. Hide/Stop releases the view.
- User intentionally chooses an optional corner graphic with Android
  document picker. No library-wide storage collection or URI persistence;
  read sampled pixels into memory. If included in stream, pixels leave
  the device as composited image content; no separate file upload.
  Copy now makes this explicit.
- [SessionDiagnostics](../app/src/main/java/com/pocketroar/wired/SessionDiagnostics.java)
  local process memory only: device status, battery, thermal, network
  quality, packet counts, throughput and queue. There is no automated
  telemetry upload, cloud crash reports, persistent or share/export path.
  Support correspondence via external email is separate user-initiated
  contact; the public policy explains its retention and deletion.
- Exact [runtime attribution](runtime-license-inventory.json) covers
  85 selected Maven coordinates, matched Bouncy Castle 1.87, original
  notice texts and full native source/relink proof. CI main package
  51319116232, SHA 9bc8425242c57f1654ff53753b63d537f3263e3c296ccb3a8866890079165b05,
  actual 20 native .so/four ABIs/16KiB, 20 legal files, target36,
  no debug lab fields. This is the previous exact source baseline, not
  a promise of identical digest after any copy or source change.
- [Private RTMPS qualification](https://github.com/jongan69/pocketroar-wired/actions/runs/51317119263)
  both API34/36 actual synthetic media full decode via private TLS1.3,
  independent wrong-host/untrusted certificate rejection before
  application data, zero synthetic key/auth/metadata log sentinels. An
  initial API36 packet-gap miss was retained; exact rerun passed without
  threshold change. This is a private emulator proof using real SDK,
  not proof of current physical camera stream, cellular, long duration
  battery or whole-release network absence. No broad packet capture of
  all release paths yet; verify on exact signed artifact before making
  final closed/production declaration.
- **Previous** public privacy policy snapshot https://pages.jongan.com/pocketroar-wired/
  anonymous HTTPS 200, TLS verify successful and byte-equal to
  site/privacy/index.html SHA256 4a7ef4d84c38e4e8e07a5123dbcbaf014ca5818a85e39d6aebe1fa510519c7a5.
  Static, no scripts/analytics/form, accessible in the app. GitHub
  hosting may have normal web request metadata. Policy names developer
  Jon Gan and app-specific public contact jongprofile@gmail.com. The present
  source adds the optional chat disclosure; publish and verify the revised policy
  and effective date before distributing the chat feature.

## Conservative worksheet, not yet submitted

Google defines collection by off-device transmission, even to a
third-party server via an embedded SDK. Expected user-initiated transfer
may be exempt from **sharing**; that does not exempt collection.
Transport TLS is not end-to-end encryption against a platform that
receives, decodes and can retain media. Do not select ephemeral handling
for data the intended destination may retain.

| Console question | Draft response and exact reasoning |
|---|---|
| Collect or share user data? | **Yes**: live media and necessary credentials/protocol details leave the device when the creator starts a stream; the optional public chat page transmits public handle and ordinary web metadata when opened; absence of a developer backend does not mean no collection. |
| Photos/videos: Videos | **Collected**, App functionality, **required for core broadcasting**: user can remain in preview or cancel but actual live broadcast cannot work without video. Not exclusively ephemeral. |
| Audio: Voice or sound recordings | **Collected**, App functionality, **required for core broadcasting**: release requires microphone permission and prepares phone mic; no release mute/optional audio-only path proved. Not exclusively ephemeral. |
| Photos/videos: Photos | **Collected**, **optional**, App functionality if user adds a photo overlay that is composited into transmitted video; no collection if user leaves overlay off. This conservative content declaration avoids claiming selected photos cannot leave the device. Not exclusively ephemeral. |
| Personal info: User IDs | **Conservatively collected**, App functionality, required to authenticate actual broadcast; Kick stream key is revocable account/channel-linked authentication material, not a PocketRoar ID. Custom key can be opaque/unrelated to personal identity; if exact review demonstrates no account/identifiable user association, revisit this type rather than infer. The optional chat channel handle is a public provider username and is transmitted to Kick; include its user-ID use where applicable. The form has no dedicated credential type; do not invent usernames or own accounts. Not exclusively ephemeral. |
| Shared? | **No for each above only if the expected, specific user-action exception applies**: creator chooses destination+credentials and explicitly confirms Start after media/graphic/destination/authentication disclosure. Recipient is the creator's selected third party, not the developer's service provider. Evaluate the explicit Show chat/Channel selection and provider resource transfers separately. If any other transfer is found or disclosure/expectation is inadequate, mark the affected types shared, App functionality; do not use exception automatically. |
| Data encrypted in transit? | **Yes for observed release app-directed user data transfers**: mandatory RTMPS, hostname check, real TLS negative and positive tests. Verify no other app/SDK collection paths on signed variant; debug plaintext fixtures not distributed. Receiving service can still see/retain plaintext. |
| Account creation/deletion | **My app does not allow creation of an account**. External platform signup/login via browser is not PocketRoar account registration. No PocketRoar account deletion URL exists; local Forget/Clear storage/draft controls, provider controls for remote data, published privacy contact for support data. |
| Request collected-data deletion? | Conservatively do not advertise generalized developer deletion badge: developer cannot delete provider footage or external platform account/key data. Local deletion and privacy contact for direct support correspondence exist, destination-specific deletion follows provider controls. If Console asks narrowly about developer-held data explain contact and lack of backend; never promise remote deletion. |
| Independent security review, Families, UPI | No certification claimed or paid assessment performed. No in-app payment/UPI; paid Play purchase is not developer app collection of financial records. Confirm actual target age/content separately; do not declare children targeted without review. |
| Ads | No app ad SDK or ad placement observed; external provider may have independent ads. Confirm actual Console declaration based on release. |

Not observed as app-owned off-device collection: physical location, names,
email/phone, payment/financial/health data, contacts/calendar, messages,
installed-app list, web history, advertising ID, IMEI/device IDs,
analytics or crash/diagnostic counters. Normal network IP to selected
ingest is not used by Wired to derive physical location or device identity;
Google instructs categorization according to actual use, not automatic
location or identifier disclosure merely because transport carries an IP.
Stream technical encoder settings are protocol metadata, not developer
analytics or diagnostic reporting. Recheck if any actual provider SDK,
hardware or release build starts emitting additional user data. Arbitrary
people or personal details appearing in creator-chosen video are still
video/audio content; Wired does not intentionally extract sensitive traits.

Official [Data Safety collection/sharing definitions](https://support.google.com/googleplay/android-developer/answer/10787469),
[User data policy](https://support.google.com/googleplay/android-developer/answer/10144311),
[Account deletion policy](https://support.google.com/googleplay/android-developer/answer/13327111).

## App access: truthful review instructions

The app opens without signing in. No account or in-app paywall restricts
UI, local setup, encrypted Save/Forget, local diagnostics, metadata draft
or privacy notices. Full useful broadcast nevertheless requires an Android
USB-host device, real compatible UVC camera and a valid authorized
destination stream key. Do not claim every feature can be reviewed with no
equipment or key. If Console asks whether **all or some functionality is
restricted**, conservatively disclose that full transmission requires
external destination credentials and USB hardware; no PocketRoar login.
Use **Any other instructions** with the actual reviewer-only test resource
if available. Google expects reusable access details where full feature
access is restricted. The external company account is not supplied here.

Copy-ready reviewer note (safe device setup, no account credentials):

> PocketRoar Wired has no app sign-in. Open landscape; inspect Setup,
> choose Custom RTMPS, quality, graphics, USB connection, Session
> diagnostics, privacy and open-source notices. For a local-only Save/
> Forget demo enter rtmps://fixture.invalid/live and a disposable syntax
> value, choose Save, switch modes and Forget. Never Start broadcast
> using this non-routable fixture. No media is sent by setup/preview.
> For actual preview, use a USB-host/OTG Android phone, compatible UVC
> camera set to USB Streaming (Sony) or Webcam (DJI), data cable/hub,
> grant requested camera, microphone and USB permissions, select
> Connect source, wait for received frames. No phone camera fallback.

Actual live review, **only after authorized receiver exists**:

> Use a reviewer-only access-controlled RTMPS server address and
> disposable stream key. Select Custom RTMPS; enter server separately
> from key. A secure publicly routable hostname and trusted cert are
> required (no private IPv4, localhost or insecure RTMP in the Play
> release). Connect camera, wait for preview, Go live and explicitly
> confirm Start broadcast. Use neutral content; do not use a real
> personal Kick account/channel or public footage. Verify receiver
> decodes video/audio, Stop and Forget the temporary key. Leaving the
> foreground stops streaming.

A permanent/adequately reusable reviewer-only private receiver and
credential has **not been provisioned or approved**. No actual login
account or production stream key should be shared. The ephemeral CI
loopback uses synthetic footage and private TLS fixture; not an
externally accessible Play reviewer endpoint, and release Custom RTMPS
rejects private hosts. Without authorized reachable ingest and hardware,
provide the setup steps, clearly disclose full-stream dependency and
limitations, and arrange a genuine neutral hardware demonstration of
the exact candidate (if Play requests it); do not use a public live
stream, false key, fake preview, hidden test-only mode or unsupported
claim. Google alone determines reviewer needs/eligibility. Official
[Prepare app for review](https://support.google.com/googleplay/android-developer/answer/9859455)
and [review access guidance](https://support.google.com/googleplay/android-developer/answer/15748846).

No actual Play form, owner key, reviewer account, endpoint deployment or
data transmission was performed by this worksheet.
