# Spike: TikTok LIVE via authorized external encoder

**Dec. 22, 2026 · Research and private debug-only RTMPS target · No TikTok live session verified or automatically authorized.**

## What is known

1. TikTok's official [LIVE Center OBS onboarding](https://livecenter.tiktok.com/activity/obs_onboarding) tells eligible creators to copy a LIVE server URL and stream key into OBS **or other streaming software**. This is the plausible fit for a direct phone encoder. Verify the exact creator account actually has the external encoder option; ordinary LIVE eligibility does not prove it.
2. [TikTok Login Kit](https://developers.tiktok.com/docs/en/login-kit-overview) is identity and scope authorization, not a stream-key grant. The [Content Posting API](https://developers.tiktok.com/docs/en/content-posting-api-overview) uploads/publishes media files or drafts; it does not start a LIVE. No reviewed public TikTok developer API exposes the desired general-purpose mobile LIVE key and in-app chat path for this project.
3. The first integration is a debug-only user-entered official LIVE server and key with the server's observed scheme, codec, bitrate, and orientation requirements. Current app intentionally accepts secure RTMPS for public targets. If the authorized TikTok account only exposes plain RTMP, do not silently downgrade. Research provider-supported secure transport before adding the target.

## Steps and stop conditions

- Get the Kick camera workflow approved and working before opening the TikTok lane.
- Inspect only the exact owner-approved TikTok account's LIVE Center or request an official LIVE integration. Never extract keys from hidden endpoints or browser storage, never accept live permissions or send an actual test without the owner's exact destination approval.
- Check whether LIVE Center offers a real preview that does not expose the feed to viewers, and how to explicitly start/end. No assumption of private preview.
- Route a neutral title slate and permitted audio from the test rig to the exact approved ingest. Record a provider receipt and independent playback if approved. Measure bitrate and A/V sync; test upright 9:16 separately rather than reusing landscape or cropping without a preview.
- Tell the creator in plain language whether the output is just preview, ingest connected, or public. Keep keys in memory, avoid personal test material, and stop if permissions or playback cannot be verified.
- Rolling chat remains out of scope unless TikTok grants an official API with suitable scopes and read permissions. No unofficial gateways, polling hidden endpoints, or public enablement on research alone.

A private lab build now exposes a TikTok target with an official LIVE Center link and explicit public-broadcast prompt. It accepts only secure RTMPS to a TikTok domain, and keeps credentials separate. These hostname-family checks are conservative and not proof that TikTok has issued an eligible URL. Further secure domain variants require provider evidence. No TikTok public broadcast has occurred. Release builds hide the experimental target.

## Eligibility limitation and related research

TikTok controls external encoder access per account. A creator may have LIVE access and excellent account standing without a LIVE server URL/key. PocketRoar cannot create eligibility or issue TikTok stream keys. Use the official LIVE Center with an eligible account; if the external encoder option is missing, use an officially supported creator workflow or request access through TikTok.

Related third-party project: [Loukious/TikTokStreamKeyGenerator](https://github.com/Loukious/TikTokStreamKeyGenerator). It is independent, relies on unofficial authentication/signing paths, and is not integrated, endorsed, or qualified by PocketRoar. No setup guidance or account-session transfer is supported. No TikTok broadcasting claim is made.
