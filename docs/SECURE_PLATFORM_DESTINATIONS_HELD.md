# Secure destination profiles (held source candidate)

These profiles use the existing single RTMPS publisher, not a provider SDK,
account connection, multistreaming relay or newly qualified service. A local
preview or ingest packet does not prove public playback. This is not a release.

| Profile | Setup | Studio chat |
| --- | --- | --- |
| Kick | Use Creator Dashboard's secure URL and separate key. Existing host/path policy is unchanged. | Existing signed-out read-only public Kick dock. |
| YouTube | Live Control Room, lock icon on Stream URL; copy primary secure URL and separate key. Supports primary a.rtmps.youtube.com:443/live2 only. Backup URLs with queries are deliberately not implemented. | Provider dashboard/browser only. |
| Twitch | Creator Dashboard → Settings → Stream key, official secure ingest URL. Supports documented default ingest.global-contribute.live-video.net and regional .contribute.live-video.net /app templates, port 443. | Provider Stream Manager only. |
| TikTok LIVE | Debug-only experimental; the account must have external encoder access in LIVE Center. Existing conservative secure URL validation and explicit confirmation retained. No fresh eligibility inferred. | LIVE Center only. |
| Custom RTMPS | User-authorized secure server and separate key, existing policy unchanged. | None. |
| Private Wi-Fi lab | Owner engineering only, existing explicit private host gate. | None. |

Profile identity is the existing stable enum name, not spinner position or
hostname. Kick and Twitch share ingest host families: neither hostname
identifies a provider account. Credentials are separately authenticated AES-GCM
vault entries per mode, unchanged existing aliases; switching clears the
form before opening the selected profile. An invalid/not-loaded selection may
not save or publish. Dashboard links open only on an explicit user action.
No new credential collection, provider login, RTMP downgrade, automatic
publisher retry, cloud services or credential migration between modes.

The app sends H.264/AAC using its existing fixed session configuration.
Provider eligibility, actual supported portrait/landscape playback, TLS
handshake and receiver behavior on the actual hardware must still be verified
with authorized private tests before making compatibility claims. Existing
owner rear-camera fallback is still separately opt-in/held, not promoted by
this profile change. Existing owner beta scope (Kick, Custom, TikTok and lab)
is retained; the new named YouTube/Twitch profiles cannot enable rear-camera
fallback until separate provider and hardware review. Pump.fun has no verified public external-encoder/chat
contract in the reviewed official documents and is not offered.

Primary technical references reviewed 2026-12-28:
- Kick: https://help.kick.com/en/articles/14994318-obs-or-streamlabs-not-connecting-to-kick
- YouTube: https://support.google.com/youtube/answer/10364924
  and https://developers.google.com/youtube/data/live/guides/rtmps-ingestion
  (HTTPS/443 and user-supplied control-room URL); official OBS project's
  service manifest https://github.com/obsproject/obs-studio/blob/master/plugins/rtmp-services/data/services.json
  provides the primary template and distinct unsupported backup query.
- Twitch: https://dev.twitch.tv/docs/video-broadcast/reference/ingest/
  and https://help.twitch.tv/articles/en_US/Knowledge/twitch-stream-key-faq
- TikTok: https://livecenter.tiktok.com/activity/obs_onboarding
- Future chat requires separate provider integration: YouTube
  https://developers.google.com/youtube/data/reference/rest/v3/liveChatMessages/streamList
  and Twitch https://dev.twitch.tv/docs/chat/authenticating.
  No chat embedding with fabricated origins or unauthenticated scraping.

Regression coverage includes exact accepted/rejected endpoints, existing
profile-name restore despite reordered choices, experimental mode exclusion
from public offerings, same-host separate encrypted provider credentials and
actual Activity selector switching. Instrumentation APK compile is not a
device pass.
