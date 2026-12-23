#!/usr/bin/env python3
"""Owner-operated, protected-CI internal draft upload only. No rollout API."""
import argparse
import hashlib
import json
import os
import pathlib
import urllib.error
import urllib.parse
import urllib.request
from verify_play_package import PACKAGE, gate_approved, manifest_info
from play_release_identity import bootstrap_approved, source_release, sha, plan_receipt
from play_track_state import track_digest, tracks_equal

API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/" + PACKAGE
UPLOAD = "https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/" + PACKAGE

class PlayError(RuntimeError):
    pass

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise PlayError("Unexpected Play API redirect; refusing credential forwarding")

def transport(token):
    if not token:
        raise PlayError("Missing short-lived Play OAuth access token")
    opener = urllib.request.build_opener(NoRedirect())
    def call(method, url, body=None, content_type="application/json"):
        if not (url.startswith(API+"/") or url.startswith(UPLOAD+"/")):
            raise PlayError("Unexpected Play API destination")
        if body is not None and not isinstance(body, bytes):
            body = json.dumps(body).encode()
        req = urllib.request.Request(url, data=body, method=method,
            headers={"Authorization":"Bearer "+token,"Content-Type":content_type,"Accept":"application/json"})
        try:
            with opener.open(req, timeout=150) as response:
                raw=response.read(2_000_000)
                return json.loads(raw) if raw else {}
        except urllib.error.HTTPError as e:
            # Provider body may contain account data; report status only.
            raise PlayError("Play API HTTP "+str(e.code)) from None
        except (urllib.error.URLError,TimeoutError) as e:
            raise PlayError("Play API request failed; inspect Console before retry") from None
    return call

def prepare_internal_draft(call, signed_bundle, expected_version, name, internal_track="internal", previous_version=0, expected_target_digest=None):
    if (not isinstance(expected_version,int) or expected_version<2 or not signed_bundle or not name or
            internal_track not in ("internal","qa") or not isinstance(previous_version,int) or not 0<=previous_version<expected_version):
        raise PlayError("Unqualified bundle version")
    signed_sha=hashlib.sha256(signed_bundle).hexdigest()
    # Explicit lifecycle preflight before opening an edit. Permit our exact
    # existing draft as an idempotent replay, never displace other pending work.
    lifecycle=call("GET",API+"/tracks/"+internal_track+"/releases")
    summaries=lifecycle.get("releases",[])
    if not isinstance(summaries,list) or len(summaries)>=20:
        raise PlayError("Internal lifecycle inventory missing or truncated")
    for r in summaries:
        if r.get("track")!=internal_track or not isinstance(r.get("activeArtifacts"),list):
            raise PlayError("Malformed internal lifecycle evidence")
        if r.get("releaseLifecycleState")=="RELEASE_LIFECYCLE_STATE_PUBLISHED":
            continue
        if (r.get("activeArtifacts")!=[{"versionCode":expected_version}] or
                r.get("releaseLifecycleState") not in {"RELEASE_LIFECYCLE_STATE_DRAFT","RELEASE_LIFECYCLE_STATE_NOT_SENT_FOR_REVIEW"}):
            raise PlayError("Other pending internal release; reconcile first")
    edit=None
    committed=False
    commit_attempted=False
    try:
        created=call("POST",API+"/edits",{})
        edit=created.get("id")
        if not isinstance(edit,str) or not edit or not all(c.isalnum() or c in "-_" for c in edit):
            raise PlayError("Invalid edit id")
        base=API+"/edits/"+edit
        existing=call("GET",base+"/tracks/"+internal_track)
        if existing.get("track")!=internal_track or not isinstance(existing.get("releases",[]),list):
            raise PlayError("Unexpected internal track state")
        releases=existing.get("releases",[])
        bundles=call("GET",base+"/bundles").get("bundles",[])
        if not isinstance(bundles,list):raise PlayError("Malformed current bundle inventory")
        same=[b for b in bundles if b.get("versionCode")==expected_version]
        if len(same)>1 or same and same[0].get("sha256","").lower()!=signed_sha:
            raise PlayError("Existing version code has different bundle digest")
        target=[r for r in releases if r.get("versionCodes")==[str(expected_version)]]
        if target:
            if len(target)!=1 or target[0].get("status")!="draft" or not same:
                raise PlayError("Existing target version is not the exact draft")
            call("DELETE",base);edit=None
            return {"package":PACKAGE,"track":internal_track,"status":"already-draft","versionCode":expected_version,
                    "signedBundleSha256":signed_sha,"observedTargetDigest":track_digest(existing),"sentForReview":False}
        # Preserve the exact former completed internal test release when
        # staging an update. Reject arbitrary multiple releases or partial/halted work.
        if not ((not releases and previous_version==0) or (len(releases)==1 and
                releases[0].get("versionCodes")==[str(previous_version)] and releases[0].get("status")=="completed" and previous_version>0)):
            raise PlayError("Internal track changed or occupied by unexpected release")
        if releases and not any(r.get("activeArtifacts")==[{"versionCode":previous_version}] and
                r.get("releaseLifecycleState")=="RELEASE_LIFECYCLE_STATE_PUBLISHED" for r in summaries):
            raise PlayError("Prior internal testing version not published")
        if expected_target_digest is not None and track_digest(existing)!=expected_target_digest:
            raise PlayError("Internal target state changed; observed digest "+track_digest(existing))
        if not same:
            upload=call("POST",UPLOAD+"/edits/"+edit+"/bundles?uploadType=media",signed_bundle,"application/octet-stream")
            if upload.get("versionCode")!=expected_version or upload.get("sha256","").lower()!=signed_sha:
                raise PlayError("Play returned unexpected bundle version or digest")
        if call("GET",API+"/tracks/"+internal_track+"/releases")!=lifecycle:
            raise PlayError("Internal lifecycle changed during edit")
        payload={"track":internal_track,"releases":[*releases,{"name":name,"versionCodes":[str(expected_version)],"status":"draft"}]}
        response=call("PUT",base+"/tracks/"+internal_track,payload)
        if not tracks_equal(response,payload):
            raise PlayError("Play draft track response differs from requested draft")
        call("POST",base+":validate")
        # Commit only the draft edit and explicitly do NOT send for review.
        # No production track, completed rollout, staged rollout or review.
        commit_attempted=True
        call("POST",base+":commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW&changesNotSentForReview=true")
        committed=True
        return {"package":PACKAGE,"track":internal_track,"status":"draft-edit-committed","versionCode":expected_version,"signedBundleSha256":signed_sha,"requestedTargetDigest":track_digest(payload),"sentForReview":False}
    except Exception:
        if edit and not committed and not commit_attempted:
            # A timeout/ambiguous commit may already have applied. Never retry
            # upload automatically; report and require owner Console inspection.
            try: call("DELETE",API+"/edits/"+edit)
            except Exception: pass
        raise

def main():
    p=argparse.ArgumentParser()
    p.add_argument("--bundle",type=pathlib.Path,required=True)
    p.add_argument("--gate",type=pathlib.Path,required=True)
    p.add_argument("--manifest-xml",type=pathlib.Path,required=True)
    p.add_argument("--version-code",type=int,required=True)
    p.add_argument("--expected-sha256",required=True)
    p.add_argument("--confirmation",required=True)
    p.add_argument("--tag",required=True)
    p.add_argument("--commit",required=True)
    p.add_argument("--previous-version-code",type=int,required=True)
    p.add_argument("--expected-target-digest",required=True)
    p.add_argument("--package-receipt",type=pathlib.Path,required=True)
    p.add_argument("--ci-run-id",required=True)
    args=p.parse_args()
    if args.confirmation!="PREPARE_INTERNAL_DRAFT_ONLY":
        raise PlayError("Explicit internal draft confirmation missing")
    if os.environ.get("PLAY_DRAFT_UPLOAD_ENABLED")!="true" or os.environ.get("GITHUB_REF")!="refs/heads/main" or os.environ.get("PLAY_CONSOLE_EXCLUSIVE_CONFIRMED")!="true":
        raise PlayError("Protected main draft workflow only")
    config=json.loads(pathlib.Path("docs/play-release-automation.json").read_text())
    internal,_=bootstrap_approved(config,"internal-draft")
    identity=source_release(pathlib.Path("."),args.tag,args.commit,args.version_code,require_head=True)
    if not sha(args.expected_target_digest):raise PlayError("Exact approved target state digest required")
    build_provenance=plan_receipt(identity,json.loads(args.package_receipt.read_text()),args.ci_run_id)
    gate=json.loads(args.gate.read_text())
    m=manifest_info(args.manifest_xml.read_text())
    gate_approved(gate,m,args.version_code)
    data=args.bundle.read_bytes()
    if hashlib.sha256(data).hexdigest()!=args.expected_sha256:
        raise PlayError("Signed bundle digest changed")
    result=prepare_internal_draft(transport(os.environ.get("PLAY_ACCESS_TOKEN")),data,args.version_code,m["versionName"],internal,args.previous_version_code,args.expected_target_digest)
    result.update(source=identity,buildProvenance=build_provenance)
    print(json.dumps(result,sort_keys=True))

if __name__=="__main__":
    main()
