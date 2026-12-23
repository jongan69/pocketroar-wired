import json
import pathlib
import re
import unittest
import xml.etree.ElementTree as ET

ROOT=pathlib.Path(__file__).resolve().parents[1]
class CryptoDependencyTests(unittest.TestCase):
    def test_matched_official_bouncy_castle_pins_and_runtime_inventory(self):
        expected={"bcpkix","bcprov","bctls","bcutil"}
        reviewed=json.loads((ROOT/"docs/runtime-license-inventory.json").read_text())
        items=[i for i in reviewed["components"] if i["coordinate"].startswith("org.bouncycastle:")]
        self.assertEqual({i["coordinate"] for i in items},
            {"org.bouncycastle:"+x+"-jdk15to18:1.87" for x in expected})
        self.assertTrue(all(i["licenseText"]=="licenses/BouncyCastle-1.87-LICENSE.md" for i in items))
        xml=ET.parse(ROOT/"gradle/verification-metadata.xml")
        ns={"v":"https://schema.gradle.org/dependency-verification"}
        found=[c for c in xml.findall(".//v:component",ns) if c.get("group")=="org.bouncycastle" and c.get("version")=="1.87"]
        self.assertEqual({c.get("name") for c in found},{x+"-jdk15to18" for x in expected})
        for c in found:
            artifacts=c.findall("v:artifact",ns)
            self.assertEqual({a.get("name") for a in artifacts},{c.get("name")+"-1.87."+ext for ext in ("jar","pom")})
            for a in artifacts:self.assertRegex(a.find("v:sha256",ns).get("value"),r"^[a-f0-9]{64}$")
        gradle=(ROOT/"app/build.gradle").read_text()
        self.assertIn("strictly '1.87'",gradle)
        self.assertIn("['bcpkix','bcprov','bctls','bcutil']",gradle)
if __name__=="__main__":unittest.main()
