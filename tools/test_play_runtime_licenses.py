import json
import pathlib
import tempfile
import unittest
from verify_play_package import verify_runtime_legal, sha256

class RuntimeLegalTests(unittest.TestCase):
    def test_exact_component_original_text_and_pinned_artifact(self):
        with tempfile.TemporaryDirectory() as t:
            root=pathlib.Path(t);(root/"docs").mkdir();(root/"gradle").mkdir()
            runtime=root/"runtime";(runtime/"texts").mkdir(parents=True)
            coord="org.example:example:1";h=sha256(b"original license text");digest=sha256(b"original artifact")
            (runtime/"texts"/(h+".txt")).write_bytes(b"original license text")
            manifest={"schemaVersion":1,"components":[{"coordinate":coord,"license":"MIT","source":"https://example.org"}]}
            (root/"docs/runtime-license-inventory.json").write_text(json.dumps(manifest))
            (root/"gradle/verification-metadata.xml").write_text(
                '<?xml version="1.0"?><verification-metadata xmlns="https://schema.gradle.org/dependency-verification">'
                '<components><component group="org.example" name="example" version="1"><artifact name="example-1.jar">'
                '<sha256 value="'+digest+'"/></artifact></component></components></verification-metadata>')
            record={**manifest["components"][0],"metadataOnly":False,"artifacts":[{"file":"example-1.jar","sha256":digest,
                "notices":[{"entry":"META-INF/LICENSE.txt","sha256":h}]}]}
            index={"schemaVersion":1,"components":[record],"textSha256":[h]}
            p=runtime/"index.json"
            def verify():p.write_text(json.dumps(index));return verify_runtime_legal(root,runtime)
            self.assertEqual(verify()["runtime/texts/"+h+".txt"],b"original license text")
            record["artifacts"][0]["sha256"]="0"*64
            with self.assertRaisesRegex(ValueError,"Unpinned"):verify()
            record["artifacts"][0]["sha256"]=digest
            (runtime/"texts"/(h+".txt")).write_bytes(b"tampered")
            with self.assertRaisesRegex(ValueError,"altered"):verify()
            (runtime/"texts"/(h+".txt")).write_bytes(b"original license text")
            record["artifacts"][0]["notices"]=[]
            with self.assertRaisesRegex(ValueError,"Missing original"):verify()
            index["components"]=[]
            with self.assertRaisesRegex(ValueError,"coverage mismatch"):verify()
            # Exact upstream release source text can cover license-less jars.
            index["components"]=[record];index["textSha256"]=[]
            (runtime/"texts"/(h+".txt")).unlink()
            (root/"licenses").mkdir()
            path=root/"licenses/exact.txt";path.write_bytes(b"upstream original")
            for item in (manifest["components"][0],record):
                item.update(licenseText="licenses/exact.txt",licenseTextSha256=sha256(path.read_bytes()),
                            licenseSource="https://example.org/tag/1/LICENSE.txt")
            (root/"docs/runtime-license-inventory.json").write_text(json.dumps(manifest))
            # An independent original NOTICE must still exist somewhere in real graph.
            with self.assertRaisesRegex(ValueError,"No original runtime notices"):verify()
            path.write_bytes(b"altered")
            with self.assertRaisesRegex(ValueError,"authoritative license text"):verify()
if __name__=="__main__":unittest.main()
