# Google Play release preparation — not yet qualified

**Incremental workflow:** see [owner release orchestration](GOOGLE_PLAY_ORCHESTRATION.md) for exact version tags, updated separate testing/production bootstrap, internal draft reuse, owner-controlled promotion and WIF templates. Where this original preparation guide differs, the newer orchestration policy governs.

**Current status:** unsigned internal engineering candidate `0.1.0-internal` (versionCode 2). See [internal test bootstrap](PLAY_INTERNAL_BOOTSTRAP.md); nonproduction qualification is not distribution permission. The original strict production gate remains false.
No signed Play AAB, public APK, tag, upload, account, billing or publication is
created by this change. The existing physical and licensing
[release gates](RELEASE_GATES.md) remain in force.

## Package verification

The separate **Verify Play package (unsigned)** Actions workflow runs on PRs
and main. It uses JDK 17, checked Gradle wrapper/AGP 8.13.2, SDK/build-tools
36, existing strict dependency verification, pinned UVC AAR and Google
bundletool 1.18.3 (official asset SHA-256). It runs release tests/lint, builds
an unsigned AAB and APK, deliberately sets debug lab sentinel values then
checks the actual release BuildConfig and DEX have none, and checks:

- package `com.pocketroar.wired`, SDK 26/36, release not debuggable, backup
  and cleartext disabled, expected permissions/USB host capability;
- AAB structural validation and `PAGE_ALIGNMENT_16K` config;
- real packaged native libraries for all four supported ABIs, correct ELF
  machine/class with every LOAD segment at least 16 KB and congruent offset;
- actual locally assembled unsigned APK 16 KB `zipalign` check;
- exact pinned UVC native library inventory and original license assets in
  both packages, including Hutool 5.8.35 Mulan PSL v2.

This is a reproducible pinned build path, **not** a claim of bit-for-bit
reproducibility across all build machines or a test on a real 16 KB device.
CI publishes no downloadable binary artifact. Play-generated APKs and
Android 16 KB real/emulated runtime still require qualification after an
authorized internal draft. The binary license gate needs a complete
resolved runtime dependency inventory and actual upstream corresponding
source/relink/notice obligations independently reviewed, not just files
present. For LGPL components preserve the corresponding source and an
effective way to replace/relink the library consistent with its terms.
No claim of complete licensing compliance until reviewed.

## Owner prerequisites and price

- If no existing Play Console developer account, Google has a US$25 one-time
  registration fee plus identity/device verification; the owner must do
  those steps (no registration/spend authorized in this change). Confirm an
  existing account before paying again.
- New personal accounts subject to the Play eligibility rule require at
  least 12 continuously opted-in closed-test testers for 14 days and a
  production-access application. Confirm account-specific requirements.
- The intended model is a paid app at **US$9.99**; no in-app subscriptions or
  purchase SDK added. Configure paid app pricing, countries, merchant and
  tax/payment profile personally in Console; do not ever release this
  package as free if intending to charge later. Google local taxes, exchange
  rules and service fees affect proceeds. No price change or purchase made.
- Create the app record in the existing correct owner account, accept Play
  App Signing, use a dedicated **upload key** (not the Play app-signing
  key). First app/bundle/listing and first publication require Console
  steps before using the publisher API; do not create/upload them via a bot.
- Complete store listing, support contact, privacy policy URL **and in-app
  link**, Data Safety, age rating, target audience, ads, app-access and
  applicable declarations. See the draft below; do not submit unverified
  claims. Capture actual safe screenshots/feature graphic, no keys/QRs,
  unsupported platform claims or unverified performance marketing.
- Resolve all physical tests, 16 KB generated APK/runtime, security and
  third-party license gates. Advance to a non-lab version and final label
  only after exact owner review. Check `docs/play-release-gate.json` evidence;
  every required item must be genuinely satisfied. Its current false/blank
  values intentionally prevent signing and upload.

Official references: [developer account](https://support.google.com/googleplay/android-developer/answer/6112435),
[new personal account testing](https://support.google.com/googleplay/android-developer/answer/14151465),
[app pricing](https://support.google.com/googleplay/android-developer/answer/6334373),
[target API](https://developer.android.com/google/play/requirements/target-sdk),
[16 KB pages](https://developer.android.com/guide/practices/page-sizes),
[Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756),
[Data Safety](https://support.google.com/googleplay/android-developer/answer/10787469).

## Protected owner workflow (future only)

The manually dispatched `play-draft.yml` workflow is for the owner's own
repository and Play account. It rejects non-main, wrong SHA/version,
unqualified lab build, and missing exact draft confirmation **before** the
protected environment. Configure the GitHub environment
`google-play-draft` with required human reviewers (prevent self-review if
possible), main-only deployment branch, no bypass, and explicitly approve
each exact SHA/version. Do not enable the environment or secrets yet.
No production deploy action is provided. Never run on forks or PR heads.

- Environment variable `PLAY_DRAFT_UPLOAD_ENABLED` unset/false until ready.
  Required reviewed inputs: main commit SHA, approved versionCode,
  `PREPARE_INTERNAL_DRAFT_ONLY`. The committed gate must also pass.
- Use Google Cloud Workload Identity Federation with a dedicated Play
  service account, restricted repository owner/id, main branch, exact
  workflow and protected environment OIDC claims. Enable Android Publisher
  API and narrow only this app's internal testing release permission in
  Play Console; no production release, financial or admin permission.
  Store environment variables `PLAY_WORKLOAD_IDENTITY_PROVIDER` and
  `PLAY_SERVICE_ACCOUNT` (not credentials). No long-lived Google service
  account JSON keys; official pinned Google auth action requests a limited
  short-lived `androidpublisher` token only at the draft step.
- Owner-provided upload-keystore environment secrets
  `PLAY_UPLOAD_KEYSTORE_B64`, `PLAY_UPLOAD_STORE_PASSWORD`,
  `PLAY_UPLOAD_KEY_PASSWORD`, and environment variables
  `PLAY_UPLOAD_KEY_ALIAS`, `PLAY_UPLOAD_CERT_SHA256` (exact expected 64-hex
  upload certificate fingerprint). Do not put key material in Git, logs, a
  chat, uploaded artifacts or settings captured in screenshots. No key
  generation/export or secret provisioning is performed here. Sign only
  after the protected exact package checks; verify the signature and
  certificate, remove temporary key material and never upload a signed
  artifact to GitHub.
- The normal build has no signing credentials. It is rebuilt and verified
  under the same pinned source/toolchain before the protected sign step.
  On any signer or Play API error, stop and inspect the Console. Do not
  retry automatically after ambiguous upload/commit. Ensure no concurrent
  Console changes: creating a Play edit invalidates existing open edits.
- The adapter can only prepare an **internal track draft**, with
  `changesNotSentForReview=true`. It refuses occupied internal track
  (preserve existing test release/draft), wrong version/digest, unexpected
  responses, and unauthorized identity. It never sets a completed or
  production rollout; owner uses Console to review/change/send for
  review/distribute. No actual API request has been made, so compatibility
  of the future account-specific draft route remains unverified.

References: [Publisher API access](https://developers.google.com/android-publisher/getting_started),
[Play edits](https://developers.google.com/android-publisher/edits/),
[track drafts](https://developers.google.com/android-publisher/tracks),
[GitHub deployment environments](https://docs.github.com/en/actions/reference/workflows-and-actions/deployments-and-environments),
[Google OIDC](https://docs.github.com/en/actions/how-tos/secure-your-work/security-harden-deployments/oidc-in-google-cloud-platform).

## Candidate listing copy (after physical qualification; not submitted)

**Title:** PocketRoar Wired

**Short description:** Stream with a USB camera to compatible RTMPS destinations on Android.

**Full description draft:**

PocketRoar Wired turns a compatible Android phone into a wired livestreaming
encoder. Connect a supported USB video camera, preview the source, enter
official RTMPS ingest credentials from your streaming platform, and choose
when to go live. Configure output quality and monitor device and network
conditions in a dedicated streaming interface.

The engineering build has short Sony A6700 to Android to Kick playback
evidence. Camera, cable/hub, power, phone USB support, network performance,
and service eligibility can affect available quality. A USB host-capable
phone, compatible UVC camera and official ingest credentials are required;
some phone/camera combinations need a suitable hub. No platform login
or rolling chat integration is promised. Other cameras/platforms and long
sessions must be individually qualified before advertising compatibility.
PocketRoar Wired is independent and not endorsed by camera or streaming
platform manufacturers.

**Store assets still needed:** production-labeled screenshots from qualified
device UI, app icon/feature graphic meeting Play specifications, public
support contact/URL, no credential-bearing recording. Don't assert 4K, zero
latency, DJI broadcast or TikTok LIVE support based on preview alone.

## Privacy policy draft — not published or certified

The source currently uses USB camera preview, microphone, Internet and
network status permissions. Camera/microphone media is encoded locally and
transmitted only when the user deliberately selects a destination and starts
broadcasting. The destination's privacy/retention rules apply; streaming to
a public channel can make audio/video public. The app opens platform
credential dashboards when requested. The title/category editor saves a
local draft; no automatic account linking is represented as live.

Opt-in saved destination URL/stream key use Android Keystore encryption on
the device; platform selection and local metadata draft are app-private
preferences. Forget removes the saved destination for that platform.
Clearing app data or uninstalling removes local app state; this does not
delete broadcaster account data or media already delivered to a third-party
platform. The current app source contains no developer analytics/cloud sync
integration and backup is disabled; inspect resolved third-party runtime code
and actual network traffic/logging before declaring Data Safety. A
rooted/compromised device cannot guarantee credential confidentiality.
Do not claim "no collection/sharing" until Play's treatment of user-initiated
stream transmission, local data, and all third-party libraries has been
reviewed and reflected truthfully in the form.

Before release: identify the real developer/contact, privacy request process,
effective date, exact data/retention/deletion/security practices, public
policy URL and in-app accessible link. The policy should describe actual
streaming destinations and any data transfer, not generic app-store prose.
