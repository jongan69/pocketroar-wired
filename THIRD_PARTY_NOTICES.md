# Third-party notices

RootEncoder 2.8.2 (Apache-2.0; Wired log-redacted common and RTMP modules), UVCAndroid (Apache-2.0 upstream), AndroidX libraries, and build/test tooling. See bundled upstream license texts under `licenses/`.

The two modified RootEncoder 2.8.2 modules are derived from the [exact upstream tag](https://github.com/pedroSG94/RootEncoder/tree/2.8.2), with only credential-bearing logging removed or reduced to fixed events. The [source-only patch](docs/patches/rootencoder-2.8.2-redact-rtmp-logs.patch), [exact provenance and binary hashes](third_party/rootencoder/PROVENANCE.json), and [Apache-2.0 license](licenses/RootEncoder-Apache-2.0.txt) accompany those modules. The remaining RootEncoder modules and transitive metadata are preserved. The exclusive local Maven route and strict Gradle verification prevent fallback to the vulnerable original common/RTMP binaries. This is not a provider or physical-camera certification.

The Android engineering build reuses the Sony-specific modified UVCAndroid binary from [expo-sony-camera, b789e93](https://github.com/jongan69/expo-sony-camera/tree/b789e93cb6cbcd4a0e5528e82da58c964de567a1), derived from UVCAndroid upstream revision fcdae5f9a194e2111d57019176b53470a120415b. Its [corresponding modified source](https://github.com/jongan69/expo-sony-camera/tree/b789e93cb6cbcd4a0e5528e82da58c964de567a1/third_party/UVCAndroid), original notices and reproduction tooling are available at that revision. SHA-256 verification is part of the build. Native and transitive components have separate obligations. The AAR contains dynamically linked native libraries for each supported ABI. Corresponding source and reproducible build scripts remain available at the exact public revision linked above, including the libusb and libuvc native source trees. Preserve their license terms, notices, and ability to rebuild or replace the LGPL component. The repository's MIT license applies only to original Wired code, not these dependencies. The exact component and notice review is a required gate before any APK distribution.

| Bundled component | License information |
|---|---|
| RootEncoder (including modified common/RTMP) | [Apache 2.0](licenses/RootEncoder-Apache-2.0.txt) |
| UVCAndroid | [Apache 2.0](licenses/UVCAndroid-Apache-2.0.txt) |
| libusb | [LGPL 2.1](licenses/libusb-LGPL-2.1.txt) |
| libuvc | [BSD](licenses/libuvc-BSD.txt) |
| libjpeg-turbo | [License bundle](licenses/libjpeg-turbo/LICENSE.md), [IJG README](licenses/libjpeg-turbo/README.ijg) |
| libyuv | [BSD-style](licenses/libyuv-LICENSE.txt), [patent grant](licenses/libyuv-PATENTS.txt) (official upstream) |
| RapidJSON | [MIT and bundled notices](licenses/rapidjson-MIT.txt) |
| Hutool Core 5.8.35 | [Mulan PSL v2](licenses/Hutool-Mulan-PSL-2.0.txt), [exact upstream source](https://github.com/dromara/hutool/tree/ced8bf817ab4448e9b1162af6ce697cef8640827) |

This software is based in part on the work of the Independent JPEG Group. No third-party contributor endorses PocketRoar. Do not infer physical certification for the new handset from the upstream Samsung test.

No portions of either competing Android app were copied. Brand and platform names describe compatibility only.

The application build includes these original notices and license files in its
legal assets, with a local Open-source notices screen. The actual resolved
release runtime graph is enumerated in [runtime-license-inventory.json](docs/runtime-license-inventory.json),
with exact Maven coordinates, license families, and upstream sources (85
selected entries including metadata/BOM modules for this candidate).
The build compares the actual graph against that inventory, collects
original LICENSE/NOTICE/COPYING/copyright/third-party text from the actual
resolved strictly hash-pinned JARs/AARs and nested Java archives, and
deduplicates these by SHA256 with provenance per artifact. The exact index
and text hashes are packaged and checked independently in the release APK
and AAB. AndroidX, Kotlin, Kotlinx, Ktor, Guava, SLF4J and Bouncy Castle
are explicit runtime dependencies, not assumed covered by the RootEncoder
notice. The exact original upstream release license is bundled for SLF4J and Bouncy
Castle even when their runtime JAR omits it; the Apache and Mulan license
texts are bundled alongside all original artifact notices discovered.
Exact upstream license provenance: [Bouncy Castle 1.87](https://github.com/bcgit/bc-java/blob/r1rv87/LICENSE.md)
Git blob 1f0172c5b42e09e809d0c43f4c8393fdd1ade4f5 and [SLF4J 2.0.18](https://github.com/qos-ch/slf4j/blob/v_2.0.18/LICENSE.txt)
Git blob 1a3d053237bec66cfaee6cd674f0678a7f7d5aa2; actual file SHA-256 bound to every mapped component. Native UVC is separately pinned with [corresponding
source and recipient rebuild](docs/RECIPIENT_NATIVE_REBUILD.md).
This technical inventory and packaging proof is not legal certification;
review distribution terms, applicability and source availability before
distribution and whenever dependencies change.

The separate, locally selected unsigned [held UVC all-ABI candidate](docs/RECIPIENT_NATIVE_REBUILD.md#held-all-abi-uvc-15-candidate-separate-unsigned-engineering-lane)
uses the same original UVC source plus three explicitly published patches;
only the eight libuvc/libUVCCamera objects are replaced. Its exact artifact and
source provenance is independently pinned; the default AAR is unchanged.
The LGPL libusb objects are byte-identical, and source/replacement rights
remain available. This is engineering evidence, not a binary-distribution
or physical-camera approval.
