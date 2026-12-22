# Private synthetic SRT lab

This checks whether the pinned RootEncoder 2.8.2 caller can send synthetic 720p30
H.264 and 48 kHz stereo AAC silence over SRT/MPEG-TS to a private listener. No new
app dependency, UI, public destinations, credentials, camera or microphone. The
instrumentation fixture is opt-in. A non-exported developer screen is also
available only in an explicitly enabled debug build. The screen and its controller
are absent from release builds. Production RTMP/RTMPS is unchanged.

[RootEncoder's pinned SrtStream][root-stream] and [SrtClient][root-client] provide
the existing encoder and SRT caller. [Haivision SRT][srt] is the transport;
[BELABOX srtla][srtla] is a separate link aggregation protocol/proxy, not a
property of an SRT stream. BELABOX labels its public receiver component unsupported for production.
This spike does not import srtla or qualify bonding,
mobile failover, loss recovery, long sessions, glass-to-glass latency, physical
sources, or publisher-platform interoperability.

## Optional developer screen

Build locally with `-PwiredSrtDebug=true` together with the usual debug lab
setting. In Studio → Setup, open **Private SRT · synthetic only** while the
other source is stopped. Enter the local listener IPv4 address, then tap
**Start SRT test**. The screen does not save the address, accepts no credentials,
and marks the session as sending only after the transport has written video.
Stop ends the local session. Leaving the screen or changing Wi-Fi stops it with
no automatic restart. The synthetic send window is capped at 60 seconds.
The screen uses a Wi-Fi/default-route guard, not a forced per-socket interface
binding: this experiment is for an isolated test LAN, not a security boundary
or a multipath transport.

To qualify the actual Studio entry and its Start/Stop controls, run the commands
below using the opt-in debug and instrumentation APKs. Replace the device test
class argument with:

```sh
-e class com.pocketroar.wired.SrtLabEntryDeviceTest
```

Its argument-free UI test checks that an ordinary build hides the entry, and that
an opt-in build rejects a public address without opening a connection. The live
synthetic Start/Stop test additionally requires `lab_srt_host` and a listener.

## Run the isolated Wi-Fi exercise

Use a dedicated lab LAN, configure the Mac firewall to allow UDP 19000 only
from the phone on that LAN, and give the Mac and Android device addresses on the
same network. Set `LAB_IP` to the Mac's literal RFC1918 Wi-Fi IPv4 address before
the commands below. The instrumentation input accepts only an IPv4 RFC1918 or
loopback literal and always uses port 19000. The caller supplies the fixed, non-secret
stream ID `pocketroar-lab`: the pinned library rejects an empty path or missing
stream ID before opening UDP. The plain listener needs no matching ID rule.
Loopback means *the phone itself*,
not the Mac. Do not use `adb reverse` for this test: the transport is UDP.

Build the debug APK and test APK with `:app:assembleDebug
:app:assembleDebugAndroidTest` and select the test phone via `ANDROID_SERIAL`.
Use an FFmpeg build with libsrt support ([protocol options][ffmpeg]). From the
repository root:

```sh
ffmpeg -hide_banner -protocols | grep -w srt
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
```

Start the receiver first in a separate terminal. Capture without re-encoding,
never expose the listener on an internet-facing interface, and leave it active
until the instrumentation test finishes. Stop with `q` if it stays open; a
disconnect I/O message when the caller ends is not the decode verdict.

```sh
: "${LAB_IP:?set LAB_IP to the Mac Wi-Fi IPv4 address}"
CAPTURE="$(mktemp -d)/synthetic-srt.ts"
printf 'Capture: %s\n' "$CAPTURE"
ffmpeg -hide_banner -n -f mpegts \
  -i "srt://${LAB_IP}:19000?mode=listener&transtype=live&latency=200000&listen_timeout=20000000" \
  -map 0:v:0 -map 0:a:0 -c copy -f mpegts "$CAPTURE"
```

Then run the caller from the second terminal, with the same `LAB_IP`:

```sh
: "${LAB_IP:?set LAB_IP to the Mac Wi-Fi IPv4 address}"
adb shell am instrument -w \
  -e class com.pocketroar.wired.SrtLabDeviceTest \
  -e lab_srt_host "$LAB_IP" \
  com.pocketroar.wired.test/androidx.test.runner.AndroidJUnitRunner
```

An Android test pass confirms callback success, a painted frame, and a caller
that stayed connected for the smoke window. The caller observes a sent silent
audio frame before requesting an IDR and admitting any synthetic video. This
ensures the sender has started, but the capture must still prove clean startup. No lab host argument skips the test
so default device suites cannot accidentally publish. Failure output reports
whether the SRT handshake had completed, plus a bounded diagnostic category;
it does not print the raw callback message or the endpoint.

With Haivision's `srt-live-transmit` on the receiver, this is an alternative to
FFmpeg's listener (`latency` is milliseconds in this tool):

```sh
srt-live-transmit -a:no -t:30 "srt://${LAB_IP}:19000?mode=listener&latency=200" file://con >"$CAPTURE"
```

## Check the capture separately

Use the `CAPTURE` path printed by the first terminal. These checks require both
coded tracks, more than 200 packets per track, and strictly increasing per-track
decode timestamps. Decode both tracks with errors treated as fatal. Inspect a
frame to confirm the lab pattern, then compare the first audio/video timestamps
and note any startup offset (this spike sets no production threshold).

```sh
ffprobe -v error -show_streams -show_packets \
  -show_entries stream=index,codec_type,codec_name,width,height,sample_rate,channels:packet=stream_index,dts,pts_time,flags \
  -of json "$CAPTURE" | python3 -c '
import json, sys
d = json.load(sys.stdin)
streams = {s["codec_type"]: s for s in d["streams"]}
assert len(d["streams"]) == 2 and streams.keys() == {"audio", "video"}, streams
v, a = streams["video"], streams["audio"]
assert (v["codec_name"], v["width"], v["height"]) == ("h264", 1280, 720), v
assert (a["codec_name"], a["sample_rate"], a["channels"]) == ("aac", "48000", 2), a
for label, stream in streams.items():
    p = [p for p in d["packets"] if p["stream_index"] == stream["index"]]
    assert len(p) > 200, (label, len(p))
    if label == "video":
        assert "K" in p[0]["flags"], "First video packet is not a keyframe"
    dts = [int(packet["dts"]) for packet in p]
    assert all(y > x for x, y in zip(dts, dts[1:])), label
    print(label, "packets:", len(p), "first presentation timestamp:", p[0]["pts_time"])
'
ffmpeg -hide_banner -loglevel error -xerror -i "$CAPTURE" \
  -map 0:v:0 -map 0:a:0 -f null -
ffplay -autoexit "$CAPTURE"
```

When qualifying first-frame interop, also inspect the first packet's H.264 NAL
types with FFmpeg's `trace_headers` bitstream filter. Inside the first **Packet**
block (not the earlier container extradata block), verify SPS (7), PPS (8) and
IDR (5). Save the raw listener output if possible, since remuxing can conceal
startup problems:

```sh
ffmpeg -hide_banner -loglevel info -i "$CAPTURE" -map 0:v:0 \
  -frames:v 1 -c:v copy -bsf:v trace_headers -f null - 2>&1 |
  grep -E 'Extradata|Packet:|nal_unit_type'
```

The FFprobe test measures the *remuxed capture* and cannot prove loss absence on
the original link. Record the device, build SHA, listener FFmpeg version, capture
duration, test output and packet/decode results before describing this as proven.

[root-stream]: https://github.com/pedroSG94/RootEncoder/blob/2.8.2/library/src/main/java/com/pedro/library/srt/SrtStream.kt
[root-client]: https://github.com/pedroSG94/RootEncoder/blob/2.8.2/srt/src/main/java/com/pedro/srt/srt/SrtClient.kt
[srt]: https://github.com/Haivision/srt
[srtla]: https://github.com/BELABOX/srtla
[ffmpeg]: https://ffmpeg.org/ffmpeg-protocols.html#srt

## Verified initial private handset capture

December 22, 2026: Moto G Play (2024) on private Wi-Fi, gated fixture
commit `0fc5945`. The local receiver was official Haivision SRT 1.5.7 from the
checksum-verified Homebrew bottle, extracted under a temporary directory;
no system install. `srt-live-transmit` accepted the one connection, emitted
raw MPEG-TS to stdout, and stopped after source disconnect.

* Android opt-in test passed (13.057 s).
* Received 353 H.264 video packets at 1280×720 and 478 stereo AAC packets
  at 48 kHz. First video packet was marked keyframe and header trace showed
  SPS (7), PPS (8) and IDR (5). All per-track presentation timestamps increased;
  maximum video/audio gaps were 47/40 ms. Full decode had zero error output.
* Initial video/audio presentation offset was about 84 ms. This is encoded
  timestamp evidence, not a real acoustic sync or glass-to-glass latency test.
* An earlier fixture without a stream ID failed before connection; one with
  an ungated source admitted two nondecodable pre-IDR packets. Both are
  resolved for this exact isolated synthetic test, not evidence of real UVC,
  loss recovery, bonding or direct SRT support by Kick/TikTok.

If the local FFmpeg has no SRT protocol, the verified open-source listener can
be used directly with a private interface and a bounded runtime:
```sh
srt-live-transmit -a:no -t:30 "srt://${LAB_IP}:19000?mode=listener&latency=200" file://con > "$CAPTURE"
```
Always stop the listener and check the capture separately. No host firewall or
network settings were changed for this run.


## Silent-audio cadence

The original Moto runs delivered 478 audio packets in 11.828456 seconds
between first and last audio PTS. Each packet advertised the expected 1024
samples at 48 kHz (21.333 ms), but the mean PTS gap was 24.798 ms, about 40.33
packets/s rather than 46.875. Another run independently averaged 24.781 ms per
AAC packet. Full decoding alone did not detect this timing issue.

RootEncoder 2.8.2's [silence source][root-silence] sends 512 stereo PCM sample
frames per callback and sleeps a relative 10 ms after each callback. Callback
overhead and scheduler overshoot can accumulate. The [audio encoder][root-audio]
and [SRT AAC packetizer][root-aac] propagate the media clock timestamps; the AAC
packetizer does not pace or refill that clock. The debug SRT fixtures instead
offer one 4096-byte stereo PCM16 block (1024 sample frames) on each absolute
monotonic deadline, skipping stale slots after a stall without sending a burst.
No microphone or production stream source was changed.

Before qualifying this adjustment, repeat the raw receiver capture on the
target phone and verify strictly increasing audio PTS, rate at least 45 AAC
packets/s over a steady multi-second interval, and clean A/V decode from the
first video packet. The checked-in host tests verify the scheduling arithmetic
and skipped deadlines, not Android system scheduling, encoder behavior or
microphone compatibility.

[root-silence]: https://github.com/pedroSG94/RootEncoder/blob/2.8.2/encoder/src/main/java/com/pedro/encoder/input/sources/audio/SilenceAudioSource.kt
[root-audio]: https://github.com/pedroSG94/RootEncoder/blob/2.8.2/encoder/src/main/java/com/pedro/encoder/audio/AudioEncoder.java
[root-aac]: https://github.com/pedroSG94/RootEncoder/blob/2.8.2/srt/src/main/java/com/pedro/srt/mpeg2ts/packets/AacPacket.kt
