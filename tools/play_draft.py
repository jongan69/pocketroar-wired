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

def prepare_internal_draft(call, signed_bundle, expected_version, name):
    if not isinstance(expected_version,int) or expected_version<2 or not signed_bundle or not name:
        raise PlayError("Unqualified bundle version")
    edit=None
    committed=False
    commit_attempted=False
    try:
        created=call("POST",API+"/edits",{})
        edit=created.get("id")
        if not isinstance(edit,str) or not edit or not all(c.isalnum() or c in "-_" for c in edit):
            raise PlayError("Invalid edit id")
        base=API+"/edits/"+edit
        existing=call("GET",base+"/tracks/internal")
        if existing.get("track")!="internal" or not isinstance(existing.get("releases",[]),list):
            raise PlayError("Unexpected internal track state")
        # Do not replace or alter existing testing rollout/draft. Owner can
        # review and use Console for subsequent occupied-track management.
        if existing.get("releases",[]):
            raise PlayError("Internal track occupied; owner Console review required")
        upload=call("POST",UPLOAD+"/edits/"+edit+"/bundles?uploadType=media",signed_bundle,"application/octet-stream")
        if upload.get("versionCode")!=expected_version or upload.get("sha256",hashlib.sha256(signed_bundle).hexdigest()).lower()!=hashlib.sha256(signed_bundle).hexdigest():
            raise PlayError("Play returned unexpected bundle version")
        payload={"track":"internal","releases":[{"name":name,"versionCodes":[str(expected_version)],"status":"draft"}]}
        response=call("PUT",base+"/tracks/internal",payload)
        if response.get("track")!="internal" or response.get("releases")!=payload["releases"]:
            raise PlayError("Play draft track response differs from requested draft")
        call("POST",base+":validate")
        # Commit only the draft edit and explicitly do NOT send for review.
        # No production track, completed rollout, staged rollout or review.
        commit_attempted=True
        call("POST",base+":commit?changesNotSentForReview=true")
        committed=True
        return {"package":PACKAGE,"track":"internal","status":"draft","versionCode":expected_version,"sentForReview":False}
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
    args=p.parse_args()
    if args.confirmation!="PREPARE_INTERNAL_DRAFT_ONLY":
        raise PlayError("Explicit internal draft confirmation missing")
    if os.environ.get("PLAY_DRAFT_UPLOAD_ENABLED")!="true" or os.environ.get("GITHUB_REF")!="refs/heads/main":
        raise PlayError("Protected main draft workflow only")
    gate=json.loads(args.gate.read_text())
    m=manifest_info(args.manifest_xml.read_text())
    gate_approved(gate,m,args.version_code)
    data=args.bundle.read_bytes()
    if hashlib.sha256(data).hexdigest()!=args.expected_sha256:
        raise PlayError("Signed bundle digest changed")
    result=prepare_internal_draft(transport(os.environ.get("PLAY_ACCESS_TOKEN")),data,args.version_code,m["versionName"])
    print(json.dumps(result,sort_keys=True))

if __name__=="__main__":
    main()
