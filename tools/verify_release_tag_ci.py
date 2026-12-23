#!/usr/bin/env python3
"""Verify exact tag CI, not a guessed or merely queued workflow. Read-only GitHub."""
import argparse
import json
import os
import urllib.parse
import urllib.request
from play_release_identity import commit, require

def verify_runs(runs,tag,source):
    matching=[r for r in runs if r.get("head_sha")==source and r.get("head_branch")==tag and r.get("event")=="push" and
              r.get("path")==".github/workflows/play-release-plan.yml"]
    require(matching,"No exact release-tag qualification workflow run")
    latest=max(matching,key=lambda r:r.get("run_number",0))
    require(latest.get("status")=="completed" and latest.get("conclusion")=="success","Latest exact release-tag qualification is not successful")
    require(type(latest.get("id")) is int,"Missing exact qualification run id")
    return latest["id"]

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,req,fp,code,msg,headers,newurl):
        raise ValueError("Unexpected GitHub API redirect")
def main():
    p=argparse.ArgumentParser()
    p.add_argument("--tag",required=True);p.add_argument("--commit",required=True)
    args=p.parse_args()
    require(commit(args.commit) and os.environ.get("GITHUB_REPOSITORY")=="jongan69/pocketroar-wired","Unexpected owner repository")
    token=os.environ.get("GH_TOKEN")
    require(token,"Actions read token required")
    base="https://api.github.com/repos/jongan69/pocketroar-wired/actions/workflows/play-release-plan.yml/runs"
    query=urllib.parse.urlencode({"head_sha":args.commit,"event":"push","per_page":100})
    req=urllib.request.Request(base+"?"+query,headers={"Authorization":"Bearer "+token,"Accept":"application/vnd.github+json","User-Agent":"pocketroar-release-gate"})
    with urllib.request.build_opener(NoRedirect()).open(req,timeout=20) as f:
        data=json.load(f)
    require(data.get("total_count",101)<=100,"Ambiguous truncated qualification history")
    run_id=verify_runs(data.get("workflow_runs",[]),args.tag,args.commit)
    print(json.dumps({"sourceCommit":args.commit,"tag":args.tag,"qualificationRunId":run_id,"successful":True}))
if __name__=="__main__":main()
