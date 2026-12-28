# UVC 1.5 owner ARM engineering candidate (not a Play artifact)

This is an opt-in debug-only native dependency. Ordinary debug and release continue to use the original four-ABI reviewed AAR unchanged. Do not claim all-camera support or release readiness. The initial class-version/control patch is followed by the strict generic ISO MJPEG patch below. Legacy Sony bulk framing remains distinct, with bounded split-marker and overflow handling; broad generic bulk compatibility is not qualified.

Actual Action6 regression: VC iface3 header 0d240150014e00006cdc020104 declares UVC1.5 and references VS iface4. Pinned native VC parser returned -12 for 0x0150 before streaming negotiation. Patch accepts valid 1.5 VC descriptor and rejects malformed lengths, unknown revisions, strict new 48-byte GET_MAX/PROBE/COMMIT failures and mismatched intervals. No device/brand whitelist, no changed USB permission or rooted path.

- Original exact PocketRoar AAR SHA256 4f12863b00c3410c766e22bcd98d6cf38c145998aff8d43a7cab1f05d0d162d9.
- Corresponding SDK commit b789e93cb6cbcd4a0e5528e82da58c964de567a1, upstream fcdae5f9a194e2111d57019176b53470a120415b, [public source](https://github.com/jongan69/expo-sony-camera/tree/b789e93cb6cbcd4a0e5528e82da58c964de567a1/third_party/UVCAndroid).
- Source patch action6-uvc15.patch SHA256 507535e75cf299888fade0626a1b582438c30a9f36eecd82e68804afa919ebdd.
- Official Android NDK26.1.10909125 (r26b), Darwin downloaded SHA1 44df0485bbd565b89585b687bb748521a98f65a8 and SHA256 4b0ea6148a9a2337e62a0c0c7ac59ff1edc38d69b81d9c58251897d23f7fa321. Original CI pins same NDK. Exact vendor Android.mk and Application.mk, APP_PLATFORM=android-21 (library minSdk), APP_MODULES=uvc, APP_ABI=arm64-v8a/armeabi-v7a, NDK_DEBUG=0. NDK direct release recoupling used after full Gradle blocked by missing SDK license/package. x86 assembler in pinned NDK is Intel-only on ARM Mac; full all-ABI build remains CI gate.
- Historical first candidate ARM64-v8a libuvc.so SHA256 bbb28869002d8e26f6216383bd4d0aabb49c828729052b8729027b8472904d88, ARMv7 SHA256 24a44d5f451b1f03fb63772c7380bf469fe02a5fdafd1ca9a7889454640133aa. Both ELF actual ABI, PT_LOAD alignment 16KiB, SONAME libuvc.so unchanged, NEEDED dependencies unchanged, no removed dynamic exports.
- Historical first candidate AAR SHA256 b93d3f6e201e260b4f8b1961ebfddc7884c8f05cfa3d6d5d388d5f21f2abed19. Exact original AAR copied entrywise except replaced two ARM libuvc.so entries and removed all x86/x86_64 native entries (12). Every other surviving entry byte identical, including original Java classes, licensed notices, consumers and unmodified dependencies. Source patch bundled here and all original library license terms preserved.

## Reproduce
Apply action6-uvc15.patch, then generic-mjpeg/strict-iso-mjpeg.patch, then diagnostics/diagnostics.patch, in that order, only to a disposable checkout of the exact SDK revision. Run extracted native source test (no USB/ADB):
python3 test_action6_vc_probe.py /path/to/expo-sony-camera
From that SDK's third_party/UVCAndroid/libuvccamera/src/main directory, use the exact NDK and native makefiles:
ndk-build NDK_PROJECT_PATH="$PWD" APP_BUILD_SCRIPT="$PWD/jni/Android.mk" NDK_APPLICATION_MK="$PWD/jni/Application.mk" APP_PLATFORM=android-21 APP_MODULES=uvc 'APP_ABI=arm64-v8a armeabi-v7a' NDK_DEBUG=0 NDK_OUT=/path/to/obj NDK_LIBS_OUT=/path/to/libs
Repack original AAR preserving each ZipInfo and original bytes except two new libuvc.so entries and omit x86 native tree. Verify the current SHA/ABI/exports below (the earlier hashes above are rollback provenance). Reproducibility may vary across host toolchains; do not silently replace checksum.

Private owner app build: ./gradlew --no-daemon :app:assembleDebug -PwiredDebugMode=true -PwiredOwnerUvc15=true
Existing release runtime notices remain generated from original release graph. Never publish this candidate or install without separately coordinated physical test. A valid native fixture or build is not proof of camera preview, audio route, stream or receiver.

## Historical strict ISO MJPEG owner candidate

The second source patch binds interface lookup to the exact selected interface and adds a complete-payload ISO MJPEG parser using actual FID/EOF/ERR, bounded header fields and frame buffers. It drops malformed, lost, incomplete or oversized frames rather than guessing packet boundaries inside JPEG bytes. Legacy Sony bulk framing remains distinct, with bounded split-marker and overflow handling. This is not a claim of physical ISO or generic bulk camera support.

- Exact incremental source patch `generic-mjpeg/strict-iso-mjpeg.patch` SHA256 `bdfaeb3c4dea683e728485cae67397784af9d4036b865e644ad5eb4e7cf9e2bf`.
- Exact extracted C fixture `generic-mjpeg/test.c` SHA256 `043c32adca12a0cd93eabb5f9cc45c4827159c81c3d69f51b3744be7e2051c03`, runner `generic-mjpeg/test.py` SHA256 `0cdf5b8c9894d9026ff014ca1e8ff0b81a9b3dd91ea9cfd4165b241ca84a7a31`. Copy the runner and fixture to a temporary directory before running to avoid leaving generated parser/test files in the tracked source. The runner extracts the actual functions from the twice-patched SDK `third_party/UVCAndroid/libuvccamera/src/main/jni/libuvc/src/stream.c`, invokes Clang ASan/UBSan, and runs 21 strict ISO and legacy bulk regression cases.
- Historical strict candidate AAR SHA256 `036f8e908733ab2cd385db7c2c6004acd89f221e24fc920dff6e7c52e487521a`. Only the two ARM `libuvc.so` entries differ in bytes from the historical first candidate, with all remaining entries unchanged.
- Historical strict ARM64 libuvc SHA256 `d385f658f6dfd1199902ad79c9d86861648084ab4c6c41c9f6452c7eda7034ba`; ARMv7 `974fddac9f9bd76c88884be43cd52c325282e4617186f583f082fedb32bb8e85`. Same NDK/build inputs, actual ABI, 16KiB ELF alignment and dependencies. x86/x86_64 are omitted only from the owner candidate; normal/release artifacts remain original.

## Current native diagnostic/resilience candidate

Third incremental source patch `diagnostics/diagnostics.patch` SHA256 `a937d66304dad12d3210ae97514fc6c8e6f712d6943a3a7f58ecf52314716dc4`. The matching C fixture `diagnostics/test.c` SHA256 `29c02c93cf2fe0e0cac2eacee76a5f6c3448a840d47a18f027d9a0c63212591a` and runner `diagnostics/test.py` SHA256 `0cdf5b8c9894d9026ff014ca1e8ff0b81a9b3dd91ea9cfd4165b241ca84a7a31` re-run the 21 extracted parser cases on the combined source. Copy the runner to a disposable directory as above. First VC/48-byte and legacy probe fixtures also pass the combined source. Native logging identifies actual negotiated mode and frame/drop stages; it does not establish a physical camera or receiver result.

- Exact current owner AAR `app/libs/UVCAndroid-uvc15-owner-arm.aar` SHA256 `59b901e2043c3e7839aa2b9504a18740fd1d21cfd222160e915c84c52210e843`.
- ARM64 libuvc `be23ecb83f0de668d23f2b076542527e93a3093f9dafd567167bbf72fb5b01f4`; libUVCCamera `95b0f77614095e4b274dafbbbbe2babdfba4c8cd57fd1b5c113325fa35f6b4cc`.
- ARMv7 libuvc `e6146800091149988ccd34da157ed60a11c39e0e1ea31969bc56fb179d9968d2`; libUVCCamera `b8a2d649b9c53c82540e300b4b2e078f4f3f84cf25caae00e4f8352f2f0532c4`.
- Only these four entries differ from the prior strict owner archive; remaining bytes and exported dynamic symbols are unchanged, actual ARM ABI and 16KiB ELF alignment verified. Build both `uvc` and `UVCCamera` modules using the exact same NDK, native makefiles and ABI settings. This private debug candidate is not a Play/release artifact.
