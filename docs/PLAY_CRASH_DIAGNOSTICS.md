# Play crash diagnostics: exact release evidence

The initial internal bundle, `0.1.0-internal` (version code 2), was built
from PocketRoar Wired commit `2625a7630401ac85edbe9dc411f53ed32f007a77`,
unsigned SHA-256
`3df4814a0abe27528585818beb4f80a27389f0f27690ae1d30009a78bf75caa5`.
The owner-only signed package contains exactly the same unsigned payload
entries. No mapping or native debug-symbol upload is implied by this record.

* The release build does not enable R8/ProGuard minification; no
  `proguard.map` exists in the actual AAB metadata. A missing mapping
  warning is expected for this version; do not generate a dummy file.
  This does not promise that every third-party Java dependency is unobfuscated.
* All 20 native ELF libraries in the AAB (four ABIs, five libraries per
  ABI) exactly match the reviewed local UVCAndroid AAR. Every object has
  a distinct GNU build ID and dynamic export symbol table, but none
  contains a full static symbol table or DWARF source/line information.
  There is no embedded native debug metadata. The exact corresponding
  SDK source revision listed in [recipient rebuild](RECIPIENT_NATIVE_REBUILD.md)
  contains the pinned AAR and source/build recipe, not a verified
  unstripped counterpart. Do not upload symbols from a different
  binary or from an edited recipient-relink build.

The package verification job now inventories each actual native object
and optional embedded debug metadata (not merely file names), including
its build ID, ABI, payload hash and available symbol/DWARF section
flags. Unknown/mismatched/empty stripped debug companions fail closed.
This is an auditable availability receipt, not a claim of full source
symbolication. To inspect an already-built exact package locally:

    python3 tools/play_symbol_inventory.py --aab /private/path/to/app-release.aab

For a future source-qualified native dependency update, archive genuine
unstripped objects in the same build that produces the stripped shipping
AAR. Independently compare the exact ABI/build IDs and verify the stripped
output against the shipping bytes before supplying them. Capture actual
R8 mapping files only if minification is intentionally enabled. Do not
change a tested runtime or obfuscation policy merely to silence a Console
warning. If the genuine native symbols become available, the
[Android Gradle Plugin symbol configuration](https://developer.android.com/build/include-native-symbols)
can automatically package them for the corresponding AAB. AGP cannot
recover metadata from pre-stripped dependencies. No symbols archive has
been generated or uploaded for v2.

[Play Console crash stack trace guidance](https://support.google.com/googleplay/android-developer/answer/9848633)
requires matching files for the relevant app version.
