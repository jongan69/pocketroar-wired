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

## Held all-ABI UVC 1.5 candidate (separate unsigned engineering lane)

The default remains the original AAR above. The optional held candidate
SHA-256 `11f420a729327c2e8a4f3472a29e45433730a85c4187eeeb689eb85f2d114c21`
is rebuilt from that same precise corresponding SDK source with the following sequential
[published patch files](https://github.com/jongan69/pocketroar-wired/tree/77f827ef484b5f399e97fa79374ef1943f38472a/docs/patches/uvc15-owner):
`action6-uvc15.patch`, `generic-mjpeg/strict-iso-mjpeg.patch`,
`diagnostics/diagnostics.patch`. The exact provenance and per-ABI original,
rebuilt and packaged SHA-256 values are in the app source
`docs/patches/uvc15-owner/all-abi-native-provenance.json`. Rebuild with
NDK26.1.10909125 and native host YASM1.3.0 as described in
`tools/rebuild_held_uvc_all_abi.py`, providing an existing local copy of the
exact SDK git revision and a **new** disposable output directory. No original
SDK worktree or artifact is modified by this script. The reproducibility
recipe checks three source digests, runs the descriptor/probe/strict parser
regressions, builds four ABIs with normalized file prefixes, compares
dynamic exports, SONAME and NEEDED, and repackages only the eight changed
`libuvc`/ `libUVCCamera` members. The expected final archive hash must match,
never silently accept a divergent build. All original LGPL libusb objects,
other native objects, Java classes, metadata and notices remain unchanged.

An unsigned candidate package may be built locally with
`-PwiredHeldNativeAarPath=/absolute/path/to/the/rebuilt.aar` and verified
with `--held-native-aar` on the package verifier. The exact selected
native bytes are independently checked against both the AAB and APK.
This lane cannot qualify the production store gate or internal Play
distribution and does not enable owner-debug camera fallback flags. The
older recipient exercise above verifies the original default wrapper; it
does not certify the held wrapper. A reviewed recipient re-link exercise
must replace the actual candidate LGPL libusb dependencies and load its
unchanged wrapper with the modified library on the supported emulator(s).
No signing, upload, distribution or live device installation is authorized
by the candidate qualification. Recipients may always build and modify
their own copies as permitted by the applicable licenses.

### Held candidate recipient replacement evidence (packaging, not execution)

A separate disposable local fixture now exercises the actual held wrapper.
From a fresh checkout of the exact corresponding source, use
`tools/stage_recipient_relink.py prepare --source <sdk>` to change only the
libusb version marker. With the already-qualified NDK r26b, use the
same native build recipe as `rebuild_held_uvc_all_abi.py` but substitute
`APP_MODULES=usb1.0` and use all four ABIs. Preserve the normalized
source-prefix/map options; no wrapper source or original AAR may change.
Create a fresh app copy with `git archive HEAD | tar -xf - -C <copy>`.
Run `tools/stage_held_recipient_relink.py --source <sdk> --app <copy>
--held <held-aar> --libs <ndk-libs-output> --scratch <new-scratch>
--llvm-bin <ndk-host-bin>`. It requires the exact base source and exact
single-marker diff, byte-checks the reviewed held AAR, compares all defined
dynamic exports and dependencies, and stages only the four LGPL objects.
The distinct fixture digest is set in the disposable copy only.
Build the unsigned release APK and AAB in that copy using
`./gradlew --offline --dependency-verification strict
-PwiredHeldNativeAarPath=<copy>/app/libs/held-recipient-relink-fixture.aar
:app:testReleaseUnitTest :app:assembleRelease :app:bundleRelease`.
Run `tools/verify_held_recipient_package.py --app <copy> --held <held-aar>
--bundletool <pinned-bundletool> --build-tools <android-build-tools-dir>`
from the unchanged source repository. This separate verifier cannot qualify
a Play distribution: the fixture changes LGPL bytes not included in the
reviewed candidate pin.

Actual local fixture: SHA-256
`e6e8a8babd2d39d3d08ea54bd5f91afdca744988146c3d8d657a2822c17b62f9`.
All four real rebuilt LGPL libraries contained the marker; each preserved
91 exact exported symbols, the SONAME, the four NEEDED entries and 16KB
ELF alignment. Both unmodified held wrapper libraries depend on that SONAME.
All other AAR members stayed byte-identical; the 20 packaged native objects
matched the fixture in the AAB and APK. The unsigned packages passed
bundletool validation, APK 16KB zipalign, original manifest/backup/legal
checks (20 legal files) and 155 unit tests in 34 suites.

No Android emulator/system image was present locally. Thus **no held
recipient runtime test yet**. On an independently available, disposable
test emulator with an appropriate ABI (and separately on a 16KB runtime),
add the existing release instrumentation staging block from the original
recipient workflow to the disposable copy, not to the distribution source.
Only use ephemeral local test signing, never the publisher key; then run
the existing `RecipientRelinkDeviceTest` via the managed-device
instrumentation task for the explicit recipient fixture. The test checks the
marker in the actual process ABI, invokes real JNI initialization, and opens
the app. Check the active process ABI/page size, instrumentation report,
and retain a distinct receipt. Test each supported ABI on an appropriate
runtime where available. This is still not a physical camera, hot-swap,
audio, background or endurance test. The default original unsigned artifact
and exact held unsigned artifact remain untouched. Do not install the fixture
on a user device or distribute it.
