import copy
import hashlib
import json
import pathlib
import subprocess
import tempfile
import unittest

from play_draft import API,UPLOAD,PlayError,prepare_internal_draft
from play_promotion import (PUBLISHED,DRAFT_STATES,COMMIT_QUERY,plan_transition,promote_existing_bundle,observe_target)
from play_release_identity import (bootstrap_approved,canonical_digest,source_release,plan_receipt,production_candidate_approved,REQUIRED_TEST_BOOTSTRAP,
                                   REQUIRED_CLOSED_BOOTSTRAP,REQUIRED_PRODUCTION_BOOTSTRAP)
from verify_play_package import REQUIRED_EVIDENCE,PACKAGE
from play_track_state import track_digest,tracks_equal
from verify_release_tag_ci import verify_runs

ROOT=pathlib.Path(__file__).resolve().parents[1]
SHA=hashlib.sha256(b"fixture signed bundle").hexdigest()
ID={"package":PACKAGE,"sourceCommit":"a"*40,"versionCode":3,"versionName":"1.1.0","tag":"v1.1.0","releaseGateSha256":"b"*64}
CFG={"schemaVersion":1,"enabled":True,"productionEnabled":True,"package":PACKAGE,"internalTrack":"qa","closedTrack":"closed-fixture","bootstrap":{
    k:{"passed":True,"reference":"synthetic fixture evidence"} for k in REQUIRED_TEST_BOOTSTRAP|REQUIRED_CLOSED_BOOTSTRAP|REQUIRED_PRODUCTION_BOOTSTRAP}}
CFG["productionQualification"]={"versionCode":3,"sourceCommit":"a"*40,"signedBundleSha256":SHA,
 "closedCandidateEvidence":{"passed":True,"reference":"synthetic"},"playGeneratedArtifactEvidence":{"passed":True,"reference":"synthetic"},
 "lastVerifiedRolloutBps":500,"rolloutHealthEvidence":{"passed":True,"reference":"synthetic"}}
def release(code,status="completed",bps=None):
    r={"name":"fixture-"+str(code),"versionCodes":[str(code)],"status":status}
    if bps is not None:r["userFraction"]=bps/10000
    return r
def track(name,*releases):return {"track":name,"releases":list(releases)}
def life(name,*releases):
    return {"releases":[{"track":name,"releaseName":r["name"],"activeArtifacts":[{"versionCode":int(r["versionCodes"][0])}],
                          "releaseLifecycleState":"RELEASE_LIFECYCLE_STATE_DRAFT" if r["status"]=="draft" else PUBLISHED} for r in releases]}
def setup(internal=(release(3),),closed=(release(3),),production=(release(2),)):
    tracks={"qa":track("qa",*internal),"closed-fixture":track("closed-fixture",*closed),"production":track("production",*production)}
    states={k:life(k,*v["releases"]) for k,v in tracks.items()}
    return tracks,states
def transition(action,tracks,states,prev=2,before=0,after=0):
    return plan_transition(action,3,prev,before,after,"qa","closed-fixture",tracks,states)

class GateTests(unittest.TestCase):
    def test_current_real_defaults_disabled_and_testing_distinct_from_production(self):
        with self.assertRaises(ValueError):
            bootstrap_approved(json.loads((ROOT/"docs/play-release-automation.json").read_text()),"internal-draft")
        cfg=copy.deepcopy(CFG);cfg["productionEnabled"]=False
        for k in REQUIRED_PRODUCTION_BOOTSTRAP:cfg["bootstrap"][k]={"passed":False,"reference":""}
        self.assertEqual(bootstrap_approved(cfg,"internal-draft"),("qa","closed-fixture"))
        self.assertEqual(bootstrap_approved(cfg,"closed-promote"),("qa","closed-fixture"))
        with self.assertRaises(ValueError):bootstrap_approved(cfg,"production-start")
    def test_production_exact_candidate_and_rollout_health_bound(self):
        production_candidate_approved(CFG,ID,SHA,"production-start",0)
        production_candidate_approved(CFG,ID,SHA,"production-increase",500)
        for cfg,identity,bundle,op,bps in [
            (CFG,{**ID,"sourceCommit":"f"*40},SHA,"production-start",0),
            (CFG,ID,"d"*64,"production-start",0),
            (CFG,ID,SHA,"production-increase",1000),
            ({**CFG,"productionQualification":{**CFG["productionQualification"],"closedCandidateEvidence":{"passed":False,"reference":""}}},ID,SHA,"production-start",0)
        ]:
            with self.assertRaises(ValueError):production_candidate_approved(cfg,identity,bundle,op,bps)

    def test_exact_successful_tag_ci_not_newer_failed_wrong_sha_or_other_workflow(self):
        good={"id":123,"head_sha":"a"*40,"head_branch":"v1.1.0","event":"push","path":".github/workflows/play-release-plan.yml","run_number":1,"status":"completed","conclusion":"success"}
        self.assertEqual(verify_runs([good],"v1.1.0","a"*40),123)
        for rows in [[{**good,"event":"pull_request"}],[{**good,"head_sha":"b"*40}],[good,{**good,"id":124,"run_number":2,"status":"in_progress","conclusion":None}]]:
            with self.assertRaises(ValueError):verify_runs(rows,"v1.1.0","a"*40)
    def test_synthetic_local_git_tag_and_package_receipt_identity(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=pathlib.Path(tmp)
            def git(*args):return subprocess.check_output(["git","-C",str(root),*args],text=True,stderr=subprocess.DEVNULL).strip()
            git("init");git("config","user.name","synthetic");git("config","user.email","synthetic@example.invalid")
            (root/"docs").mkdir();(root/"app/src/main").mkdir(parents=True)
            gate={"schemaVersion":1,"ready":True,"versionCode":3,"versionName":"1.1.0","priceUsdCents":999,"ownerApprovalReference":"synthetic",
                  "evidence":{k:{"passed":True,"reference":"synthetic"} for k in REQUIRED_EVIDENCE}}
            (root/"docs/play-release-gate.json").write_text(json.dumps(gate))
            (root/"app/build.gradle").write_text("versionCode 3\nversionName '1.1.0'\n")
            (root/"app/src/main/AndroidManifest.xml").write_text('<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application android:label="PocketRoar Wired"/></manifest>')
            git("add",".");git("commit","-m","synthetic fixture");sha=git("rev-parse","HEAD")
            git("tag","v1.1.0");git("update-ref","refs/remotes/origin/main",sha)
            identity=source_release(root,"v1.1.0",sha,3,True)
            with self.assertRaises(ValueError):source_release(root,"v1.1.0","b"*40,3)
            p={"manifest":{"package":PACKAGE,"versionCode":3,"versionName":"1.1.0","targetSdk":36},"unsigned":True,"storeReadyGateChecked":True,
               "bundleRequests16KB":True,"apkZipalign16KB":True,"aabSha256":"c"*64}
            rec=plan_receipt(identity,p,"123")
            self.assertFalse(rec["distributionAuthorized"]);self.assertEqual(rec["source"]["sourceCommit"],sha)
            with self.assertRaises(ValueError):plan_receipt(identity,{**p,"storeReadyGateChecked":False},"123")
            with self.assertRaisesRegex(ValueError,"Held native candidate"):plan_receipt(identity,{**p,"nativeCandidateHeld":True},"123")

class TransitionTests(unittest.TestCase):
    def test_internal_activate_and_closed_promote_exact_version(self):
        t,l=setup(internal=(release(2),release(3,"draft")),closed=(release(2),))
        target,desired,_=transition("internal-activate",t,l,prev=2)
        self.assertEqual(target,"qa");self.assertEqual(desired,track("qa",release(3)))
        t,l=setup(closed=(release(2),))
        target,desired,_=transition("closed-promote",t,l,prev=2)
        self.assertEqual(target,"closed-fixture");self.assertEqual(desired,track("closed-fixture",release(3)))
        t,l=setup()
        self.assertIsNone(transition("closed-promote",t,l,prev=2)[1])
        l["qa"]["releases"][0]["releaseLifecycleState"]="RELEASE_LIFECYCLE_STATE_IN_REVIEW"
        with self.assertRaises(PlayError):transition("closed-promote",t,l,prev=2)
    def test_staged_update_preserves_fallback_and_monotonic_rollout(self):
        t,l=setup()
        target,desired,_=transition("production-start",t,l,prev=2,after=500)
        self.assertEqual(target,"production");self.assertEqual(desired,track("production",release(2),release(3,"inProgress",500)))
        t,l=setup(production=(release(2),release(3,"inProgress",500)))
        self.assertEqual(transition("production-increase",t,l,before=500,after=1000)[1],track("production",release(2),release(3,"inProgress",1000)))
        with self.assertRaises(PlayError):transition("production-increase",t,l,before=500,after=2500)
        with self.assertRaises(PlayError):transition("production-complete",t,l,before=500,after=10000)
        self.assertEqual(transition("production-halt",t,l,before=500,after=500)[1],track("production",release(2),release(3,"halted",500)))
        t,l=setup(production=(release(2),release(3,"inProgress",5000)))
        self.assertEqual(transition("production-complete",t,l,before=5000,after=10000)[1],track("production",release(3)))
        t,l=setup(production=(release(3),))
        self.assertIsNone(transition("production-complete",t,l,before=5000,after=10000)[1])
    def test_first_publish_draft_closed_missing_fallback_and_duplicate_codes_hold(self):
        for tracks,states,prev in [(*setup(production=()),0),(*setup(production=(release(1),)),2),
                                  (*setup(closed=(release(3,"draft"),)),2),(*setup(production=(release(2),release(2))),2)]:
            with self.assertRaises(PlayError):
                transition("production-start",tracks,states,prev=prev,after=500)

class TransactionTests(unittest.TestCase):
    def fake(self,tracks,states,bundle_sha=SHA,commit_error=False,unexpected_put=False):
        calls=[]
        def call(method,url,body=None,content_type="application/json"):
            calls.append((method,url,copy.deepcopy(body)))
            if method=="GET" and url.endswith("/releases"):
                return copy.deepcopy(states[url.split("/")[-2]])
            if method=="POST" and url==API+"/edits":return {"id":"fixture"}
            if method=="GET" and url.endswith("/bundles"):return {"bundles":[{"versionCode":3,"sha256":bundle_sha}]}
            if method=="GET" and "/tracks/" in url:return copy.deepcopy(tracks[url.rsplit("/",1)[-1]])
            if method=="PUT":return {"track":"wrong"} if unexpected_put else copy.deepcopy(body)
            if ":commit" in url and commit_error:raise PlayError("synthetic ambiguous commit")
            return {}
        return calls,call
    def test_exact_digest_bundle_and_commit_no_retry(self):
        t,l=setup();calls,call=self.fake(t,l)
        result=promote_existing_bundle(call,CFG,ID,SHA,"production-start",2,0,500,track_digest(t["production"]))
        self.assertEqual(result["status"],"edit-committed-review-or-rollout-pending");self.assertFalse(result["publishedVerified"])
        self.assertTrue(calls[-1][1].endswith(":commit"+COMMIT_QUERY))
        self.assertFalse(any(url.startswith(UPLOAD) for _,url,_ in calls))
        for kwargs,digest in [({"bundle_sha":"0"*64},track_digest(t["production"])),({},"1"*64),({"unexpected_put":True},track_digest(t["production"]))]:
            calls,call=self.fake(t,l,**kwargs)
            with self.assertRaises(PlayError):promote_existing_bundle(call,CFG,ID,SHA,"production-start",2,0,500,digest)
            self.assertFalse(any(":commit" in url for _,url,_ in calls));self.assertEqual(calls[-1][0],"DELETE")
        calls,call=self.fake(t,l,commit_error=True)
        with self.assertRaises(PlayError):promote_existing_bundle(call,CFG,ID,SHA,"production-start",2,0,500,track_digest(t["production"]))
        self.assertEqual(sum(":commit" in url for _,url,_ in calls),1);self.assertFalse(any(method=="DELETE" for method,_,_ in calls))
    def test_idempotent_same_published_target_and_observation_no_mutation(self):
        t,l=setup(production=(release(2),release(3,"inProgress",500)))
        calls,call=self.fake(t,l)
        r=promote_existing_bundle(call,CFG,ID,SHA,"production-start",2,0,500,"1"*64)
        self.assertEqual(r["status"],"already-correct")
        self.assertFalse(any(method=="PUT" or ":commit" in url for method,url,_ in calls))
        calls,call=self.fake(t,l)
        r=observe_target(call,CFG,"production-start",ID)
        self.assertEqual(r["expectedTargetDigest"],track_digest(t["production"]))
        self.assertFalse(any(method=="PUT" or ":commit" in url for method,url,_ in calls))
        self.assertEqual(calls[-1][0],"DELETE")
    def test_canonical_track_defaults_and_order_but_not_unapproved_fields(self):
        a=track("production",release(2),release(3,"inProgress",500))
        b=track("production",{**release(3,"inProgress",500),"inAppUpdatePriority":0,"releaseNotes":[]},release(2))
        self.assertTrue(tracks_equal(a,b));self.assertEqual(track_digest(a),track_digest(b))
        b["releases"][0]["inAppUpdatePriority"]=2
        self.assertFalse(tracks_equal(a,b))
        b["releases"][0]["unknown"]="not-approved"
        with self.assertRaises(ValueError):track_digest(b)

    def test_pending_lifecycle_blocks_before_edit_creation(self):
        t,l=setup();l["production"]["releases"].append({"track":"production","releaseName":"other fixture","activeArtifacts":[{"versionCode":4}],"releaseLifecycleState":"RELEASE_LIFECYCLE_STATE_IN_REVIEW"})
        calls,call=self.fake(t,l)
        with self.assertRaises(PlayError):
            promote_existing_bundle(call,CFG,ID,SHA,"production-start",2,0,500,track_digest(t["production"]))
        self.assertTrue(all(method=="GET" for method,_,_ in calls))



class DraftUpdateTests(unittest.TestCase):
    def fake_draft(self,existing,known=False,wrong_digest=False,review=False):
        calls=[]
        def call(method,url,body=None,content_type="application/json"):
            calls.append((method,url,copy.deepcopy(body)))
            if method=="GET" and url.endswith("/releases"):
                state=life("qa",*existing["releases"])
                if review:state["releases"].append({"track":"qa","activeArtifacts":[{"versionCode":99}],"releaseLifecycleState":"RELEASE_LIFECYCLE_STATE_IN_REVIEW"})
                return state
            if method=="POST" and url==API+"/edits":return {"id":"fixture"}
            if method=="GET" and url.endswith("/tracks/qa"):return existing
            if method=="GET" and url.endswith("/bundles"):return {"bundles":[{"versionCode":3,"sha256":"f"*64 if wrong_digest else SHA}] if known else []}
            if url.startswith(UPLOAD):return {"versionCode":3,"sha256":SHA}
            if method=="PUT":return body
            return {}
        return calls,call
    def test_existing_completed_internal_preserved_and_bundle_reuse(self):
        existing=track("qa",release(2))
        calls,call=self.fake_draft(existing,known=True)
        r=prepare_internal_draft(call,b"fixture signed bundle",3,"1.1.0","qa",2,track_digest(existing))
        self.assertEqual(r["status"],"draft-edit-committed")
        self.assertFalse(any(url.startswith(UPLOAD) for _,url,_ in calls))
        payload=next(body for method,url,body in calls if method=="PUT")
        self.assertEqual(payload["releases"][0],release(2));self.assertEqual(payload["releases"][1]["status"],"draft")
        self.assertTrue(calls[-1][1].endswith("changesNotSentForReview=true"))
    def test_exact_draft_replay_no_duplicate_upload_or_commit(self):
        existing=track("qa",release(2),release(3,"draft"))
        calls,call=self.fake_draft(existing,known=True)
        r=prepare_internal_draft(call,b"fixture signed bundle",3,"1.1.0","qa",2,"a"*64)
        self.assertEqual(r["status"],"already-draft")
        self.assertFalse(any(url.startswith(UPLOAD) or method=="PUT" or ":commit" in url for method,url,_ in calls))
    def test_existing_digest_mismatch_or_pending_review_refuses(self):
        existing=track("qa",release(2))
        for flags in [{"known":True,"wrong_digest":True},{"review":True}]:
            calls,call=self.fake_draft(existing,**flags)
            with self.assertRaises(PlayError):prepare_internal_draft(call,b"fixture signed bundle",3,"1.1.0","qa",2,track_digest(existing))
            self.assertFalse(any(url.startswith(UPLOAD) or method=="PUT" or ":commit" in url for method,url,_ in calls))

if __name__=="__main__": unittest.main()
