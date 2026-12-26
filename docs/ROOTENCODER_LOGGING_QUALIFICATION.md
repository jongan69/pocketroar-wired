# RootEncoder RTMP credential-log qualification

The prior vulnerable baseline app's Gradle lock verified RTMP AAR **2.8.2** SHA-256
`944dcb5ec31d10783f996cc80e671114a656eb27f77aa70d0e9fe799935ebed5`.
The independently fetched public JitPack AAR matched that exact hash. The
upstream tag source archive is SHA-256
`c7816ce514221a8e8b2d9bf608e39515b331d88508f47daf43e74a53248d212d`.
No actual user's credential, historical device log or public stream was read.

## Material source findings

- [CommandsManagerImp.kt:74–174](https://github.com/pedroSG94/RootEncoder/blob/2.8.2/rtmp/src/main/java/com/pedro/rtmp/rtmp/CommandsManagerImp.kt#L74-L174)
  logs outgoing `connect`, `releaseStream`, `FCPublish`, `publish`,
  metadata and close commands unconditionally. The three stream commands
  carry `AmfString(streamName)`, which is the ingest key in Wired's
  endpoint. [Command.toString](https://github.com/pedroSG94/RootEncoder/blob/2.8.2/rtmp/src/main/java/com/pedro/rtmp/rtmp/message/Command.kt#L91-L93)
  prints the entire data list and [AmfString.toString](https://github.com/pedroSG94/RootEncoder/blob/2.8.2/rtmp/src/main/java/com/pedro/rtmp/amf/AmfString.kt)
  prints the literal string. Thus successful connection preparation can
  expose the stream key, not merely an unusual failure. Connect also
  embeds app, tcUrl, authentication query and custom AMF fields.
- [CommandsManager.kt:136–142](https://github.com/pedroSG94/RootEncoder/blob/2.8.2/rtmp/src/main/java/com/pedro/rtmp/rtmp/CommandsManager.kt#L136-L142)
  logs complete incoming messages; parsed server error descriptions and
  challenges can be arbitrary strings, including credential echoes.
- [RtmpClient.kt:504](https://github.com/pedroSG94/RootEncoder/blob/2.8.2/rtmp/src/main/java/com/pedro/rtmp/rtmp/RtmpClient.kt#L504)
  unconditionally prints server error descriptions, in addition to raw
  Throwable logs and unrecognized server-controlled status/command text.
  Its [setLogs](https://github.com/pedroSG94/RootEncoder/blob/2.8.2/rtmp/src/main/java/com/pedro/rtmp/rtmp/RtmpClient.kt#L653-L655)
  only controls sender logging, not command or client logs. Wired already
  calls setLogs(false) but this does not address these paths.
- RTMP sender error Throwable and tunneled URL/exception logs are also
  unchecked. The latter transport is not allowed by Wired's Play policy;
  sanitize it in the generic upstream candidate anyway. A common sender
  stats-callback Throwable is similarly reduced to a fixed error event.

These are local Android Log calls, not a finding of remote credential
upload. App source does not upload logs; logcat access varies with OS,
developer/ADB access, privileged components and rooted/compromised devices.
Do not collect raw production logcat. If a formerly used provider key may
have been exposed to someone with device/log access, the owner should
consider rotating it in the official platform dashboard; do not inspect
or rotate credentials automatically.

## Actual locked Android dependency probe

`RootEncoderLoggingDeviceProbe` uses a real `RtmpClient` from the app's
locked dependency, with setLogs(false), no retries and a fresh random
disposable stream-name and custom connect field. It uses only an in-process
IPv4 loopback server and bounded RTMP handshake/AMF0 messages. The server
receives connect/releaseStream/FCPublish/createStream/publish, sends a
disposable error description, and explicitly refuses publish. No camera,
microphone, actual media, public platform or user credential is used. Read
only the disposable process's logcat in memory. The probe asserts exact
known baseline behavior and reports counts only; recognizing the
vulnerability is **not** a security pass.

`requireNoLeaks()` reuses the same receiver and process-scoped logs and
requires zero matching sentinel values across all observed process log
lines, not merely the original log tags. Candidate must also retain real
wire fields and rejection behavior, so simply dropping credentials or
silencing the sender cannot falsely pass. Extend the future candidate
qualification with successful private receiver tests (metadata, video and
audio) and malformed server status/auth/error and TLS rejection cases.
This small probe does not prove operating-system log retention or remote
exfiltration. The portable characterization is not permission to set
`runtime_privacy_and_data_safety.passed` true.

## Qualified log-only source patch and exact dependency selection

[Patch](patches/rootencoder-2.8.2-redact-rtmp-logs.patch) changes only
20 Android Log calls in six exact upstream files. Replace object/description/
URL/Throwable logging with fixed event names or a safe message-type enum;
preserve command serialization, authentication handling, TLS, reconnect,
queues, callbacks and diagnostic packet counts. Raw callback arguments are
still part of the SDK contract; Wired's callbacks ignore endpoint and raw
error descriptions. Never log them in consuming code. This patch is not a
claim about every library or every transport.

```sh
# Acquire the published upstream archive separately and check SHA-256.
python3 tools/check_rootencoder_logging_candidate.py /path/to/rootencoder-2.8.2.tar.gz
```

The checker extracts only exact regular source files, validates each
preimage hash, checks that all additions/deletions are Log statements only,
applies the patch with no fuzz, and validates each postimage hash. This is
source-candidate evidence; the separate candidate CI compiles and tests the exact patched modules. The app source now routes those two exact qualified dependencies through a local Maven repository, not the vulnerable original. Release activation remains separate and unapproved.

Independent CI has completed the exact compile, clean reproducibility, strict emulator, and private RTMPS/TLS negative gates below. Remaining release gates include physical camera/receiver and field reliability. Before any future replacement: compile the patched exact upstream SDK with a pinned
toolchain/dependency graph (both affected RTMP and common modules); verify
patch provenance/checksums and license notices; build Android APK/AAB with
candidate, run strict `requireNoLeaks()` on API34/API36, private RTMPS/TLS
negative tests, actual private receiver decode/quality/stop and recovery,
and physical camera/receiver tests. Keep the production release blocked
until the exact integrated candidate meets these requirements. No untested
binary swap and no public stream as a qualification shortcut.

## Exact qualified receiver and source-pinned shipping selection

Candidate CI [run 51301236051](https://github.com/jongan69/pocketroar-wired/actions/runs/51301236051),
head `a83bb3599df760ac16018e15ca872d2497569eea`, independently rebuilt
the same exact AAR hashes as run 51291644761, and repeated a clean build
with byte equality. The app used the exact two candidates and strict
zero-sentinel probe, not a replica. Actual private RTMPS TLS1.3 stream
reached a host-only FFmpeg receiver, synthetic 720p30 H.264 and generated
silent 48 kHz stereo AAC; complete decode and declared continuity gates
passed. API34 received 240 video/375 audio packets, 29.999/46.873 pps,
max gaps .038/.022 s. API36 received 221/375, 27.572/46.873 pps, max
gaps .189/.022 s. Both received approximately 7.97–7.98 s. Both rejected
a trusted wrong-host certificate and an untrusted certificate before
application data, and no successful/failed session sentinel leaked into
the process-local logs.

[Vendor provenance](../third_party/rootencoder/PROVENANCE.json) binds
the source patch, binary/module digests, and exact CI run and artifact
from which the two Apache-licensed patched modules were retrieved.
Only these two modules use the exclusive local repository in app
settings; other dependencies have their unchanged strict verification
metadata. Candidate CI checks the clean rebuild byte-for-byte against
the selected vendored AARs and derived module graph. Ordinary portable
tests now run strict zero-sentinel qualification on the actual selected
dependency, not known-vulnerable baseline characterization. No public
stream, real credentials, physical camera/microphone, actual Play upload
or production-release readiness has been established by this proof.
