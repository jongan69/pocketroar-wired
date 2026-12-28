# UVC 1.5 owner ARM engineering candidate (not a Play artifact)

This is an opt-in debug-only native dependency. Ordinary debug and release continue to use the original four-ABI reviewed AAR unchanged. Do not claim all-camera support or release readiness. The existing Sony bulk-fragmentation path is unchanged by this narrowly scoped class-version/control patch; generic payload integrity remains a separate qualification.

Actual Action6 regression: VC iface3 header 0d240150014e00006cdc020104 declares UVC1.5 and references VS iface4. Pinned native VC parser returned -12 for 0x0150 before streaming negotiation. Patch accepts valid 1.5 VC descriptor and rejects malformed lengths, unknown revisions, strict new 48-byte GET_MAX/PROBE/COMMIT failures and mismatched intervals. No device/brand whitelist, no changed USB permission or rooted path.

- Original exact PocketRoar AAR SHA256 4f12863b00c3410c766e22bcd98d6cf38c145998aff8d43a7cab1f05d0d162d9.
- Corresponding SDK commit b789e93cb6cbcd4a0e5528e82da58c964de567a1, upstream fcdae5f9a194e2111d57019176b53470a120415b, [public source](https://github.com/jongan69/expo-sony-camera/tree/b789e93cb6cbcd4a0e5528e82da58c964de567a1/third_party/UVCAndroid).
- Source patch action6-uvc15.patch SHA256 507535e75cf299888fade0626a1b582438c30a9f36eecd82e68804afa919ebdd.
- Official Android NDK26.1.10909125 (r26b), Darwin downloaded SHA1 44df0485bbd565b89585b687bb748521a98f65a8 and SHA256 4b0ea6148a9a2337e62a0c0c7ac59ff1edc38d69b81d9c58251897d23f7fa321. Original CI pins same NDK. Exact vendor Android.mk and Application.mk, APP_PLATFORM=android-21 (library minSdk), APP_MODULES=uvc, APP_ABI=arm64-v8a/armeabi-v7a, NDK_DEBUG=0. NDK direct release recoupling used after full Gradle blocked by missing SDK license/package. x86 assembler in pinned NDK is Intel-only on ARM Mac; full all-ABI build remains CI gate.
- New ARM64-v8a libuvc.so SHA256 bbb28869002d8e26f6216383bd4d0aabb49c828729052b8729027b8472904d88, ARMv7 SHA256 24a44d5f451b1f03fb63772c7380bf469fe02a5fdafd1ca9a7889454640133aa. Both ELF actual ABI, PT_LOAD alignment 16KiB, SONAME libuvc.so unchanged, NEEDED dependencies unchanged, no removed dynamic exports.
- UVCAndroid-uvc15-owner-arm.aar SHA256 b93d3f6e201e260b4f8b1961ebfddc7884c8f05cfa3d6d5d388d5f21f2abed19. Exact original AAR copied entrywise except replaced two ARM libuvc.so entries and removed all x86/x86_64 native entries (12). Every other surviving entry byte identical, including original Java classes, licensed notices, consumers and unmodified dependencies. Source patch bundled here and all original library license terms preserved.

## Reproduce
Apply source patch only to a disposable checkout of exact SDK revision. Run extracted native source test (no USB/ADB):
python3 test_action6_vc_probe.py /path/to/expo-sony-camera
From that SDK's third_party/UVCAndroid/libuvccamera/src/main directory, use the exact NDK and native makefiles:
ndk-build NDK_PROJECT_PATH="$PWD" APP_BUILD_SCRIPT="$PWD/jni/Android.mk" NDK_APPLICATION_MK="$PWD/jni/Application.mk" APP_PLATFORM=android-21 APP_MODULES=uvc 'APP_ABI=arm64-v8a armeabi-v7a' NDK_DEBUG=0 NDK_OUT=/path/to/obj NDK_LIBS_OUT=/path/to/libs
Repack original AAR preserving each ZipInfo and original bytes except two new libuvc.so entries and omit x86 native tree. Verify SHA/ABI/exports exactly as above. Reproducibility may vary across host toolchains; do not silently replace checksum.

Private owner app build: ./gradlew --no-daemon :app:assembleDebug -PwiredDebugMode=true -PwiredOwnerUvc15=true
Existing release runtime notices remain generated from original release graph. Never publish this candidate or install without separately coordinated physical test. A valid native fixture or build is not proof of camera preview, audio route, stream or receiver.
