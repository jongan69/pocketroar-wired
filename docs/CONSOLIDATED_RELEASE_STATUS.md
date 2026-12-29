# Consolidated source: engineering status, not a release

This branch combines the prior feature ancestry with the current public main
`8a7fce4`, keeping its private receiver capture binding and teardown test
workflow. It also includes the reviewed product overview source, not a
published page. No app package, Play version, signing key, tag, deployment or
new provider test is produced by this consolidation.

## Exact predecessor evidence

| Source | What was verified | Still held |
| --- | --- | --- |
| [77f827e](https://github.com/jongan69/pocketroar-wired/tree/77f827ef484b5f399e97fa79374ef1943f38472a) | 154 local unit tests; owner-debug ARM APK installed and hash/signer checked on Moto. Earlier owner Sony→Pocket swap and Action6 preview reported. | Current exact hardware stream, USB audio restoration, background/endurance and platform playback; no public APK |
| [302ea7f](https://github.com/jongan69/pocketroar-wired/tree/302ea7f0dc7ad20d4f51f06b3811bf1811f5c89d) | 155 local unit tests; release lint zero errors, 28 warnings; unsigned default release verified optional source/permissions/backup/16KB | Exact physical candidate and Play approval |
| [a05c74a](https://github.com/jongan69/pocketroar-wired/tree/a05c74a989a7b50562486cc7201c71f0c971b47a) | Three byte-identical held all-ABI native builds, descriptor/probe and sanitizer parser tests; 155 release tests; full unsigned package native/manifest/notice alignment verification, default native nonregression | Exact new native hardware/decode and 16KB runtime; held AAR cannot qualify distribution |
| [274b4a7](https://github.com/jongan69/pocketroar-wired/tree/274b4a712a2c360254eeb7f68efb1b0019309bb2) | Four actual marker-rebuilt LGPL objects preserve 91 exact exports each; both wrapped consumers unchanged; 155 release tests, actual unsigned fixture APK/AAB verified with 20 native and 20 legal files | Recipient JNI load on appropriate disposable runtime, legal review; fixture is never distributor package |

The original default AAR is SHA-256
`4f12863b00c3410c766e22bcd98d6cf38c145998aff8d43a7cab1f05d0d162d9`.
The optional held all-ABI AAR is SHA-256
`11f420a729327c2e8a4f3472a29e45433730a85c4187eeeb689eb85f2d114c21`.
Neither is the previously installed owner-debug ARM artifact.
The committed release gate remains false and version 2 is an older internal
identity, not authorization to reuse a versionCode.

## Minimum next private hardware workflow

On authorized, idle equipment and a private receiver with independent capture:
1. Qualify the exact unsigned-candidate equivalent on a disposable development
   session with appropriate test signing and real USB/phone input, not on the
   existing owner device without coordination. Test the native recipient marker
   fixture separately on matching-ABI/16KB runtime, including JNI load.
2. Begin with camera preview and physical USB stream: Sony/Moto known baseline,
   then actual DJI Pocket and Action UVC input using advertised supported
   modes. Confirm negotiated mode, real frame, orientation and receiver decode.
3. In the explicitly gated continuity build, disconnect/power-cycle camera,
   swap differing cameras and return. Verify slate, same receiver/encoder
   session, no stale frames, actual microphone path and intelligible audio;
   optional phone fallback only with fresh explicit consent.
4. On a controlled link, test Home/lock, Stop notification, resume, physical
   phone source, ordinary adaptive bitrate opt-in, audio/video continuity,
   30/90-minute thermal/endurance and no unexpected capture restart.
5. Record exact source and AAR/package hashes, ABI/page size, private receiver
   capture and test results. Separate sender from viewer evidence. Close
   native license/relink, privacy, provider and Play account-specific gates
   before selecting any distribution package. No public-ready claim until
   all applicable gates pass.

See [paid launch path](LAUNCH_PATH_REVIEW.md) and [release gates](RELEASE_GATES.md).

### Chat-dock load recovery (source candidate)

The signed-out dock is deliberately noninteractive: touch consumption prevents
login, composer and link navigation; this is not scroll or chat-posting
qualification. The existing visible-only workspace reserves its preview
geometry while streaming and tears the dock down on Stop/background without
owning the publisher. A genuine main-document transport failure previously
left chat unavailable indefinitely until manual Reload. The candidate retries
only transient DNS/connection/I/O/timeout or HTTP408/5xx failures, after 3s
and 10s, with at most two retries per visible channel/reload session. It
cancels queued timers when hidden, channel changed or the dock disposed,
rejects stale WebView callbacks, and explicitly does not retry access,
authentication, TLS, rate limits or blocked navigation. Loading a document
never proves message delivery. A silent WebSocket interruption, provider
consent page or real channel scroll/read responsiveness cannot be established
from these callbacks and remain physical/provider qualification. No page
scraping, fake message freshness, extra dependencies or changes to
camera/stream/session lifecycle are introduced.

### Sender video freshness (source candidate)

The green SENDING badge previously latched after the first local sent-video
counter increase and stayed green even when no new video packets appeared
for up to the existing seven-second stop watchdog. The badge now uses the
same monotonic last-video-progress evidence already observed by that
watchdog: prior video is green only while its local progress is under three
seconds old. After that the amber NO RECENT VIDEO badge takes priority,
including while the camera reconnects or presents an optional fallback.
A later fresh counter increase restores ordinary status, subject to the
existing source/network warnings. Startup remains an amber ingest-ready
state. This is local sender evidence, not remote playback, and no stream
restart, watchdog threshold, ABR, camera or encoder behavior is changed.
Actual physical receiver and stall/recovery behavior remain unverified.
