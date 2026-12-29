#!/usr/bin/env python3
"""Fail-closed release identity and owner bootstrap checks (no credentials/API)."""
import argparse
import hashlib
import json
import pathlib
import re
import subprocess
import xml.etree.ElementTree as ET
from verify_play_package import ANDROID, PACKAGE, gate_approved, require

REQUIRED_TEST_BOOTSTRAP={"initial_console_upload","internal_track_configured","testing_access_configured"}
REQUIRED_CLOSED_BOOTSTRAP={"closed_track_configured"}
REQUIRED_PRODUCTION_BOOTSTRAP={"first_production_published","production_access_approved","closed_test_requirement_satisfied",
                               "merchant_and_policy_ready","production_artifact_runtime_qualified"}
ALL_OPERATIONS={"internal-draft","internal-activate","closed-promote","production-start","production-increase",
                "production-complete","production-halt"}

def canonical_digest(obj):
    return hashlib.sha256(json.dumps(obj,sort_keys=True,separators=(",",":"),ensure_ascii=False).encode()).hexdigest()

def sha(value):
    return isinstance(value,str) and re.fullmatch(r"[0-9a-f]{64}",value) is not None

def commit(value):
    return isinstance(value,str) and re.fullmatch(r"[0-9a-f]{40}",value) is not None

def version(value):
    return isinstance(value,int) and not isinstance(value,bool) and 2<=value<=2100000000

def track_config(config):
    i,c=config.get("internalTrack"),config.get("closedTrack")
    require(i in ("internal","qa"),"Owner must configure actual internal track id (internal or qa)")
    if c is not None:
        require(isinstance(c,str) and re.fullmatch(r"[A-Za-z0-9_-]{1,80}",c) and c.lower() not in {"internal","qa","production","beta"} and c!=i,"Invalid configured closed-testing track")
    return i,c

def bootstrap_approved(config,operation):
    require(operation in ALL_OPERATIONS and config.get("schemaVersion")==1 and config.get("enabled") is True and
            config.get("package")==PACKAGE,"Release automation disabled or wrong package")
    internal,closed=track_config(config)
    need=set(REQUIRED_TEST_BOOTSTRAP)
    if operation=="closed-promote" or operation.startswith("production-"):
        require(closed is not None,"Closed track must be created/configured by owner")
        need|=REQUIRED_CLOSED_BOOTSTRAP
    if operation.startswith("production-"):
        require(config.get("productionEnabled") is True,"Production automation disabled")
        need|=REQUIRED_PRODUCTION_BOOTSTRAP
    actual=config.get("bootstrap",{})
    require(all(isinstance(actual.get(k),dict) and actual[k].get("passed") is True and
                isinstance(actual[k].get("reference"),str) and actual[k]["reference"].strip() for k in need),
            "Missing real owner Console/bootstrap/eligibility evidence for operation")
    return internal,closed

def git(*args,root=pathlib.Path(".")):
    return subprocess.run(["git","-C",str(root),*args],check=True,capture_output=True,text=True).stdout.strip()

def source_release(root,tag,expected_commit,expected_version,require_head=False):
    require(commit(expected_commit) and version(expected_version) and isinstance(tag,str) and
            re.fullmatch(r"v\d+\.\d+\.\d+",tag),"Invalid immutable version/tag/commit")
    actual=git("rev-parse",f"refs/tags/{tag}^{{commit}}",root=root)
    require(actual==expected_commit,"Tag does not point to approved exact source commit")
    subprocess.run(["git","-C",str(root),"merge-base","--is-ancestor",actual,"refs/remotes/origin/main"],check=True)
    if require_head:
        require(git("rev-parse","HEAD",root=root)==actual,"Checked-out build source is not exact tag commit")
    gate=json.loads(git("show",actual+":docs/play-release-gate.json",root=root))
    gradle=git("show",actual+":app/build.gradle",root=root)
    source_manifest=ET.fromstring(git("show",actual+":app/src/main/AndroidManifest.xml",root=root))
    codes=re.findall(r"\bversionCode\s+(\d+)",gradle)
    names=re.findall(r"\bversionName\s+['\"]([^'\"]+)['\"]",gradle)
    require(len(codes)==len(names)==1,"Ambiguous configured release version")
    info={"versionCode":int(codes[0]),"versionName":names[0],"label":source_manifest.find("application").get(ANDROID+"label")}
    gate_approved(gate,info,expected_version)
    require(tag=="v"+info["versionName"],"Tag/version name mismatch")
    return {"package":PACKAGE,"tag":tag,"sourceCommit":actual,"versionCode":expected_version,"versionName":info["versionName"],
            "releaseGateSha256":canonical_digest(gate)}

def plan_receipt(identity,artifact_receipt,run_id):
    require(isinstance(run_id,str) and run_id.isdecimal(),"Missing CI run provenance")
    require(artifact_receipt.get("nativeCandidateHeld") is not True,
            "Held native candidate cannot qualify a production plan")
    manifest=artifact_receipt.get("manifest",{})
    require(manifest.get("package")==PACKAGE and manifest.get("versionCode")==identity["versionCode"] and
            manifest.get("versionName")==identity["versionName"] and manifest.get("targetSdk")==36 and
            artifact_receipt.get("unsigned") is True and artifact_receipt.get("storeReadyGateChecked") is True and
            artifact_receipt.get("bundleRequests16KB") is True and artifact_receipt.get("apkZipalign16KB") is True and
            sha(artifact_receipt.get("aabSha256")),"Actual qualified unsigned AAB receipt required")
    result={"schemaVersion":1,"recordType":"unsigned-release-plan","source":identity,"ciRunId":run_id,
            "unsignedAabSha256":artifact_receipt["aabSha256"],"packageVerificationSha256":canonical_digest(artifact_receipt),
            "distributionAuthorized":False}
    return {**result,"planSha256":canonical_digest(result)}

def main():
    p=argparse.ArgumentParser()
    p.add_argument("--operation",choices=sorted(ALL_OPERATIONS),required=True)
    p.add_argument("--config",type=pathlib.Path,default=pathlib.Path("docs/play-release-automation.json"))
    p.add_argument("--tag",required=True)
    p.add_argument("--commit",required=True)
    p.add_argument("--version-code",type=int,required=True)
    p.add_argument("--require-head",action="store_true")
    p.add_argument("--package-receipt",type=pathlib.Path)
    p.add_argument("--ci-run-id")
    args=p.parse_args()
    identity=source_release(pathlib.Path("."),args.tag,args.commit,args.version_code,args.require_head)
    # Read-only release-plan CI may verify a candidate without enabling
    # account permissions. Mutation workflows require separate bootstrap.
    if args.package_receipt:
        print(json.dumps(plan_receipt(identity,json.loads(args.package_receipt.read_text()),args.ci_run_id),sort_keys=True))
    else:
        internal,closed=bootstrap_approved(json.loads(args.config.read_text()),args.operation)
        print(json.dumps({**identity,"operation":args.operation,"internalTrack":internal,"closedTrack":closed},sort_keys=True))




def production_candidate_approved(config,identity,signed_sha,operation,expected_bps):
    if not operation.startswith("production-"):
        return
    q=config.get("productionQualification",{})
    require(q.get("versionCode")==identity.get("versionCode") and q.get("sourceCommit")==identity.get("sourceCommit") and
            q.get("signedBundleSha256")==signed_sha and sha(signed_sha),"Production candidate qualification not bound to exact signed release")
    for key in ("closedCandidateEvidence","playGeneratedArtifactEvidence"):
        e=q.get(key,{})
        require(e.get("passed") is True and isinstance(e.get("reference"),str) and e["reference"].strip(),"Missing exact closed-test/Play-generated runtime evidence")
    if operation in ("production-increase","production-complete"):
        e=q.get("rolloutHealthEvidence",{})
        require(q.get("lastVerifiedRolloutBps")==expected_bps and e.get("passed") is True and
                isinstance(e.get("reference"),str) and e["reference"].strip(),"Missing exact observed staged-rollout health approval")

if __name__=="__main__":
    main()
