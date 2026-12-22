# Creator controls and platform metadata

## Kick: documented API, already present in the original PocketRoar

The official [Channels API](https://docs.kick.com/apis/channels#patch-channels) lists PATCH /public/v1/channels with OAuth user scope `channel:write`. The request can set `stream_title`, `category_id`, and up to ten `custom_tags`. Language and mature-content flags appear in read responses, not as writable inputs in this contract. Do not present them as writable until officially supported and verified.

The original PocketRoar's `KickPlatformAdapter.prepareSession` already validates the authorized broadcaster, patches title/category, obtains the stream destination and establishes scoped webhook subscriptions. The existing `KickWorkerClient` exchanges authorization code + PKCE verifier over HTTPS and relays chat via a broadcaster-scoped WebSocket; it never receives media or stream keys. Reuse this design, not the existing deployed session credentials or callback association. The existing production Worker recognizes the registered original app redirect and a different Android application ID. A dedicated OAuth client and exact HTTPS verified Android App Link for Wired are needed before implementing live account linking. Do not redirect the old app or embed the client secret.

## Implementation gates

1. Define a dedicated, isolated confidential exchange and verified callback, with configuration separate from the original PocketRoar. Use the provider's official PKCE and state checks with narrowly scoped `user:read`, `channel:read`, `channel:write`, `streamkey:read`, and optional `events:subscribe` only if chat is purposely enabled. Test cancellation, wrong redirect, expired/mismatched grant and revocation. No paste-a-token UI.
2. Load authenticated creator identity and fetch owned channel. A current connected broadcaster must match the destination; do not trust user-entered IDs as authority. Category picker uses documented Categories V2. Validate at least one supplied field; do not overwrite fields that weren't changed. Show local draft, explicit Apply, API acceptance and independent readback separately. If readback lags, state pending verification rather than retrying a write.
3. Obtain stream credentials only within the authorized owner connection; keep them out of UI logs and durable media state. Keep manual RTMPS as fallback. Title/category/tags and chat sidecars never touch the native capture/encoder threads.
4. Subscribe to official chat and stream-status webhooks only after permission. Verify signatures/public keys, bounded replay protection and channel-scoped relay. Keep at most a small rolling in-memory chat list; no automatic chat messages or moderation. Never make chat failure stop video.
5. Real-device authorization, metadata readback, independent watched live video, chat and stop/cleanup need separate proof. Current UI opens the platform's official dashboard for metadata and account setup; it does not claim an in-app remote change.

## TikTok LIVE

[TikTok LIVE Center](https://livecenter.tiktok.com/activity/obs_onboarding) provides eligible broadcasters a URL and key for OBS or another encoder and allows title, cover, topic and permissions to be selected there. This is independent of Login Kit and Content Posting API; those do not grant general LIVE metadata/key/chat access. A private debug-only TikTok external-encoder path accepts only secure RTMPS and a TikTok-owned hostname suffix, pending an actual eligible creator's server verification. The test uses the existing 720p landscape pipeline and an explicit public-broadcast confirmation; portrait, provider-specific codec/bitrate, account linking, title control and chat remain unqualified. If the account supplies only cleartext RTMP, do not downgrade TLS or infer eligibility: investigate officially supported secure ingest. No account scraping or hidden APIs.

## Public project packaging

The verified Kick replay is a short owner-controlled source for a demo: [1:34 test VOD for private release review](https://kick.com/jonngan/videos/01a29c82-26a8-7e32-b85a-3de7c120dbce). It may show a private room; do not use it as a public banner or embed until Jon reviews the exact clip. The VOD is not copied to Git. Use the link in the private release checklist and stage a clean, neutral clip with no private surroundings or credential exposure for public review. No raw recordings, account identifiers, stream keys, or test files in Git history. Publication remains owner-approved after functional release gates and native component license/source review.
