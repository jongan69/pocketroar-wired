# Owner-operated GitHub-to-Play release orchestration

**Disabled now.** The repository remains an engineering alpha. Both
`docs/play-release-gate.json` and `docs/play-release-automation.json` are false.
The code below prepares the pipeline, not a Google account, signing key,
publication or payment. Nothing in this workflow can bypass Play identity,
policy, first-time publication or testing requirements.

## Normal routine after one-time setup

1. Update the app, tests, exact source/physical/license/security evidence,
   final app label and versionName/versionCode (monotonically increased).
   The **release gate** is the qualified candidate for owner testing, not
   proof that Google has approved first production publication.
   `play_console_test_eligibility` means the account can run the test
   track, not that the 14-day production-access prerequisite has already
   happened. Keep this false until actual Console test eligibility exists.
2. Owner reviews main and creates protected `vX.Y.Z` tag pointing to the
   exact reviewed commit. Tag push automatically runs **Qualify immutable
   Play release tag**: normal debug/host/native/security tests, actual
   portable API34/API36 qualification, and release test/lint/unsigned
   AAB/APK verification. Prints source SHA/version/tag, actual unsigned
   bundle SHA, package verification hash and CI run ID. No upload or
   credentials. Protect version tags against deletion/movement. Do not
   tag an unqualified lab version.
3. Owner-dispatch **Owner Play testing or update promotion**, operation
   `internal-draft`, mode `observe`, with exact tag/commit/version and
   confirmation `OBSERVE_INTERNAL_DRAFT_<versionCode>`. It returns only
   observed track versions/status and canonical expected target digest.
   Even this uses an API edit that is created/deleted, so confirm no
   concurrent Console/API/pending unrelated edits. No PUT/upload/commit.
4. Owner-dispatch **Prepare Google Play internal draft**, giving the reviewed
   tag/commit/version, observed digest, previous completed internal version
   (0 only when empty), exclusive Console confirmation and
   `PREPARE_INTERNAL_DRAFT_ONLY`. A no-secret preflight independently verifies
   the latest successful tag workflow from GitHub and exact source SHA.
   The protected environment requires human approval. It rebuilds/verifies
   the exact tagged source without secrets, signs only with existing owner
   upload key and verifies fingerprint. Not a claim bitwise equal to the tag
   CI artifact: protected build records its actual unsigned digest and signed
   SHA. The API validates the exact signed upload digest/version and prints
   a source/build provenance and target state receipt. The workflow will
   reuse an existing identical version/bundle or no-op for an exact existing
   draft, never overwrite a different bundle under the same version.
5. Owner-dispatch testing promotions for **internal-activate**, then
   **closed-promote**. Observe the requested target first, approve exact
   observed digest and former version, provide signed bundle SHA from draft
   receipt and `AUTHORIZE_INTERNAL_ACTIVATE_<code>` or
   `AUTHORIZE_CLOSED_PROMOTE_<code>`. This promotes the existing bundle;
   no re-upload, signing or repeated emulator build. The source release must
   really be PUBLISHED on its exact track (not merely an Edits status that
   says completed). Test target moves to completed only when owner approves.
   Use actual Console-configured closed testing track id; never guess
   internal/closed mapping. The provider documents internal default `qa`;
   some accounts/tools use `internal`. Choose exact verified id and list
   current track. `beta` is open testing, not closed.
6. First production launch and acceptance of legal/merchant/policy/production
   eligibility are **owner Console only**. New personal accounts subject to
   Google requirements must have actual 12 continuously opted-in testers
   for 14 days and approved production access. Do not treat automated
   emulators as testers. The owner reviews actual Play-generated APK/device
   compatibility, exact closed test candidate and first live release.
7. Subsequent production updates use a separate protected production
   environment/service account. After exact candidate closed test is
   PUBLISHED, actual candidate Play-generated APK runtime evidence and
   signed SHA are documented in `productionQualification`, and existing
   production fallback is a completed older version, the owner can approve
   **production-start** (500 basis points = 5%). For each observed healthy
   stage, update the exact candidate's `lastVerifiedRolloutBps` and actual
   `rolloutHealthEvidence`, observe live target state, then authorize
   **production-increase** 5→10→25→50%, then **production-complete** 50→100%.
   **production-halt** only halts that exact active staged version at its
   existing fraction, preserves fallback; it cannot automatically resume
   or roll back a completed app. No stage is triggered merely by elapsed
   time. An affected user already updated may retain their version.

For promotion workflow inputs, use `mode=observe` (no mutations to track;
create/delete edit) or `apply`; exact operation/tag/commit/version,
signed bundle SHA only for apply, previous version, expected and next
rollout basis points, observed target SHA, and affirmative owner-exclusive
flag. Confirmation is `OBSERVE_<OPERATION_UPPER_UNDERSCORES>_<CODE>` or
`AUTHORIZE_<OPERATION_UPPER_UNDERSCORES>_<CODE>`. Both GitHub environments
must be owner-controlled; no automated run on forks or PRs; no general
third-party publishing service.

The current release-gate readiness covers real candidate physical/security/
license/testing qualification. The separate automation bootstrap requires
actual initial upload/track configuration/testing access; production has
additional actual first-publication, closed-testing/production access,
merchant/policy and generated APK runtime checks. Do not flip gates on
synthetic receipts or a successful build. Unapproved candidate remains off.

## Play state, concurrency and provenance

The modern Publisher lifecycle endpoint reports actual
`PUBLISHED`, `IN_REVIEW`, `APPROVED_NOT_PUBLISHED`, draft/not-sent or rejection
states. The workflow verifies exact source availability, refuses unrelated
pending/in-review/unknown track states, and aborts ambiguous/complex multiple
APK or targeted-country releases. It then checks the existing
`edits.bundles.list` versionCode and exact signed SHA-256, obtains source/dest
track state, checks explicit expected digest (canonical documented defaults
and ordering only), validates exact desired response and keeps an old
completed fallback during staged production rollout. Idempotent same
published stage/draft no-op; nonmonotonic jumps and different bundle same
version hold. Actual availability still requires subsequent verification;
an edit commit is not a proof of publication or revenue.

All owner edit workflows share one GitHub concurrency group; no in-progress
cancellation; **no concurrent Console or other publisher client**. Creating
a Play edit can invalidate an existing one; commits may send other pending
changes for review. The owner-exclusive flag is a required genuine check, not
an automatic global lock. Both draft and promotion explicitly set
`changesInReviewBehavior=ERROR_IF_IN_REVIEW` to avoid the API's default of
cancelling an existing review. Draft uses `changesNotSentForReview=true` and
status draft; promotion uses `false` only after explicitly reviewed owner
authorization. Managed publishing may still require owner Console publish
after review. No automatic retry after ambiguous commit or network failure;
observe exact state/Console first. Never auto-cancel/review other changes.
Draft status is not a rollout. Do not run while unrelated changes are pending.

Official sources:
- [Publisher Edits and first publication limits](https://developers.google.com/android-publisher/edits/)
- [Owner API usage](https://developers.google.com/android-publisher/api_usage)
- [Track lifecycle list](https://developers.google.com/android-publisher/api-ref/rest/v3/applications.tracks.releases/list)
- [Current commit review-conflict parameter](https://developers.google.com/android-publisher/api-ref/rest/v3/edits/commit)
- [Track and staged rollout API](https://developers.google.com/android-publisher/tracks)
- [First release cannot use staged rollout](https://support.google.com/googleplay/android-developer/answer/6346149)
- [Bundle SHA verification](https://developers.google.com/android-publisher/api-ref/rest/v3/edits.bundles)
- [Concurrency warning](https://developers.google.com/android-publisher/concurrency-considerations)
- [Fastlane upload/promote docs](https://docs.fastlane.tools/actions/upload_to_play_store/). Fastlane is a valid wrapper; it has the same first Console upload requirement and does not itself prove candidate provenance. Existing small standard-library API client plus exact mocked tests avoids adding another Ruby/plugin/credential stack.

## One-time owner bootstrap — do not execute while account/identity pending

See [Google Play setup and privacy draft](GOOGLE_PLAY_RELEASE.md). The owner
must finish identity/device verification, one-time registration fee if
required, actual Console app creation/upload, legal consents, paid $9.99
merchant/pricing/tax setup, internal/closed tracks and real testers, Play App
Signing, Data Safety/privacy listing and first publication. No automated
workaround exists; these tasks are **not** performed by this repo. Do not
enable billing or pay a new charge for this checklist; if an account/project
requires a payment, stop and review. Do not create a second Play account.

For later owner-approved WIF setup, commands below are a **template only**.
Run as the correct project/account owner after confirming access and existing
project. Check resource existence first; if already present review settings
rather than recreating or overwriting. These commands enable APIs and create
IAM resources, so they should **not** be run automatically now. Do not create
long-lived service-account JSON keys. References: [Cloud WIF deployments](https://docs.cloud.google.com/iam/docs/workload-identity-federation-with-deployment-pipelines),
[GitHub Google OIDC](https://docs.github.com/en/actions/how-tos/secure-your-work/security-harden-deployments/oidc-in-google-cloud-platform),
[Publisher API access](https://developers.google.com/android-publisher/getting_started).

```bash
# Fill existing owner-controlled Google project ID; no project/billing creation.
PROJECT_ID='<existing-owner-project-id>'
PROJECT_NUMBER="$(gcloud projects describe "$PROJECT_ID" --format='value(projectNumber)')"
gcloud services enable iam.googleapis.com iamcredentials.googleapis.com sts.googleapis.com androidpublisher.googleapis.com --project="$PROJECT_ID"

# Separate pools so testing principals cannot impersonate production.
gcloud iam service-accounts create prw-play-testing --project="$PROJECT_ID" --display-name='PocketRoar Play testing only'
gcloud iam service-accounts create prw-play-production --project="$PROJECT_ID" --display-name='PocketRoar Play production only'
for POOL in prw-play-test prw-play-prod; do
  gcloud iam workload-identity-pools create "$POOL" --location=global --project="$PROJECT_ID" --display-name="$POOL"
done

# Stable repository/owner ids; enforce exact main ref, workflow and environment.
MAPPING='google.subject=assertion.sub,attribute.repository_id=assertion.repository_id,attribute.repository_owner_id=assertion.repository_owner_id'
BASE="assertion.repository_id == '1506638132' && assertion.repository_owner_id == '29899042' && assertion.ref == 'refs/heads/main'"
TEST_CONDITION="$BASE && ((assertion.sub == 'repo:jongan69/pocketroar-wired:environment:google-play-draft' && assertion.workflow_ref == 'jongan69/pocketroar-wired/.github/workflows/play-draft.yml@refs/heads/main') || (assertion.sub == 'repo:jongan69/pocketroar-wired:environment:google-play-testing' && assertion.workflow_ref == 'jongan69/pocketroar-wired/.github/workflows/play-promote.yml@refs/heads/main'))"
PROD_CONDITION="$BASE && assertion.sub == 'repo:jongan69/pocketroar-wired:environment:google-play-production' && assertion.workflow_ref == 'jongan69/pocketroar-wired/.github/workflows/play-promote.yml@refs/heads/main'"
gcloud iam workload-identity-pools providers create-oidc github --workload-identity-pool=prw-play-test --location=global --project="$PROJECT_ID" --issuer-uri=https://token.actions.githubusercontent.com --attribute-mapping="$MAPPING" --attribute-condition="$TEST_CONDITION" --display-name='GitHub test/draft'
gcloud iam workload-identity-pools providers create-oidc github --workload-identity-pool=prw-play-prod --location=global --project="$PROJECT_ID" --issuer-uri=https://token.actions.githubusercontent.com --attribute-mapping="$MAPPING" --attribute-condition="$PROD_CONDITION" --display-name='GitHub production'
gcloud iam service-accounts add-iam-policy-binding "prw-play-testing@$PROJECT_ID.iam.gserviceaccount.com" --project="$PROJECT_ID" --role=roles/iam.workloadIdentityUser --member="principalSet://iam.googleapis.com/projects/$PROJECT_NUMBER/locations/global/workloadIdentityPools/prw-play-test/attribute.repository_id/1506638132"
gcloud iam service-accounts add-iam-policy-binding "prw-play-production@$PROJECT_ID.iam.gserviceaccount.com" --project="$PROJECT_ID" --role=roles/iam.workloadIdentityUser --member="principalSet://iam.googleapis.com/projects/$PROJECT_NUMBER/locations/global/workloadIdentityPools/prw-play-prod/attribute.repository_id/1506638132"
```

In Play Console Users and permissions, explicitly grant the **testing**
service account only this app's necessary viewing and testing-track release
permissions; no production/financial/admin. Grant the **production**
account this app's necessary viewing and production release permission only
once owner first production and eligibility are verified. Permission names
may change, so verify exact Console UI without granting broad access.
No account-wide admin, financial, order, pricing or user permissions required.
Separate service accounts and pools enforce scope in addition to GitHub
environment approval.

Configure GitHub environments `google-play-draft` and
`google-play-testing` pointing to test pool/service-account address, and
`google-play-production` pointing to prod pool/service-account address:

- `PLAY_WORKLOAD_IDENTITY_PROVIDER` =
  `projects/<number>/locations/global/workloadIdentityPools/<test-or-prod-pool>/providers/github`
- `PLAY_SERVICE_ACCOUNT` = correct narrow service account email.
- Required reviewers/owner protection, main-only, no bypass; prevent
  self-review if appropriate and possible. Only owner enables per-environment
  `PLAY_DRAFT_UPLOAD_ENABLED` or `PLAY_PROMOTION_ENABLED` when truly ready.
- Existing protected draft key/alias/fingerprint variables and secrets in
  the first checklist, never in test/promotion environments.
- Only short-lived OIDC access tokens, no static service account JSON,
  no key generation/export by these workflows.

## Store listing updates later

The initial listing, privacy, country/pricing and policy/app-content
declarations remain Console owner steps. After first publication, official
[Edits.listings](https://developers.google.com/android-publisher/api-ref/rest/v3/edits.listings)
and [Edits.images](https://developers.google.com/android-publisher/api-ref/rest/v3/edits.images)
can help automate approved text/assets in a separate protected owner workflow
with independent diff, explicit review and no changes concurrent with
releases. Do not infer that app pricing, account identity, merchant,
Data Safety, legal consents or third-party policy acceptance are automatable
by those listing APIs. Do not combine marketing metadata changes with a
release transaction; exact approved local assets are not automatically
published. This change contains no actual listing asset or upload.
