# Measured UVC performance work

Do not replace the currently verified AAR or claim an end-to-end improvement until
a real camera, private receiver, and sustained device comparison pass.

## Actual Moto G Play benchmark (ARM64)

Synthetic FFmpeg test-pattern JPEGs, four fixtures per size, 160 trials per
method, warm-up and interleaved order, exact bundled libjpeg-turbo 2.1.2 binary;
standard ADB shell, no root or camera required. Values are milliseconds per
isolated operation:

| Input | Create/destroy decoder p50 / p95 | Reuse decoder p50 / p95 | RGB copy p50 / p95 |
|---|---|---|---|
| 720p | 4.622 / 4.685 | 4.596 / 4.663 | 0.793 / 0.881 |
| 1080p | 9.764 / 9.848 | 9.776 / 9.854 | 1.536 / 1.626 |

RGB equality, malformed-input recovery and pitched-destination RGB equality with
untouched row padding passed. These measurements do **not** imply a 100× runtime
gain, USB/GL latency, or sustained stream performance. Reusing the decoder
context did not materially improve total decode, so do not change the codec
lifecycle merely to remove a visible allocation.

Run with `ANDROID_HOME`, `ANDROID_SERIAL`, NDK 26.1.10909125, FFmpeg and
`./native/uvc-perf/run-decoder-bench.sh`. This is a benchmark only.

## Direct surface candidate

The pinned source's CameraInternal creates still-capture and video recording
machinery on open, including a configured H.264 and AAC encoder and AudioRecord
that Wired never uses. It then routes the UVC frame through a separate EGL
renderer before RootEncoder's actual composition and encoder. The patch
introduces **opt-in one-surface preview only**, skips unused recorder creation
and passes the original UVC Surface directly to the encoder's compositor.
Normal mode retains the existing upstream path.

Source revision: `jongan69/expo-sony-camera@b789e93cb6cbcd4a0e5528e82da58c964de567a1`.
Patch is relative to that repo. Apply in an isolated checkout, run its Gradle
wrapper from `third_party/UVCAndroid` with official SDK 34 and JDK 17:
`./gradlew --no-daemon :libuvccamera:compileReleaseJavaWithJavac`.
The original AAR's native binaries, resources and other Java classes remain
byte-identical using `repack-direct-aar.py` on its compiled class directory.
Use explicit `-PwiredDirectUvcAar=<candidate-aar>` and
`-PwiredDirectUvcSha256=<verified-candidate-sha>` to build an isolated debug
package; default build remains the original AAR. Direct mode is debug-only,
private Wi-Fi lab only, not for public broadcast.

## Next measurements

- Compare stock versus direct mode on identical Sony and DJI scenes, 720p30
  output, same bitrate and without overlays. Record actual device CPU/GPU
  utilization, power and thermals, receiver frame PTS/loss, startup delay,
  visual orientation/colors and A/V timing. Repeat with overlay and motion.
- Separately evaluate direct decode into a correctly sized pitched native target:
  720p RGB copy alone moves 110.6 MB/s and 1080p moves 248.8 MB/s at 30 fps
  (not measured memory bandwidth). JPEG parity was proven in an allocated
  pitched buffer, not an Android producer surface. A malformed JPEG must
  never post partial or stale pixels; keep current buffer path until the
  surface/error lifecycle is validated.
- Gate promotion on measured improvement, matching visible quality and
  camera disconnect, permission, teardown, reconnect and long-session behavior.

### Scaled JPEG decode was slower on this handset

A second isolated comparison used the same bundled decoder, 160 trials each,
one 1080p synthetic pattern JPEG. Full-resolution decode median/p95:
9.651/9.727 ms. TurboJPEG's supported 3/4-scale 1440×810 decode:
19.605/19.671 ms. Both were then bilinear-scaled to 1280×720 using FFmpeg;
SSIM was 0.996613. This quality number is illustrative, not a camera-quality
certification. The scaled decoder was approximately **2× slower**, so we keep
full-size SIMD decode rather than add this optimization. The standalone
`scaled_decode_bench.cpp` accepts a 1080p JPEG and an output prefix, produces two
RGBX fixtures, and is never linked to the app.
