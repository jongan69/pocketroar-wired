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

The application build includes these original notices and license files in its legal assets. This is necessary but does not constitute a complete binary-license audit: review the resolved runtime graph and corresponding source/relink requirements before release.
