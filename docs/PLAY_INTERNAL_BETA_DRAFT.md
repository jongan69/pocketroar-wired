# Next internal beta draft, without activation

The first owner-only internal release (v2, `0.1.0-internal`) is already
active; it was uploaded manually in Play Console on 2026-12-23.
Nothing here activates another release. The separate
`play-internal-beta-automation.json` and protected GitHub flags are
**off by default**. Observation has its own source policy and protected
flag independent of the disabled draft lane. Existing stable-tag and production gates are unchanged.

## One-time owner setup (not performed by this code)

After separate owner authorization:

1. Confirm that the existing owner-held upload key's public certificate
   matches the documented exact initial upload certificate and the
   Console readback. Do not generate a replacement or request the
   Google-managed app-signing key. Keep the original and encrypted backup
   under owner custody.
2. Use a dedicated Google Cloud service account and GitHub Actions
   [Workload Identity Federation](https://docs.cloud.google.com/iam/docs/workload-identity-federation-with-deployment-pipelines),
   not a service-account JSON key. Enable the Android Publisher API and
   the minimal federation/credential APIs in the selected owner project.
   Grant the service account only this app's read information and
   Release apps to testing tracks permissions in Play Console;
   no production, financial, account admin or other app privileges.
   Google may permit multiple testing tracks under that single app
   permission; this workflow and code limit it explicitly to internal.
   Restrict federation to immutable repo ID 1506638132, owner ID
   29899042, ref `refs/heads/main`, workflow ref
   `jongan69/pocketroar-wired/.github/workflows/play-internal-beta-draft.yml@refs/heads/main`
   and protected environment `google-play-internal-beta-draft`.
   Use a 600-second Android Publisher access token, no long-lived JSON.
3. Configure the exact protected GitHub environment
   `google-play-internal-beta-draft` for main only, required owner-approved
   review (and independent trusted reviewer if self-review prevention is
   required). Never use a repository-wide secret. Only after explicit
   authorization store the existing encrypted upload key as
   `PLAY_UPLOAD_KEYSTORE_B64`, its passwords as
   `PLAY_UPLOAD_STORE_PASSWORD` and `PLAY_UPLOAD_KEY_PASSWORD`.
   Set public/nonsecret metadata variables `PLAY_UPLOAD_KEY_ALIAS` and
   `PLAY_UPLOAD_CERT_SHA256`, and `PLAY_WORKLOAD_IDENTITY_PROVIDER`,
   `PLAY_SERVICE_ACCOUNT`. The public cert is separately pinned in source.
   No credentials should appear in source, artifact or log.
4. Review actual scope evidence. For readback, enable only
   `observationEnabled` and protected `PLAY_INTERNAL_BETA_OBSERVE_ENABLED`.
   Keep draft `enabled` and `PLAY_INTERNAL_BETA_DRAFT_ENABLED` false until
   a separately reviewed next beta is ready. Neither mark production ready.

## Exact candidate cycle

1. Update app version to a new code (at least 3 and greater than
   every existing bundle/APK) and an explicit `X.Y.Z-internal` version.
   Review the exact current main source. The existing unsigned internal
   candidate workflow now derives these values from source rather than
   hardcoding the first version 2; it still cannot sign/distribute.
   Record the exact reviewed unsigned AAB SHA256 printed by the successful
   qualification. Do not assume rebuild bytes; the draft lane independently
   compares its freshly built exact bytes against that required hash.
2. Run **Prepare next owner-approved internal beta draft (no activation)**
   with operation `observe`, exact current main commit, confirmation
   `OBSERVE_INTERNAL_BETA_ONLY`, and no pending Console edits. This obtains
   the previous active internal version, previous AAB SHA256, canonical
   track-state digest and highest observed uploaded artifact code.
   It opens and discards an uncommitted edit to read state; no upload,
   commit, release or signing. If a draft/review is already pending,
   reconcile in Console rather than replace it.
3. Run the same workflow with operation `draft`, explicit confirmation
   `PREPARE_NEXT_INTERNAL_BETA_DRAFT_ONLY`, exact current commit/version,
   observed previous version and bundle SHA, track digest and reviewed
   unsigned AAB SHA, and exclusive Console use. All preflight checks precede
   protected credentials. Real fast and portable Android gates and fresh
   unsigned package verification must pass. Signing uses the existing owner
   upload key and verifies the strict signature/certificate, exact manifest
   and identical unsigned payload entries; the provider call is guarded by
   the precise candidate, version monotonicity and observed internal state.
4. The only mutation this adapter can request is to preserve the active
   completed internal version and prepare one new **draft**, validate and
   commit it with `changesNotSentForReview=true`. It cannot promote,
   activate, touch closed/production tracks or reuse v2. A pending/ambiguous
   edit must be inspected manually, never automatically retried.
   Inspect the draft in Console before taking any separately authorized
   activation/review action. No artifact is publicly uploaded or retained
   by GitHub; signed bundle/key temporary files are cleaned.

The fixture tests exercise the actual preflight, observation, draft
transaction, monotonicity, payload and endpoint guard with mock provider
responses only. They are **not** proof of credentials or a live API call.
The first owner-only v2 release stays unchanged.
