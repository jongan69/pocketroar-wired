import hashlib
import json
import pathlib
import unittest
import xml.etree.ElementTree as ET

ROOT=pathlib.Path(__file__).resolve().parents[1]
VENDOR=ROOT/"third_party/rootencoder"
GROUP="com.github.pedroSG94.RootEncoder"
VERSION="2.8.2"
NS={"v":"https://schema.gradle.org/dependency-verification"}
EXPECTED={
    "common":("14670710fa8f402adf584973037633458321286dfc48c64e5eb1ad4817b96b65",
              "bee4dfd0c23f0ba8d6e40ebc5af37706e9c827b197a6eae2ac31885938dc1219"),
    "rtmp":("9a91f1bccab08fd0cde1dc9435eabbc6f7c543300e28f42737d8b51827c3ee38",
            "b53e5f171f333f407233e7097b93d7f412897eb0870c4cafa46e453a52b5248f"),
}
def sha(path): return hashlib.sha256(path.read_bytes()).hexdigest()

class RootEncoderVendorTest(unittest.TestCase):
    def test_exact_vendor_and_gradle_locks(self):
        verification=ET.parse(ROOT/"gradle/verification-metadata.xml").getroot()
        actual_files={p.relative_to(VENDOR).as_posix() for p in VENDOR.rglob("*") if p.is_file()}
        expected_files={"PROVENANCE.json"}
        for module,(aar_hash,metadata_hash) in EXPECTED.items():
            directory=VENDOR/"maven"/GROUP.replace(".","/")/module/VERSION
            aar=directory/f"{module}-{VERSION}.aar"
            model=directory/f"{module}-{VERSION}.module"
            for path,h in [(aar,aar_hash),(model,metadata_hash)]:
                expected_files.add(path.relative_to(VENDOR).as_posix())
                self.assertEqual(h,sha(path))
                components=verification.findall(f".//v:component[@group='{GROUP}'][@name='{module}'][@version='{VERSION}']",NS)
                self.assertEqual(1,len(components))
                entries=components[0].findall(f"v:artifact[@name='{path.name}']/v:sha256",NS)
                self.assertEqual([h],[e.attrib["value"] for e in entries])
            for variant in json.loads(model.read_text())["variants"]:
                self.assertEqual(1,len(variant["files"]))
                self.assertEqual(aar_hash,variant["files"][0]["sha256"])
        self.assertEqual(expected_files,actual_files)

    def test_exclusive_route_strict_probe_and_provenance(self):
        settings=(ROOT/"settings.gradle").read_text()
        self.assertIn('url = uri("third_party/rootencoder/maven")',settings)
        self.assertIn("exclusiveContent",settings)
        for name in EXPECTED:
            self.assertEqual(1,settings.count(f'includeModule("{GROUP}", "{name}")'))
        probe=(ROOT/"app/src/androidTest/java/com/pocketroar/wired/DeviceStatusDeviceTest.java").read_text()
        self.assertIn("RootEncoderLoggingDeviceProbe.requireNoLeaks();",probe)
        self.assertNotIn("RootEncoderLoggingDeviceProbe.characterize();",probe)
        provenance=json.loads((VENDOR/"PROVENANCE.json").read_text())
        self.assertEqual(51301236051,provenance["qualifiedRun"])
        self.assertEqual(17648098780,provenance["qualifiedArtifact"])
        self.assertEqual("Apache-2.0",provenance["license"])
        self.assertEqual(provenance["sourcePatchSha256"],sha(ROOT/provenance["sourcePatch"]))
        self.assertEqual(provenance["sourceSpecSha256"],sha(ROOT/"docs/patches/rootencoder-2.8.2-redact-rtmp-logs.json"))
        self.assertTrue((ROOT/provenance["licenseSource"]).is_file())
        self.assertFalse(provenance["qualification"]["physicalCameraQualified"])
        self.assertFalse(provenance["qualification"]["publicProviderQualified"])
