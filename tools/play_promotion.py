#!/usr/bin/env python3
"""Exact owner-approved Play track transitions, never uploads or first-publishes."""
import argparse
import copy
import json
import os
import pathlib
from urllib.parse import quote
from play_draft import API, PlayError, transport
from play_release_identity import bootstrap_approved, canonical_digest, sha, source_release, version, production_candidate_approved
from play_track_state import track_digest, tracks_equal

PUBLISHED="RELEASE_LIFECYCLE_STATE_PUBLISHED"
DRAFT_STATES={"RELEASE_LIFECYCLE_STATE_DRAFT","RELEASE_LIFECYCLE_STATE_NOT_SENT_FOR_REVIEW"}
ROLLOUT_BPS=(500,1000,2500,5000)
COMMIT_QUERY="?changesInReviewBehavior=ERROR_IF_IN_REVIEW&changesNotSentForReview=false"
OPERATIONS=("internal-activate","closed-promote","production-start","production-increase","production-complete","production-halt")

def check(ok,message):
    if not ok: raise PlayError(message)

def track_releases(track,expected):
    check(isinstance(track,dict) and track.get("track")==expected and isinstance(track.get("releases",[]),list),"Unexpected exact track response")
    rels=track.get("releases",[])
    seen=set()
    for r in rels:
        codes=r.get("versionCodes")
        check(isinstance(codes,list) and len(codes)==1 and isinstance(codes[0],str) and codes[0].isdecimal() and
              int(codes[0])>0 and codes[0] not in seen and r.get("status") in ("draft","completed","inProgress","halted"),"Complex/malformed multi-APK or duplicate track; owner review required")
        seen.add(codes[0])
    return rels

def exact(releases,code):
    return next((r for r in releases if r["versionCodes"]==[str(code)]),None)

def expect_lifecycle(response,track,code,states):
    rs=response.get("releases",[])
    check(isinstance(rs,list) and len(rs)<20,"Lifecycle inventory missing or truncated")
    hits=[]
    for r in rs:
        check(r.get("track")==track and isinstance(r.get("activeArtifacts"),list),"Malformed lifecycle metadata")
        if any(a.get("versionCode")==code for a in r["activeArtifacts"]):
            check(r["activeArtifacts"]==[{"versionCode":code}],"Complex lifecycle artifact scope")
            hits.append(r)
    check(len(hits)==1 and hits[0].get("releaseLifecycleState") in states,"Exact release lifecycle not approved/available as required")

def require_no_other_pending(response,track,allowed_code=None,allowed_states=frozenset()):
    rs=response.get("releases",[])
    check(isinstance(rs,list) and len(rs)<20,"Lifecycle inventory missing or truncated")
    for r in rs:
        check(r.get("track")==track and isinstance(r.get("activeArtifacts"),list),"Malformed lifecycle metadata")
        s=r.get("releaseLifecycleState")
        if s==PUBLISHED: continue
        check(allowed_code is not None and r["activeArtifacts"]==[{"versionCode":allowed_code}] and s in allowed_states,
              "Other pending, in-review, rejected or unknown release state requires owner reconciliation")

def stage_fraction(r):
    value=r.get("userFraction")
    check(isinstance(value,(int,float)) and not isinstance(value,bool) and 0<value<1,"Invalid staged release fraction")
    bps=round(value*10000)
    check(abs(value-bps/10000)<1e-8 and bps in ROLLOUT_BPS,"Unrecognized rollout fraction; manual review required")
    return bps

def plan_transition(operation,code,previous_code,expected_bps,next_bps,internal,closed,tracks,lifecycles):
    check(operation in OPERATIONS and version(code) and isinstance(previous_code,int) and not isinstance(previous_code,bool) and 0<=previous_code<code,
          "Invalid exact approved operation/version/fallback")
    check(all(isinstance(x,int) and not isinstance(x,bool) for x in (expected_bps,next_bps)),"Invalid exact rollout inputs")
    target=internal if operation=="internal-activate" else closed if operation=="closed-promote" else "production"
    source=internal if operation=="closed-promote" else closed if operation.startswith("production-") else target
    check(target and source and source in tracks and target in tracks and source in lifecycles and target in lifecycles,"Missing exact track evidence")
    src=track_releases(tracks[source],source); dest=track_releases(tracks[target],target)
    # A future owner uses explicit Console/API state for simple AAB tracks.
    # Do not guess retention/country choices or update priority.
    check(all("countryTargeting" not in r for r in src+dest),"Explicit country targeting requires owner review")
    s=exact(src,code); d=exact(dest,code)
    check(s is not None,"Approved version absent from source track")
    if operation=="internal-activate":
        check(expected_bps==next_bps==0,"Test tracks have no rollout fraction in this lane")
        if d["status"]=="completed":
            expect_lifecycle(lifecycles[target],target,code,{PUBLISHED})
            require_no_other_pending(lifecycles[target],target)
            return target,None,"already-published-test-version"
        check(d["status"]=="draft","Internal activation requires exact draft")
        expect_lifecycle(lifecycles[target],target,code,DRAFT_STATES)
        require_no_other_pending(lifecycles[target],target,code,DRAFT_STATES)
        old=[r for r in dest if r is not d]
        check((not old and previous_code==0) or (len(old)==1 and old[0]["status"]=="completed" and old[0]["versionCodes"]==[str(previous_code)]),"Unexpected existing internal fallback")
        desired=copy.deepcopy(d);desired["status"]="completed"
        return target,{"track":target,"releases":[desired]},"activate-internal"
    check(s["status"]=="completed","Source version not fully released to its test track")
    expect_lifecycle(lifecycles[source],source,code,{PUBLISHED})
    require_no_other_pending(lifecycles[source],source)
    require_no_other_pending(lifecycles[target],target)
    if operation=="closed-promote":
        check(expected_bps==next_bps==0,"Closed testing lane has no fractional rollout")
        if d:
            check(d["status"]=="completed","Same target version pending/partial; no duplicate overwrite")
            expect_lifecycle(lifecycles[target],target,code,{PUBLISHED})
            return target,None,"already-published-closed-version"
        check((not dest and previous_code==0) or (len(dest)==1 and dest[0]["status"]=="completed" and dest[0]["versionCodes"]==[str(previous_code)]),"Closed track changed or occupied by another release")
        if dest:expect_lifecycle(lifecycles[target],target,previous_code,{PUBLISHED})
        desired=copy.deepcopy(s)
        return target,{"track":target,"releases":[desired]},"promote-closed"
    check(previous_code>0,"First production publication must be owner Console action")
    if operation=="production-start":
        check(expected_bps==0 and next_bps==ROLLOUT_BPS[0],"Initial update rollout must be exactly 5%")
        if d:
            check(d["status"]=="inProgress" and stage_fraction(d)==next_bps and len(dest)==2,"Existing target version is not the approved initial rollout")
            old=exact(dest,previous_code)
            check(old and old["status"]=="completed","Missing expected fallback")
            expect_lifecycle(lifecycles[target],target,code,{PUBLISHED})
            return target,None,"already-at-approved-rollout"
        check(len(dest)==1 and dest[0]["status"]=="completed" and dest[0]["versionCodes"]==[str(previous_code)],
              "Production requires exact existing completed fallback; first publish/complex state is Console-only")
        expect_lifecycle(lifecycles[target],target,previous_code,{PUBLISHED})
        desired=copy.deepcopy(s);desired.update(status="inProgress",userFraction=next_bps/10000)
        return target,{"track":target,"releases":[copy.deepcopy(dest[0]),desired]},"start-staged-update"
    # Production updates operate only on the exact published candidate and
    # retained prior completed fallback (except idempotent completed).
    check(d is not None,"Approved staged version absent from production")
    expect_lifecycle(lifecycles[target],target,code,{PUBLISHED})
    if operation=="production-complete" and d["status"]=="completed":
        check(len(dest)==1 and expected_bps==ROLLOUT_BPS[-1] and next_bps==10000,"Unexpected completed production state")
        return target,None,"already-completed-production"
    old=exact(dest,previous_code)
    check(len(dest)==2 and old is not None and old["status"]=="completed","Exact previous completed fallback missing or target has additional releases")
    expect_lifecycle(lifecycles[target],target,previous_code,{PUBLISHED})
    if operation=="production-halt" and d["status"]=="halted":
        check(stage_fraction(d)==expected_bps==next_bps,"Unexpected already-halted fraction")
        return target,None,"already-halted"
    check(d["status"]=="inProgress","Only active staged rollout may change; halted resume is owner review")
    actual=stage_fraction(d)
    desired=copy.deepcopy(d)
    if operation=="production-increase":
        check(expected_bps in ROLLOUT_BPS[:-1] and next_bps==ROLLOUT_BPS[ROLLOUT_BPS.index(expected_bps)+1],"Only next explicit rollout step allowed")
        if actual==next_bps:return target,None,"already-at-approved-rollout"
        check(actual==expected_bps,"Current rollout fraction differs from approval")
        desired["userFraction"]=next_bps/10000
    elif operation=="production-complete":
        check(actual==expected_bps==ROLLOUT_BPS[-1] and next_bps==10000,"Completion requires published 50% stage and explicit 100% approval")
        desired["status"]="completed";desired.pop("userFraction",None)
        return target,{"track":target,"releases":[desired]},"complete-staged-update"
    elif operation=="production-halt":
        check(actual==expected_bps==next_bps,"Halt requires exact active fraction")
        desired["status"]="halted"
    else: raise PlayError("Unexpected operation")
    return target,{"track":target,"releases":[copy.deepcopy(old),desired]},operation

def lifecycle(call,track):
    response=call("GET",API+"/tracks/"+quote(track,safe="")+"/releases")
    check(isinstance(response,dict),"Invalid release lifecycle response")
    return response

def promote_existing_bundle(call,config,identity,signed_sha,operation,previous_code,expected_bps,next_bps,expected_target_digest):
    internal,closed=bootstrap_approved(config,operation)
    code=identity["versionCode"]
    check(identity.get("package")=="com.pocketroar.wired" and version(code) and sha(signed_sha) and sha(expected_target_digest),"Invalid exact signed release provenance/digest")
    production_candidate_approved(config,identity,signed_sha,operation,expected_bps)
    target=internal if operation=="internal-activate" else closed if operation=="closed-promote" else "production"
    source=internal if operation=="closed-promote" else closed if operation.startswith("production-") else target
    names=sorted({source,target})
    # Query lifecycle before creating an edit, so known review conflict
    # never invalidates an existing edit. Console concurrency still requires
    # owner assurance; the API offers no global safe lock.
    states={t:lifecycle(call,t) for t in names}
    for t in names:
        allowed=DRAFT_STATES if operation=="internal-activate" else frozenset()
        require_no_other_pending(states[t],t,code if allowed else None,allowed)
    edit=None;commit_attempted=False
    try:
        created=call("POST",API+"/edits",{})
        edit=created.get("id")
        check(isinstance(edit,str) and edit and all(c.isalnum() or c in "-_" for c in edit),"Invalid edit id")
        base=API+"/edits/"+edit
        listed=call("GET",base+"/bundles").get("bundles",[])
        check(isinstance(listed,list),"Invalid bundle inventory")
        matched=[r for r in listed if r.get("versionCode")==code]
        check(len(matched)==1 and matched[0].get("sha256","").lower()==signed_sha,"Play bundle digest/version not approved")
        tracks={t:call("GET",base+"/tracks/"+quote(t,safe="")) for t in names}
        target,desired,reason=plan_transition(operation,code,previous_code,expected_bps,next_bps,internal,closed,tracks,states)
        target_digest=track_digest(tracks[target])
        # Exact idempotent replay does not mutate even if expected pre-state
        # digest has advanced to the requested successor.
        if desired is None:
            call("DELETE",base);edit=None
            return {"operation":operation,"status":"already-correct","track":target,"versionCode":code,"signedBundleSha256":signed_sha,"observedTargetDigest":target_digest}
        check(target_digest==expected_target_digest,"Target track state changed since approval; observed digest "+target_digest)
        for t in names:
            check(canonical_digest(lifecycle(call,t))==canonical_digest(states[t]),"Source or target lifecycle changed during edit")
        response=call("PUT",base+"/tracks/"+quote(target,safe=""),desired)
        check(tracks_equal(response,desired),"Provider track response differs from exact desired release graph")
        call("POST",base+":validate")
        commit_attempted=True
        call("POST",base+":commit"+COMMIT_QUERY)
        return {"operation":operation,"status":"edit-committed-review-or-rollout-pending","track":target,"versionCode":code,
                "signedBundleSha256":signed_sha,"requestedTargetDigest":track_digest(desired),"reason":reason,"publishedVerified":False}
    except Exception:
        if edit and not commit_attempted:
            try:call("DELETE",API+"/edits/"+edit)
            except Exception:pass
        raise

def observe_target(call,config,operation,identity):
    internal,closed=bootstrap_approved(config,operation)
    target=internal if operation in ("internal-draft","internal-activate") else closed if operation=="closed-promote" else "production"
    state=lifecycle(call,target)
    allowed=DRAFT_STATES if operation in ("internal-draft","internal-activate") else frozenset()
    require_no_other_pending(state,target,identity["versionCode"] if allowed else None,allowed)
    # Owner explicitly confirmed no concurrent edits; read-only Edits tracks
    # still requires creating and deleting an edit.
    edit=None
    try:
        created=call("POST",API+"/edits",{})
        edit=created.get("id")
        check(isinstance(edit,str) and edit and all(c.isalnum() or c in "-_" for c in edit),"Invalid edit id")
        base=API+"/edits/"+edit
        track=call("GET",base+"/tracks/"+quote(target,safe=""))
        releases=track_releases(track,target)
        return {"operation":operation,"status":"observed-no-update","track":target,"versionCode":identity["versionCode"],
                "expectedTargetDigest":track_digest(track),
                "releases":[{"versionCodes":r["versionCodes"],"status":r["status"],"userFraction":r.get("userFraction")} for r in releases],
                "lifecycleStates":[{"versions":[a.get("versionCode") for a in r.get("activeArtifacts",[])],"state":r.get("releaseLifecycleState")} for r in state.get("releases",[])]}
    finally:
        if edit:call("DELETE",API+"/edits/"+edit)

def main():
    p=argparse.ArgumentParser()
    p.add_argument("--operation",choices=(*OPERATIONS,"internal-draft"),required=True)
    p.add_argument("--observe-only",action="store_true")
    p.add_argument("--tag",required=True)
    p.add_argument("--commit",required=True)
    p.add_argument("--version-code",type=int,required=True)
    p.add_argument("--signed-bundle-sha256",default="")
    p.add_argument("--previous-version-code",type=int,default=0)
    p.add_argument("--expected-bps",type=int,default=0)
    p.add_argument("--next-bps",type=int,default=0)
    p.add_argument("--expected-target-digest",default="")
    p.add_argument("--confirmation",required=True)
    args=p.parse_args()
    prefix="OBSERVE" if args.observe_only else "AUTHORIZE"
    expected=f"{prefix}_{args.operation.upper().replace('-','_')}_{args.version_code}"
    check(args.confirmation==expected and os.environ.get("GITHUB_REF")=="refs/heads/main" and os.environ.get("PLAY_PROMOTION_ENABLED")=="true",
          "Protected exact owner promotion approval required")
    check(os.environ.get("PLAY_CONSOLE_EXCLUSIVE_CONFIRMED")=="true","No concurrent Console/API changes confirmation missing")
    config=json.loads(pathlib.Path("docs/play-release-automation.json").read_text())
    identity=source_release(pathlib.Path("."),args.tag,args.commit,args.version_code)
    bootstrap_approved(config,args.operation)
    if args.observe_only:
        result=observe_target(transport(os.environ.get("PLAY_ACCESS_TOKEN")),config,args.operation,identity)
    else:
        check(args.operation in OPERATIONS and sha(args.signed_bundle_sha256) and sha(args.expected_target_digest),"Invalid promotion operation or digest")
        result=promote_existing_bundle(transport(os.environ.get("PLAY_ACCESS_TOKEN")),config,identity,args.signed_bundle_sha256,args.operation,
                                       args.previous_version_code,args.expected_bps,args.next_bps,args.expected_target_digest)
    print(json.dumps(result,sort_keys=True))

if __name__=="__main__": main()
