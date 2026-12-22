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
package (`com.pocketroar.wired.perf`), with no release variant. The entire
candidate APK, even with Direct UVC unchecked, is restricted to private-lab
destinations because it links the experimental AAR. The standard build still
uses the original AAR and is not affected by this fence. The candidate APK must
be built with the private debug lab enabled.

## Next measurements

- Run stock AAR (standard APK), candidate AAR with Direct UVC disabled, and
  candidate AAR with Direct UVC enabled, on the same Moto, hub, firmware, bright
  motion scene and Sony/DJI profiles, separately. Compare 720p30 at the same
  fixed bitrate, ABR disabled, no overlays and same private receiver. Repeat at
  least three short trials per mode (rotate order; similar battery and starting
  thermal state), then a 20-minute sustained run per camera. Record p50/p95
  first frame and end-to-end latency, CPU/GPU, thermal state, battery delta,
  decoded/duplicate/dropped frames, timestamp monotonicity, resolution/colors/
  orientation and A/V sync. Repeat with an overlay as a separate treatment.
- Separately evaluate direct decode into a correctly sized pitched native target:
  720p RGB copy alone moves 110.6 MB/s and 1080p moves 248.8 MB/s at 30 fps
  (not measured memory bandwidth). JPEG parity was proven in an allocated
  pitched buffer, not an Android producer surface. A malformed JPEG must
  never post partial or stale pixels; keep current buffer path until the
  surface/error lifecycle is validated.
- Gate promotion on measured improvement, matching visible quality and
  camera disconnect, permission cancellation, repeated teardown/Stop, USB replug,
  foreground exit and long-session behavior. A valid APK or an isolated decode
  score is not proof of an end-to-end speedup or a safe live camera handoff.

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
