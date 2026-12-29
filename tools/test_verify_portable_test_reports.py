import tempfile
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET
from verify_portable_test_reports import EXPECTED, verify_reports


class PortableReportsTest(unittest.TestCase):
    def result(self, directory, keys, bad=None, name="TEST-device.xml"):
        root = ET.Element("testsuite")
        for key in keys:
            testcase = ET.SubElement(root, "testcase", classname=key[0], name=key[1])
            if bad and key == bad[0]:
                ET.SubElement(testcase, bad[1])
        ET.ElementTree(root).write(directory / name)

    def test_exact_three_pass(self):
        with tempfile.TemporaryDirectory() as d:
            p = Path(d); self.result(p, EXPECTED)
            self.assertEqual(verify_reports(p), 3)

    def test_missing_portrait_rejected(self):
        with tempfile.TemporaryDirectory() as d:
            p = Path(d)
            landscape_only = {key for key in EXPECTED if not key[1].startswith("portrait")}
            self.assertEqual(len(landscape_only), 2)
            self.result(p, landscape_only)
            with self.assertRaises(ValueError):
                verify_reports(p)

    def test_empty_missing_duplicate_and_unexpected_fail(self):
        keys = sorted(EXPECTED)
        for supplied in ([], keys[:1], keys + keys[:1], keys + [("unexpected", "networkTest")]):
            with self.subTest(supplied=supplied), tempfile.TemporaryDirectory() as d:
                p = Path(d); self.result(p, supplied)
                with self.assertRaises(ValueError):
                    verify_reports(p)

    def test_zero_reports_rejected(self):
        with tempfile.TemporaryDirectory() as d:
            with self.assertRaises(ValueError):
                verify_reports(Path(d))

    def test_skipped_failure_error_rejected(self):
        keys = sorted(EXPECTED)
        for tag in ("skipped", "failure", "error"):
            with self.subTest(tag=tag), tempfile.TemporaryDirectory() as d:
                p = Path(d); self.result(p, keys, bad=(keys[0], tag))
                with self.assertRaises(ValueError):
                    verify_reports(p)

    def test_duplicate_across_reports_rejected(self):
        with tempfile.TemporaryDirectory() as d:
            p = Path(d);self.result(p, EXPECTED);self.result(p, EXPECTED, name="TEST-duplicate.xml")
            with self.assertRaises(ValueError):
                verify_reports(p)


if __name__ == "__main__":
    unittest.main()
