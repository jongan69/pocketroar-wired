# A6700 wired capture: protocol and troubleshooting

## Protocol choice

Sony's [USB Streaming guide](https://helpguide.sony.net/ilc/2320/v1/en/contents/211h_usb_streaming.html) specifies MJPEG at 720p; a USB 2.0 link does not carry the 1080p or 4K modes. Keep the camera and encoder at 1280×720, 30 fps. Sony's [Remote SDK](https://support.d-imaging.sony.co.jp/app/sdk/en/) lists macOS, Windows and Linux rather than Android and is designed for remote camera control. It is not the USB webcam transport. Do not replace standard USB video with proprietary camera commands.

The original private PocketRoar's SonyCameraSource.ts delegates to its native SonyUsbStreaming UVC module; SonyUsbStreamingPlugin.tsx describes the same Android USB Streaming workflow. Its preflight currently labels Sony encoding as unfinished. Its Android streaming provider declares a surface-based target and CPU-copy legacy path, not a physically certified Sony-to-Kick stream. Wired retains the standard UVC approach and direct surface encoder path, without depending on the original app's UI or control plane.

## Physical setup

1. Use a charged camera battery, movie mode, and a known data-capable USB cable. In Sony Setup > USB select USB Streaming instead of Remote Shoot, MTP or MSC.
2. In Network > Streaming > USB Streaming choose 720p30 (not 25p). Disable recording during the initial short benchmark.
3. Disable Sony USB Power Supply for the initial test to reduce phone power demand. See [Sony power setting](https://helpguide.sony.net/ilc/2320/v1/en/contents/0601B_usb_power_supply.html).
4. The phone must be the USB host; the camera is the USB video peripheral. Confirm CAMERA permission and Android's temporary USB permission. If direct C-to-C role negotiation fails, use an existing known-good USB OTG data adapter/cable if available. No root or firmware modification is needed.
5. Check the Sony display for standby. In Wired, run Check USB connection. Tap Connect source and wait for verified frames; the camera should enter output state. Do not publish until a private receiver has decoded actual frames.

## Diagnostic stages

- No Sony device in Android USB inventory: no enumerated connection. Check cable, power, host role and camera mode.
- Sony vendor detected without video class: likely a non-streaming USB mode; return to camera menu and reconnect.
- Video interface detected but device open pending: check Android camera and USB permissions and other camera apps using the device.
- Device open, negotiating 720p30 MJPEG: record failure at format negotiation.
- Preview opened but no real frame: record the first-frame timeout; do not interpret surface creation as valid video.

The diagnostic reads Android's public USB host interface and does not identify hardware serial numbers or send video. Source selection stays bounded to one camera/session. Previously connected cameras are explicitly discovered in addition to attach callbacks. No automatic public broadcast or rooted access.

## Evidence

The first physical connection attempt was reported by Jon as no Sony recognition or frames. The earlier verified synthetic Wi-Fi test did not exercise the camera. The new diagnostic must be installed on the test handset and tested with the actual camera. Do not mark the physical capture or Kick gates complete until the receiver and playback demonstrate them.

## Reused native SDK evidence and dependency

The existing [expo-sony-camera USB streaming notes](https://github.com/jongan69/expo-sony-camera/blob/b789e93cb6cbcd4a0e5528e82da58c964de567a1/docs/USB_STREAMING.md) document a physical 57-second a6700 test on Samsung SM-A166U1: 1,725 frames at 720p, near 30 fps, a 69 ms largest frame gap. That test used the Sony-specific UVC backend, not the stock Maven UVC library. The old ListingOS PTP/ScalarWebAPI work concerns still capture and JPEG preview, not the full-rate UVC transport.

Use the existing reproducibly built multi-ABI AAR from the same SDK revision, SHA256 pinned in the Android build. It includes the Sony-specific MJPEG bulk framing fix and explicitly initialized native USB helper. The direct surface route stays intact. The exact prior Samsung certification used a separate arm64 binary; do not transfer that certification to this new AAR or Moto handset. Source and reproducibility scripts remain in the SDK at the pinned revision. No external binary distribution until the native notices/source obligations and physical gates are complete.

### Moto hardware triage (2026-12-22)

The installed diagnostic reported no Sony USB device in the Android host inventory. Using the same data cable, macOS enumerated the camera as ILCE-6700 with Sony vendor ID and USB video and audio interfaces (video interface class 14). The Moto declares both Android USB host and accessory capabilities. Its Android 14 USB HAL reports dual-role mode and supports source/host versus sink/device; it reported sink/device when connected to the Mac as expected. Android's host manager had zero enumerated peripheral connections during the inspected session. The retained USB event log showed device-role connections to the Mac, not a successful source/host connection to the camera. This localizes the observed problem before UVC frame decoding, without proving an electrical cause or permanent Moto incompatibility. Test an ordinary known-good OTG peripheral and then the Sony via a known-good OTG adapter; a second Android host is useful as a control. Do not force kernel roles, modify the boot image or enable remote debug access to work around physical negotiation.

### Successful physical hub test (2026-12-22)

Moto's USB logs confirmed the Lexar RW310X reader enumerated in source/host mode. Direct Sony-to-Moto C-to-C negotiation failed. Jon then connected the Sony using a Satechi USB-C hub attached to the Moto and reported a live camera preview; his photo showed the active Wired preview and physical hub connection. No root settings or firmware changes were needed.

The subsequent private Mac receiver captured 20.019 seconds of the Sony camera and phone mic stream using the installed patched backend:

| Metric | Observed |
| --- | --- |
| Video | H.264 High, 1280×720, 30 fps |
| Video packets/decoded frames | 548, all 548 decoded hashes distinct |
| Video duration after start | 18.267 s; 29.999 frames/s |
| Largest video PTS gap | 41 ms |
| Audio | AAC LC, 48 kHz, stereo; 938 decoded frames |
| Keyframe spacing | approximately 2 s |
| Average video payload | 495,645 bit/s on this short scene; not a stress-test bitrate result |
| Startup | audio begins 1.752 seconds before first received video keyframe |
| Decode | complete video/audio decode, zero FFmpeg errors |

Raw local recording is not in Git; only aggregate metrics are retained here. This validates actual Sony-to-Moto-to-private-LAN media, not remote platform playback. Initial keyframe delay is a separate startup optimization, not a measured steady-state A/V sync error. Request an IDR at RTMP publish acknowledgement and verify with a second test. Maintain the 2-second GOP as fallback. Longer motion, lighting, microphone/camera sync, network loss, hub stability, and thermal tests remain open. No Kick stream has been started.

### Restart after unplug

The ordinary app ends a broadcast on physical USB loss; it does not resume public ingest by itself. After reconnecting the hub/camera, **Check USB connection** distinguishes missing host enumeration from an opened USB video interface. **Connect source** must receive a new camera frame before **Go live** is available. On a camera-open failure (UVC errors 1 or 2) or an opened MJPEG preview with no frame after four seconds, the app attempts one fresh preview initialization only if the exact same USB device remains present and permitted. It does not repeat the USB permission prompt, reopen an unplugged camera, or authorize a public send. If it still fails, confirm the capture mode above, then unplug and reconnect the camera side of the known-good hub.

In the pinned UVCAndroid library, code 1 is the generic camera-open error, including native open errors other than busy or exceptions during camera setup. Code 2 maps to native busy. Code 1 does not establish whether a cable, camera mode or native open operation was the underlying cause.

The experimental private recovery slate is a separate stream-continuity path. Reopening a preview does not prove that a disconnected phone retained its ingest socket, sent its microphone through a slate, or switched cameras during a live broadcast. Test continuity on a private receiver before considering public use.
