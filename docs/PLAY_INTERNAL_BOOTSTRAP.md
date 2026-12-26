# Internal-only Play engineering candidate

The app is a paid listing with the intended price unchanged, but Google does
not charge enrolled internal testers for installing paid apps. Internal
testing is not production, open testing, or the closed-test eligibility
requirement. No internal tester or account state is assumed from a build.

## What CI can do now

- The nondebuggable candidate uses package com.pocketroar.wired, exact
  PocketRoar Wired label, versionCode 2, versionName 0.1.0-internal.
  Verify that versionCode 2 has never been used in the actual Console before
  signing/uploading; do not overwrite or reuse a previously uploaded code.
- Run **Qualify internal test candidate (unsigned only)** on reviewed main.
  It calls the existing actual Android portable API34/36 and host tests,
  plus release unit/lint/strict locked dependency/unsigned AAB+APK checks.
  A PR run validates the merge candidate, not a claim that main already
  contains that commit. After merge, dispatch explicitly on exact main.
- Its JSON receipt binds the actual unsigned AAB SHA, package checks, exact
  source commit and GitHub run. It records **no signing or distribution
  authorization and no production readiness**. The actual folder is
  ephemeral. No release binary, key, API token or upload artifact is
  distributed from this public repository. No production tag is created.
- The production gate still requires all existing explicit evidence, and
  accepts only a numeric three-component version name (no -internal or
  -lab suffix). The owner-operated post-bootstrap API workflows and
  production gate are not modified by this candidate lane. A future
  production candidate must have a distinct, monotonically higher code.

## Distribution preconditions (including internal, not just production)

Keep the build unsigned until the owner reviews the exact candidate and
known field limitations; verifies current device/account eligibility,
testers and upload certificate ownership; resolves the binary supply-chain
obligations; and reviews app privacy/real Data Safety declarations.
Internal testers can discover real failures, so production-only physical
confidence must not be falsely asserted. However internal distribution
does not remove third-party license or privacy obligations. Verify the
resolved release runtime dependencies (including AndroidX and RootEncoder
transitives), packaged original notices, exact public corresponding source
and modifications for the pinned UVCAndroid and libusb LGPL 2.1 component,
and a tested effective recipient rebuild/replacement/relink path consistent
with the license. Archive exact source revisions/build inputs and provide
the applicable license notices to recipients. Existing source and notices:
[Third-party notices](../THIRD_PARTY_NOTICES.md); the current license gate
explicitly remains **unresolved**. A passing CI package/ELF check is not
legal signoff; do not treat private testing as an exemption.

## One-time Console handoff

1. Jon reviews the existing owner-controlled paid app record and confirms no
   previously consumed versionCode. Use the existing account, no second
   account or fee.
2. Before first upload, establish/confirm the dedicated owner upload key,
   backed up privately, with the exact SHA-256 certificate fingerprint.
   The owner must choose the Google Play App Signing option in Console.
   A legitimate signing step uses the owner upload key (never Google's
   app-signing key, test/debug cert, shared real credentials or a generated
   throwaway release key). If no key exists, owner must authorize a dedicated
   key setup and private backup. Do not create or export a key merely from
   CI. Review exact candidate and licensing/privacy first, then rebuild,
   verify and sign locally from the pinned main commit without uploading
   signing material or signed output to public GitHub Actions artifacts.
3. **First upload must happen in Play Console**: Google officially says
   Edits API is available only once an app has at least one actual package
   uploaded. Go to Test and release > Testing > Internal testing, create
   a release, configure Play App Signing as prompted; stage the exact
   verified signed AAB. Owner reviews and controls any submission and
   actual rollout. Console acceptance, tester opt-in and real installed
   package are separate observations, not assumed. Do not distribute
   via internal app sharing to bypass these normal requirements.
4. Configure only the actual intended internal tester list, invite
   explicitly approved testers, record feedback and exact Play-generated
   package/runtime evidence. No unapproved public rollout or paid test.

## GitHub-only operation after bootstrap

The [owner-operated orchestration](GOOGLE_PLAY_ORCHESTRATION.md) is already
implemented for ordinary future reviewed versions, remains disabled today,
and has mock coverage for exact internal draft/activation, closed testing
and scoped production update. It requires genuine bootstrap evidence,
a protected owner-approved immutable non-prerelease tag and all strict
release evidence; it cannot consume this unsigned-internal receipt.
For future CI updates, set up Google-owned short-lived Workload Identity
Federation from this precise repository, main/ref/workflow/environment,
with narrow app-specific internal testing permissions on a dedicated
service account, and a separate protected signing environment with
existing upload certificate. No static JSON service key, no broad account
admin, no pricing or production scope. Once first actual upload succeeds,
owner can observe exact track state and enable the existing post-bootstrap
tested workflow under its documented owner gate; no new automation grant
or setup was performed by this candidate. If engineering-incomplete
internal updates are needed later, explicitly review a separate
protected internal-only signing/promotion lane; do not relax the existing
production gate or reuse unsigned qualification as authority.

Official primary sources: [Edits first-upload restriction](https://developers.google.com/android-publisher/edits/),
[Android app signing and upload keys](https://developer.android.com/studio/publish/app-signing),
[Internal, closed and open testing](https://support.google.com/googleplay/android-developer/answer/9845334),
[Release preparation](https://support.google.com/googleplay/android-developer/answer/9859348),
[New personal account closed-test eligibility](https://support.google.com/googleplay/android-developer/answer/14151465),
[Publisher API onboarding](https://developers.google.com/android-publisher/getting_started),
[WIF for deployment pipelines](https://docs.cloud.google.com/iam/docs/workload-identity-federation-with-deployment-pipelines).
