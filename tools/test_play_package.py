import copy
import hashlib
import json
import pathlib
import struct
import tempfile
import unittest
import zipfile

from verify_play_package import (EXPECTED_ABIS, PACKAGE, REQUIRED_EVIDENCE, elf_loads, native_inventory,
                                 manifest_info, gate_approved, inspect_zip, backup_rule_contents, parse_aapt_backup_tree, pinned_uvc_bytes)
from play_draft import API, UPLOAD, PlayError, prepare_internal_draft

ROOT=pathlib.Path(__file__).resolve().parents[1]
AAR=ROOT/"app/libs/UVCAndroid-sony-bulk-patched.aar"
from play_manifest_test_fixture import XML

class PackageTests(unittest.TestCase):
    def test_actual_pinned_native_aar_all_four_abis_16k_load_alignment(self):
        with zipfile.ZipFile(AAR) as z:
            inventory=native_inventory(z,"jni/")
            self.assertEqual(len(inventory),20)
            self.assertEqual(set(abi for abi,_ in inventory),set(EXPECTED_ABIS))
            self.assertEqual(min(inventory.values()),16384)
            n="jni/arm64-v8a/libUVCCamera.so"
            data=bytearray(z.read(n))
            phoff=struct.unpack_from("<Q",data,32)[0]
            size,count=struct.unpack_from("<HH",data,54)
            for i in range(count):
                if struct.unpack_from("<I",data,phoff+i*size)[0]==1:
                    struct.pack_into("<Q",data,phoff+i*size+48,4096)
                    break
            with self.assertRaisesRegex(ValueError,"16 KB"):
                elf_loads(data,"arm64-v8a")
            with self.assertRaisesRegex(ValueError,"ABI"):
                elf_loads(z.read(n),"x86_64")

    def test_release_manifest_and_current_unapproved_gate(self):
        info=manifest_info(XML)
        self.assertEqual(info["versionCode"],2)
        for xml in [XML.replace('android:targetSdkVersion="36"','android:targetSdkVersion="35"'),
                    XML.replace('android:allowBackup="false"','android:allowBackup="true"'),
                    XML.replace('android:label="PocketRoar Wired"','android:label="PocketRoar Wired Lab"'),
                    XML.replace('<application ','<application android:debuggable="true" '),
                    XML.replace('<uses-feature','<uses-permission android:name="android.permission.MANAGE_EXTERNAL_STORAGE"/><uses-feature')]:
            with self.assertRaises(ValueError):
                manifest_info(xml)
        current=json.loads((ROOT/"docs/play-release-gate.json").read_text())
        with self.assertRaisesRegex(ValueError,"not approved"):
            gate_approved(current,info,2)
        approved={"schemaVersion":1,"ready":True,"versionCode":2,"versionName":"1.0.0","priceUsdCents":999,
                  "ownerApprovalReference":"synthetic owner approval","evidence":{k:{"passed":True,"reference":"synthetic"} for k in REQUIRED_EVIDENCE}}
        gate_approved(approved,info,2)
        for changed in [{"versionCode":1},{"versionName":"0.1.0-lab"},{"priceUsdCents":0},{"ownerApprovalReference":""},{"evidence":{}}]:
            with self.assertRaises(ValueError):
                gate_approved({**approved,**changed},info,2)
        with self.assertRaises(ValueError):
            gate_approved(approved,{**info,"label":"PocketRoar Wired Lab"},2)

    def test_exact_dual_source_and_private_typed_fgs_contract(self):
        expected=manifest_info(XML)
        self.assertEqual(expected,manifest_info(XML.replace('connectedDevice|camera|microphone','0x000000d0')))
        self.assertEqual(expected,manifest_info(XML.replace('connectedDevice|camera|microphone','microphone|connectedDevice|camera')))
        variants=[
            XML.replace('android.hardware.usb.host" android:required="false"','android.hardware.usb.host" android:required="true"'),
            XML.replace('android.hardware.camera.any" android:required="false"','android.hardware.camera.any" android:required="true"'),
            XML.replace('<uses-feature android:name="android.hardware.camera.autofocus" android:required="false"/>',''),
            XML.replace('android:glEsVersion="0x00020000"','android:glEsVersion="0x00010000"'),
            XML.replace('android.permission.FOREGROUND_SERVICE_MICROPHONE','android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION'),
            XML.replace('<uses-permission android:name="android.permission.POST_NOTIFICATIONS"/>',''),
            XML.replace('android:protectionLevel="signature"','android:protectionLevel="normal"'),
            XML.replace('android:dataExtractionRules="@xml/no_backup_rules"',''),
            XML.replace('@xml/no_backup_legacy','@xml/allow_backup'),
            XML.replace('android:exported="false"','android:exported="true"'),
            XML.replace('android:stopWithTask="true"','android:stopWithTask="false"'),
            XML.replace('connectedDevice|camera|microphone','connectedDevice|camera|microphone|mediaProjection'),
            XML.replace('connectedDevice|camera|microphone','0xd1'),
            XML.replace('<service android:name=".StreamForegroundService"','<service android:name=".OtherService"/><service android:name=".StreamForegroundService"'),
            XML.replace('android:foregroundServiceType="connectedDevice|camera|microphone"/>',
                        'android:foregroundServiceType="connectedDevice|camera|microphone"><intent-filter/></service>'),
        ]
        for xml in variants:
            with self.subTest(xml=xml),self.assertRaises(ValueError):
                manifest_info(xml)

    def test_explicit_backup_exclusions_match_exact_source_and_reject_missing_modes(self):
        rules=ROOT/"app/src/main/res/xml"
        legacy=(rules/"no_backup_legacy.xml").read_text()
        modern=(rules/"no_backup_rules.xml").read_text()
        backup_rule_contents(legacy,modern)
        for a,b in [(legacy.replace('domain="sharedpref"','domain="file"'),modern),
                    (legacy,modern.replace('<device-transfer>','<other-transfer>').replace('</device-transfer>','</other-transfer>')),
                    (legacy,modern.replace('<exclude domain="sharedpref"','<include domain="sharedpref"')),
                    (legacy,modern.replace('path="."','path="unrelated"'))]:
            with self.assertRaises(ValueError):
                backup_rule_contents(a,b)

    def test_compiled_backup_tree_rejects_unknown_or_duplicate_attributes(self):
        tree='E: full-backup-content (line=3)\n    E: exclude (line=4)\n      A: domain="root" (Raw: "root")\n      A: path="." (Raw: ".")'
        self.assertEqual('<full-backup-content><exclude domain="root" path="." /></full-backup-content>',
                         parse_aapt_backup_tree(tree))
        for bad in [tree+'\n      A: path="." (Raw: ".")',
                    tree+'\n    unknown directive',tree.replace('(Raw: "root")','(Raw: "/etc")'),tree.replace('(Raw: "root")','(Raw: "file")')]:
            with self.assertRaises(ValueError):
                parse_aapt_backup_tree(bad)

    def test_original_native_hashes_and_wrong_held_archive_fail_closed(self):
        hashes=pinned_uvc_bytes(AAR)
        self.assertEqual(len(hashes),20)
        self.assertTrue(all(len(x)==64 for x in hashes.values()))
        with self.assertRaisesRegex(ValueError,"Pinned held UVC AAR digest mismatch"):
            pinned_uvc_bytes(AAR,AAR)

    def test_synthetic_package_requires_exact_notices_and_no_lab_dex(self):
        with tempfile.TemporaryDirectory() as t:
            p=pathlib.Path(t)/"fixture.aab"
            with zipfile.ZipFile(AAR) as source:
                inventory=native_inventory(source,"jni/")
                def build(dex=b"synthetic",notice=b"notice"):
                    with zipfile.ZipFile(p,"w") as out:
                        for n in source.namelist():
                            if n.endswith(".so"):
                                out.writestr("base/lib/"+n.removeprefix("jni/"),source.read(n))
                        out.writestr("base/dex/classes.dex",dex)
                        out.writestr("base/assets/legal/notice",notice)
                build()
                result=inspect_zip(p,"base/",{"notice":b"notice"},inventory,["play-ci-lab-sentinel"])
                self.assertEqual(result["nativeEntries"],20)
                hashes=pinned_uvc_bytes(AAR)
                self.assertEqual(inspect_zip(p,"base/",{"notice":b"notice"},inventory,
                    ["play-ci-lab-sentinel"],hashes)["nativeEntries"],20)
                wrong=dict(hashes);wrong[next(iter(wrong))]="0"*64
                with self.assertRaisesRegex(ValueError,"exact selected AAR"):
                    inspect_zip(p,"base/",{"notice":b"notice"},inventory,["play-ci-lab-sentinel"],wrong)

                build(dex=b"play-ci-lab-sentinel")
                with self.assertRaisesRegex(ValueError,"leaked"):
                    inspect_zip(p,"base/",{"notice":b"notice"},inventory,["play-ci-lab-sentinel"])
                build(notice=b"changed")
                with self.assertRaisesRegex(ValueError,"notice"):
                    inspect_zip(p,"base/",{"notice":b"notice"},inventory,["play-ci-lab-sentinel"])

class DraftTests(unittest.TestCase):
    def fake(self, occupied=False, unexpected_upload=False, commit_timeout=False):
        calls=[]
        def call(method,url,body=None,content_type="application/json"):
            calls.append((method,url,body))
            if url==API+"/edits":
                return {"id":"synthetic"}
            if method=="GET":
                if url.endswith("/tracks/internal/releases"):
                    return {"releases":[]}
                if url.endswith("/bundles"):
                    return {"bundles":[]}
                return {"track":"internal","releases":[{"status":"completed"}]} if occupied else {"track":"internal"}
            if url.startswith(UPLOAD):
                return {"versionCode":99 if unexpected_upload else 2,"sha256":hashlib.sha256(b"synthetic-bundle").hexdigest()}
            if method=="PUT":
                return body
            if ":commit" in url and commit_timeout:
                raise PlayError("synthetic timeout")
            return {}
        return calls,call

    def test_internal_draft_only_payload_and_not_sent_for_review(self):
        calls,call=self.fake()
        result=prepare_internal_draft(call,b"synthetic-bundle",2,"1.0.0")
        self.assertEqual(result["status"],"draft-edit-committed");self.assertEqual(result["track"],"internal");self.assertFalse(result["sentForReview"]);self.assertEqual(result["signedBundleSha256"],hashlib.sha256(b"synthetic-bundle").hexdigest())
        put=[c for c in calls if c[0]=="PUT"]
        self.assertEqual(put[0][2]["releases"][0]["status"],"draft")
        self.assertTrue(calls[-1][1].endswith(":commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW&changesNotSentForReview=true"))
        self.assertFalse(any("/tracks/production" in c[1] for c in calls))

    def test_occupied_track_or_wrong_version_refuses_commit(self):
        for flags in [{"occupied":True},{"unexpected_upload":True}]:
            calls,call=self.fake(**flags)
            with self.assertRaises(PlayError):
                prepare_internal_draft(call,b"synthetic-bundle",2,"1.0.0")
            self.assertFalse(any(":commit" in c[1] for c in calls))
            self.assertEqual(calls[-1][0],"DELETE")
    def test_ambiguous_commit_no_retry_or_cleanup_after_commit_attempt(self):
        calls,call=self.fake(commit_timeout=True)
        with self.assertRaises(PlayError):
            prepare_internal_draft(call,b"synthetic-bundle",2,"1.0.0")
        self.assertEqual(sum(":commit" in c[1] for c in calls),1)
        self.assertFalse(any(c[0]=="DELETE" for c in calls))

if __name__=="__main__": unittest.main()
