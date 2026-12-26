import pathlib
import tempfile
import unittest
import zipfile

from play_symbol_inventory import MAPPING_PATH, SYMBOL_PREFIX, inventory

ROOT = pathlib.Path(__file__).resolve().parents[1]
AAR = ROOT / "app/libs/UVCAndroid-sony-bulk-patched.aar"


class SymbolInventoryTests(unittest.TestCase):
    def fixture(self, p, extra=None):
        with zipfile.ZipFile(AAR) as source, zipfile.ZipFile(p, "w") as out:
            for n in source.namelist():
                if n.endswith(".so"):
                    out.writestr("base/lib/" + n.removeprefix("jni/"), source.read(n))
            for name, body in (extra or {}).items():
                out.writestr(name, body)

    def test_actual_pinned_libraries_stripped_but_have_unique_build_ids(self):
        with tempfile.TemporaryDirectory() as d:
            p = pathlib.Path(d) / "fixture.aab"
            self.fixture(p)
            report = inventory(p)
            self.assertFalse(report["embeddedMappingPresent"])
            self.assertEqual(report["nativeLibraries"], 20)
            self.assertEqual(report["nativeLibrariesWithMatchingDebugMetadata"], 0)
            self.assertEqual(report["nativeLibrariesWithEmbeddedSymbolTable"], 0)
            self.assertEqual(report["nativeLibrariesWithEmbeddedDwarf"], 0)
            self.assertEqual(len({r["buildId"] for r in report["native"]}), 20)
            self.assertTrue(all(r["dynamicSymbols"] for r in report["native"]))

    def test_mismatched_or_stripped_symbol_files_rejected(self):
        with tempfile.TemporaryDirectory() as d, zipfile.ZipFile(AAR) as a:
            p = pathlib.Path(d) / "fixture.aab"
            name = SYMBOL_PREFIX + "arm64-v8a/libuvc.so.sym"
            for source, error in (("jni/arm64-v8a/libusb1.0.so", "mismatch"),
                                  ("jni/arm64-v8a/libuvc.so", "stripped"),
                                  ("jni/x86/libuvc.so", "mismatch")):
                self.fixture(p, {name: a.read(source)})
                with self.assertRaisesRegex(ValueError, error):
                    inventory(p)
            self.fixture(p, {MAPPING_PATH: b""})
            with self.assertRaisesRegex(ValueError, "Empty"):
                inventory(p)


if __name__ == "__main__":
    unittest.main()
