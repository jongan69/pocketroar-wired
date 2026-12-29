import copy
import hashlib
import unittest

from qualify_internal_candidate import qualify
from verify_play_package import EXPECTED_ABIS, PACKAGE, REQUIRED_EVIDENCE, gate_approved
from play_release_identity import plan_receipt

class InternalCandidateTests(unittest.TestCase):
    def setUp(self):
        self.bundle=b"fixture only"
        inventory={"abis":sorted(EXPECTED_ABIS),"nativeEntries":20,"minNativeAlignment":16384,"legalFiles":11,"dexFiles":2}
        self.receipt={"manifest":{"package":PACKAGE,"versionCode":2,"versionName":"0.1.0-internal",
            "label":"PocketRoar Wired","targetSdk":36},"aab":inventory,"apk":dict(inventory),
            "aabSha256":hashlib.sha256(self.bundle).hexdigest(),"unsigned":True,
            "storeReadyGateChecked":False,"releaseGateReady":False,"bundleRequests16KB":True,"apkZipalign16KB":True}
    def candidate(self,receipt=None,bundle=None,code=2,name="0.1.0-internal",source="a"*40,run="123"):
        return qualify(receipt if receipt is not None else self.receipt,
             bundle if bundle is not None else self.bundle,code,name,source,run)
    def test_internal_receipt_is_not_signing_or_distribution_permission(self):
        result=self.candidate()
        self.assertEqual(result["recordType"],"unsigned-internal-candidate")
        for k in ("distributionAuthorized","signingAuthorized","productionReady"):self.assertIs(result[k],False)
        self.assertIn("native_license_corresponding_source_relink_and_dependencies_reviewed",result["distributionPrerequisites"])
    def test_reject_wrong_bytes_version_source_or_prod_identity(self):
        for kwargs in ({"bundle":b"corrupt"},{"code":1},{"code":True},{"name":"0.1.0-lab"},
            {"name":"0.1.0"},{"source":"wrong"},{"run":""}):
            with self.subTest(kwargs=kwargs),self.assertRaises(ValueError):self.candidate(**kwargs)
    def test_reject_unverified_security_and_inventory(self):
        for k in ("unsigned","bundleRequests16KB","apkZipalign16KB","storeReadyGateChecked","releaseGateReady"):
            bad=copy.deepcopy(self.receipt);bad[k]=not bad[k]
            with self.subTest(k=k),self.assertRaises(ValueError):self.candidate(receipt=bad)
        bad=copy.deepcopy(self.receipt);bad["nativeCandidateHeld"]=True
        with self.assertRaisesRegex(ValueError,"Held native candidate"):self.candidate(receipt=bad)
        bad=copy.deepcopy(self.receipt);bad["aab"]["abis"]=["arm64-v8a"]
        with self.assertRaises(ValueError):self.candidate(receipt=bad)
    def test_old_strict_production_identity_still_rejects_internal(self):
        manifest=self.receipt["manifest"]
        fake={"schemaVersion":1,"ready":True,"priceUsdCents":999,"versionCode":2,
              "versionName":manifest["versionName"],"ownerApprovalReference":"synthetic",
              "evidence":{k:{"passed":True,"reference":"synthetic"} for k in REQUIRED_EVIDENCE}}
        with self.assertRaisesRegex(ValueError,"Lab/pre-release"):gate_approved(fake,manifest,2)
        with self.assertRaisesRegex(ValueError,"Actual qualified unsigned AAB receipt"):
            plan_receipt({"versionCode":2,"versionName":"0.1.0-internal"},self.receipt,"123")
if __name__=="__main__":unittest.main()
