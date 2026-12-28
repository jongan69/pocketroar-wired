# Manufacturer camera USB streaming conformance

Sources verified 2026-12-23. This specifies the **published mode matrix** and
the exact current app capability. It is not a captured camera descriptor set
or manufacturer certification.

## Sony ILCE-6700 (A6700)

Sony official [Help Guide, USB Streaming (movie), TP1001268964](https://helpguide.sony.net/ilc/2320/v1/en/contents/211h_usb_streaming.html)
and [USB Connection Mode](https://helpguide.sony.net/ilc/2320/v1/en/contents/0601_usb_connection.html):

| USB streaming resolution | Menu frame rates |
| --- | --- |
| 1280×720 | 25, 30 |
| 1920×1080 | 25, 30, 50, 60 |
| 3840×2160 | 12.5, 15, 25, 30 |

The guide specifies MJPEG or YUV420 video, with **only MJPEG at 720p**; it
does not enumerate codec × frame-rate availability for each higher mode.
The actual stream on USB 2.0 is limited to 720p even when a larger mode is
selected; 1080p/4K require a SuperSpeed 5 Gbps USB 3.2-capable link and cable.
USB audio is PCM stereo, 48 kHz, 16-bit. Select USB Streaming, not MTP,
MSC or PC Remote. The standby indication becomes output after a host
starts streaming, so opening a device alone is insufficient. Picture
Profile and network remote features are unavailable while USB streaming.
Camera temperature and settings can interrupt output.

[Camera Remote SDK v2.02.00](https://support.d-imaging.sony.co.jp/app/sdk/en/)
(released 2026-06-10) is separate remote-control/live-view software supporting
macOS, Windows and Linux, not Android. [Camera Remote Command](https://support.d-imaging.sony.co.jp/app/cameraremotecommand/en/index.html)
is an extension to PTP for camera-control/image capture, not a replacement
for UVC video. Neither source publishes Sony's USBFS transfer quirks or the
actual webcam descriptor table.

**Current app:** Sony vendor selects 1280×720 30 fps MJPEG; the app requires
the negotiated dimensions and reported nominal fps before first-frame readiness, and
encodes H.264/AAC at 720p30. This one mode previously produced real video on
the Moto via the hub. USB camera PCM integration, 25 fps, 1080p and 4K
capture are not qualified. Phone microphone/encoded AAC evidence is not
proof of ingesting the camera's USB audio.

## DJI Osmo Pocket 4P (Pocket 4 Pro)

[DJI model-specific FAQ](https://www.dji.com/uk/osmo-pocket-4p/faq?set_region=GB)
lists four webcam output dimensions, all at 24/25/30 fps: 1920×1080,
1080×1920, 3840×2160, 1728×3072. The 48/50/60 fps figures in the menu
concern internal recording, not external webcam output. DJI
[product page](https://www.dji.com/au/osmo-pocket-4p?set_region=AU) and
[manufacturer UVC support guide including 4P (Chinese)](https://repair.dji.com/help/content?customId=zh-cn03400006962&lang=zh-CN&re=CN&spaceId=34)
describe UVC for computer webcam use. [Specs](https://www.dji.com/au/osmo-pocket-4p/specs?set_region=AU)
describe general recording codecs/bitrate and USB storage transfer separately;
do not infer the webcam codec, audio transport or USB2 fallback from them.

**Current app:** any non-Sony UVC device receives a generic experimental
1920×1080 30 fps MJPEG request, and if accepted uses the same 720p30 encoded
output. Preview was previously observed on DJI, but full receiver
qualification and physical camera switching remain pending. No official
DJI VID/PID, exact UVC descriptor index, USB2 fallback resolution or
advertised payload codec was found. A generic 1080p MJPEG fixture is a
software transport test, not evidence that DJI outputs that format on every
link/firmware. Portrait, 24/25 fps and 4K paths are not enabled.

## USB-IF protocol rules and actual source fixtures

Official [UVC v1.5 document set](https://www.usb.org/document-library/video-class-v15-document-set),
2012-08-09, Class specification §4.3.1.1 Table 4-75 (printed pp134–139)
defines the 48-byte probe/commit controls, including one-based format/frame
descriptor indices and 100 ns interval units. PDF SHA-256
`df9978fead90838aa1f75e5e5fbb854d3790f68ff38da173c2658cbef0ee56b5`.
The official [UVC v1.1 archive](https://www.usb.org/sites/default/files/USB_Video_Class_1_1_090711.zip)
Class Table 4-47 (p103) defines its 34-byte block; PDF SHA
`8e966a7a550f355357ec96c08156b0137178225ddd1a197d8b58ae2e2782ac73`.
The native implementation's 26-byte legacy branch is also tested, but this
does not establish an actual camera's UVC revision. Nominal interval values
are rounded in the fixture: hardware must instead select a value advertised
by its descriptor.

MJPEG Payload v1.5 (2012-07-25), §2.2 header and §3.2 video samples,
PDF SHA `5d97920f25f850fc9b807607a22347491764f34c6b307b32bb0b250ab8f7244d`,
describes FID, EOF, ERR, optional PTS/SCR and separate payload-transfer versus
bulk-data-transaction boundaries. A JPEG can span more than one UVC payload
transfer; each payload transfer starts with a UVC header, while subsequent
bulk data transactions within that payload may carry only image bytes.
This is distinct from Sony's observed USBFS read fragmentation.

```sh
./gradlew :app:testDebugUnitTest
python3 tools/replay_uvc_control_wire.py --sdk-checkout /path/to/expo-sony-camera
python3 tools/replay_pinned_uvc.py --sdk-checkout /path/to/expo-sony-camera --characterize-pinned-baseline
```

The JVM tests apply published matrices to the actual app profile matcher.
The native wire test compiles the pinned `uvc_query_stream_ctrl` function,
actual endian macros and exact struct; a fake endpoint checks 26/34/48-byte
SET/GET/COMMIT requests, request types, selectors, interface and 7 nominal
frame intervals (12.5, 15, 24, 25, 30, 50, 60), verifying negative/zero/short
return handling. Width/height do not travel directly in a PROBE block;
synthetic indices are deliberately not advertised as manufacturer descriptors.
Descriptor fixup is stubbed. The native baseline fixture also checks
byte-identical reconstructed frames. It reproduces a fourth known gap:
when a JPEG spans two proper UVC payload transfers, the Sony-specific
continuation algorithm inserts the second transfer's header into JPEG data.
That fixture is distinct from the observed Sony raw-continuation case and
is an outstanding generic UVC qualification blocker, not proof of a
specific DJI defect. Strict baseline gate remains failed.

All fixtures run without USB, root, real footage, provider accounts or
device changes. Real descriptor enumeration, alternate settings, transfer
boundary evidence, UVC revision, exact codec negotiation, device-specific USB2
fallback, PCM/mic routing, hot swap and USB-role/power reliability still
require actual physical measurement. Do not declare full UVC conformance
or activate a new camera route based on these tests alone.

### Reconnect microphone routing (owner engineering candidate)

The recovery encoder keeps its existing audio source and broadcast. When a
real camera is ready it prefers the single available USB microphone; on lost
video or missing USB input it requests the built-in microphone. Android audio
device callbacks and the bounded recovery poll handle late USB-audio enumeration
and retry a rejected preference without restarting the stream or unmuting an
explicitly muted microphone. Multiple ambiguous USB inputs fall back to the
phone unless the already selected USB input remains present. An accepted
preference is not proof that Android routed the samples to that device.

Physical qualification: on the Moto, privately broadcast with the camera mic
selected, power off the camera, verify continued audio on the phone, then turn
the same camera back on and verify the USB microphone actually records again
(not merely that the UI shows a preferred input). Confirm stream continuity,
A/V sync, mute persistence and Stop; record any Android route errors.
