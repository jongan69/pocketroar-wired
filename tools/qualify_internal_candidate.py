#!/usr/bin/env python3
"""Unsigned internal-candidate evidence only; cannot authorize distribution."""
import argparse
import json
import pathlib
import re
import subprocess

from verify_play_package import PACKAGE, EXPECTED_ABIS, require, sha256
from play_release_identity import canonical_digest, commit

BLOCKERS = (
    "owner_reviews_exact_internal_candidate_and_limitations",
    "native_license_corresponding_source_relink_and_dependencies_reviewed",
    "runtime_privacy_and_actual_data_safety_reviewed",
    "owner_upload_key_and_play_app_signing",
    "first_bundle_manually_uploaded_in_play_console",
    "actual_internal_track_and_testers_configured",
)

def qualify(package_receipt, candidate_bytes, expected_code, expected_name, source, ci_run):
    require(commit(source) and isinstance(ci_run, str) and ci_run.isdecimal(),
            "Exact candidate source and CI provenance required")
    require(type(expected_code) is int and 2 <= expected_code <= 2100000000 and
            isinstance(expected_name,str) and re.fullmatch(r"\d+\.\d+\.\d+-internal(?:\.\d+)?", expected_name),
            "Use a dedicated internal-only version, never a production tag or debug lab")
    manifest=package_receipt.get("manifest",{})
    require(manifest=={"package":PACKAGE,"versionCode":expected_code,"versionName":expected_name,
                      "label":"PocketRoar Wired","targetSdk":36}, "Wrong exact internal candidate manifest")
    require(package_receipt.get("nativeCandidateHeld") is not True,
            "Held native candidate cannot qualify Play internal distribution")
    require(package_receipt.get("unsigned") is True and
            package_receipt.get("storeReadyGateChecked") is False and
            package_receipt.get("releaseGateReady") is False and
            package_receipt.get("bundleRequests16KB") is True and
            package_receipt.get("apkZipalign16KB") is True and
            bool(candidate_bytes) and package_receipt.get("aabSha256")==sha256(candidate_bytes),
            "Unsigned, nonproduction, 16 KB, exact AAB evidence required")
    for kind in ("aab","apk"):
        inventory=package_receipt.get(kind,{})
        require(inventory.get("abis")==sorted(EXPECTED_ABIS) and
                type(inventory.get("nativeEntries")) is int and inventory["nativeEntries"]>=20 and
                type(inventory.get("minNativeAlignment")) is int and inventory["minNativeAlignment"]>=16384 and
                type(inventory.get("legalFiles")) is int and inventory["legalFiles"]>=11 and
                type(inventory.get("dexFiles")) is int and inventory["dexFiles"]>0,
                "Incomplete exact native/package evidence")
    require(package_receipt["aab"]==package_receipt["apk"],"Packaged native/notice evidence mismatch")
    result={"schemaVersion":1,"recordType":"unsigned-internal-candidate",
            "sourceCommit":source,"ciRunId":ci_run,"manifest":manifest,
            "unsignedAabSha256":package_receipt["aabSha256"],
            "packageVerificationSha256":canonical_digest(package_receipt),
            "distributionAuthorized":False,"signingAuthorized":False,
            "productionReady":False,"notEvidenceOf":["physical camera reliability","native license compliance",
              "Google Play-generated APK runtime","actual Console upload","Play testing eligibility"],
            "distributionPrerequisites":list(BLOCKERS)}
    return {**result,"receiptSha256":canonical_digest(result)}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--package-receipt",required=True,type=pathlib.Path)
    p.add_argument("--aab",required=True,type=pathlib.Path)
    p.add_argument("--version-code",required=True,type=int)
    p.add_argument("--version-name",required=True)
    p.add_argument("--source-commit",required=True)
    p.add_argument("--ci-run-id",required=True)
    a=p.parse_args()
    head=subprocess.run(["git","rev-parse","HEAD"],text=True,capture_output=True,check=True).stdout.strip()
    require(head==a.source_commit,"Build checkout not exact requested source commit")
    print(json.dumps(qualify(json.loads(a.package_receipt.read_text()),a.aab.read_bytes(),
         a.version_code,a.version_name,a.source_commit,a.ci_run_id),sort_keys=True))

if __name__=="__main__": main()
