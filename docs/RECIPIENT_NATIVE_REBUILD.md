# Recipient rebuild and LGPL shared-library replacement

This technical procedure is intended for recipients of any future Android
release. It does not require the publisher's private signing key. It must
not be understood as permission to distribute, license certification or
proof of physical camera quality.

The exact shipping UVCAndroid AAR is
SHA-256 4f12863b00c3410c766e22bcd98d6cf38c145998aff8d43a7cab1f05d0d162d9.
Its matching committed binary, whole modified source tree, compiler recipe,
original licenses and native libraries are publicly linked at
[expo-sony-camera revision b789e93](https://github.com/jongan69/expo-sony-camera/tree/b789e93cb6cbcd4a0e5528e82da58c964de567a1).
The source build is Android NDK ndk-build, not the disabled CMake variant.
Use the exact source and the existing runner's JDK17, Android SDK 34,
build-tools34.0.0 and NDK26.1.10909125. The AAR has four ABI variants of
libusb1.0.so, libuvc.so, libUVCCamera.so, libjpeg-turbo212.so and libyuv.so.
libusb is separately compiled shared object under LGPL 2.1 or later;
libuvc and libUVCCamera dynamically link libusb1.0.so. The original shared
libusb exports 91 symbols per ABI. The repository source and original
license terms permit recipient changes to the LGPL library and debugging
of those modifications, subject to the respective licenses. See
[LGPL 2.1 text](../licenses/libusb-LGPL-2.1.txt).

## Technical CI recipient exercise (no distribution)

Run **Qualify recipient rebuild and LGPL shared-library replacement**.
This does not install owner or Play keys. The workflow checks out the
exact public corresponding source, confirms its committed artifact
matches the shipping SHA, makes one inert source change to the libusb
version suffix, rebuilds the UVC AAR, verifies all four new shared objects
are real changed ELF binaries with the marker, correct ABI and >=16KiB
alignment, retained SONAME, dependencies and all original exported
dynamic symbols. It proves actual original consumers' NEEDED entries.
It then constructs a replacement AAR where only those four libusb
objects are changed, preserving every other byte entry including Java
classes and native consumers. The original AAR stays untouched.
A fresh auto-signed local, nondebuggable release-variant emulator install
loads the real UVC Java/native JNI wrapper against the modified library
and opens the real app. No camera session, credentials, external
broadcast or release artifact. The separate strict shipping digest check
remains intact.

## How to reproduce locally as a recipient

Use disposable copies or your own local fork, never the publisher's
working tree. From a clean checkout of PocketRoar Wired at the relevant
release revision, and the exact corresponding SDK revision above, run
the following with your own Android SDK/JDK and git. The test tooling
checks the exact source and does not change the original AAR. You can
modify the library as permitted by the license; the following exercise
uses an inert reproducible marker solely to prove that replacement works.

    python3 tools/stage_recipient_relink.py prepare --source /path/to/expo-source
    cd /path/to/expo-source/third_party/UVCAndroid
    bash ./gradlew --no-daemon :libuvccamera:assembleRelease

Then in the original PocketRoar checkout, make a fresh disposable app
copy outside the repo with git archive into a new empty directory:

    mkdir /path/to/empty-recipient-app
    git archive --format=tar HEAD | tar -xf - -C /path/to/empty-recipient-app
    python3 tools/stage_recipient_relink.py stage --source /path/to/expo-source --app /path/to/empty-recipient-app

That tool updates only the disposable copy's reviewed AAR filename and
digest; the publisher's pinned build and original archive remain
unchanged. To build a self-use app, use Android Studio/your own local
signing identity or the anonymous emulator test step in the workflow
as documented. A self-signed build cannot replace a Google-signed Play
installation under the same package without uninstalling first; use a
separate test device/profile and back up your own configuration before
any uninstall. Do not seek the publisher's private signing key.

For a different permitted library change, inspect your own resulting
shared-object digest and ABI; preserve the SONAME and existing exports
where binary compatibility is desired. Rebuild the combined application
from its publicly available source and your altered library. The exact
replacement test fixture only recognizes the deterministic marker and
fails closed on unrelated changes; it is not a restriction on recipient
rights to make their own permitted modifications in their own source.
For non-compatible changes, modify/rebuild callers from source as needed.

## Remaining distribution review

Review the actual releaseRuntimeClasspath dependency inventory printed
by the workflow (not all build/test dependencies), corresponding licenses
and attribution/notice requirements, including AndroidX/Kotlin and
RootEncoder transitive components. Verify actual packaging of required
copyright notices, license/source links, modified source, recipient
replacement instructions, and compliance of the distribution terms with
LGPL. The app build reproduces 12 currently bundled legal assets and
native ELF alignment, not necessarily every required transitive NOTICE.
Do not equate the relink exercise with legal advice or mark the existing
release gate passed solely from this test. No actual Play artifact or
license-review record was submitted.
