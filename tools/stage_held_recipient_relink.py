#!/usr/bin/env python3
"""Stage only four marker-rebuilt LGPL objects in a disposable held app.

No signing, deployment, install or modification of either pinned AAR.
"""
import argparse, copy, json, pathlib, subprocess, zipfile
from rebuild_held_uvc_all_abi import native_facts, digest
from stage_recipient_relink import MEMBERS, MARKER, SOURCE, VERSION, git
from verify_play_package import (HELD_UVC_SHA, ORIGINAL_UVC_SHA, all_entries, elf_loads,
                                 native_inventory, pinned_uvc_bytes, require, sha256)
ROOT=pathlib.Path(__file__).resolve().parents[1]

def stage(a):
    source=a.source.resolve(); app=a.app.resolve(); held=a.held.resolve(); libs=a.libs.resolve()
    require(app!=ROOT and ROOT not in app.parents and app not in ROOT.parents and not (app/".git").exists(),
            "Only a disposable non-repository application copy allowed")
    require(git(source,"rev-parse","HEAD")==SOURCE and git(source,"diff","--name-only")==str(VERSION),
            "Exact source revision and only marker header change required")
    old_header=subprocess.check_output(["git","-C",str(source),"show",f"{SOURCE}:{VERSION}"])
    old_define=b'#define LIBUSB_RC ""'
    require(old_header.count(old_define)==1 and
            (source/VERSION).read_bytes()==old_header.replace(old_define,b'#define LIBUSB_RC "'+MARKER+b'"'),
            "Exactly one original LGPL version string may change")
    original=app/"app/libs/UVCAndroid-sony-bulk-patched.aar"
    pinned_uvc_bytes(original,held)
    destination=app/"app/libs/held-recipient-relink-fixture.aar"
    gradle=app/"app/build.gradle"; text=gradle.read_text()
    require(not destination.exists() and text.count(HELD_UVC_SHA)==1,
            "Unexpected disposable app setup")
    rows={}
    with zipfile.ZipFile(held) as base,zipfile.ZipFile(destination,"x") as out:
        names=all_entries(base)
        require(set(MEMBERS)<=set(names),"Missing four original LGPL members")
        for info in base.infolist():
            n=info.filename; before=base.read(n); after=before
            if n in MEMBERS:
                abi=MEMBERS[n]; replacement=libs/abi/"libusb1.0.so"
                after=replacement.read_bytes()
                require(MARKER not in before and MARKER in after and before!=after,
                        "Actual rebuilt source marker absent")
                elf_loads(after,abi)
                old=a.scratch/abi/"libusb1.0.so"; old.parent.mkdir(parents=True,exist_ok=False); old.write_bytes(before)
                expected=native_facts(old,a.llvm_bin)
                require(expected==native_facts(replacement,a.llvm_bin),"Changed native ABI")
                for consumer in ("libuvc.so","libUVCCamera.so"):
                    path=old.parent/consumer; path.write_bytes(base.read(f"jni/{abi}/{consumer}"))
                    require(expected[0] in native_facts(path,a.llvm_bin)[1],"Expected consumer dependency missing")
                rows[n]={"originalSha256":sha256(before),"replacementSha256":sha256(after),
                         "soname":expected[0],"needed":expected[1],"exportCount":len(expected[2])}
            out.writestr(copy.copy(info),after)
    with zipfile.ZipFile(held) as base,zipfile.ZipFile(destination) as out:
        require(all_entries(base)==all_entries(out),"Archive inventory changed")
        require({n for n in base.namelist() if base.read(n)!=out.read(n)}==set(MEMBERS),
                "Only four LGPL libraries may change")
        native_inventory(out,"jni/")
    # Only disposable app uses this fixture pin, via existing explicit held
    # property; no release configuration or publication gate is altered.
    fixture=digest(destination); gradle.write_text(text.replace(HELD_UVC_SHA,fixture))
    require(digest(original)==ORIGINAL_UVC_SHA and digest(held)==HELD_UVC_SHA,"Original artifacts modified")
    print(json.dumps({"distributionReady":False,"runtimeVerified":False,"heldAarSha256":HELD_UVC_SHA,
                      "fixtureAarSha256":fixture,"modifiedMembers":rows},sort_keys=True))

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    for name in ("source","app","held","libs","scratch","llvm-bin"):
        p.add_argument("--"+name,required=True,type=pathlib.Path)
    stage(p.parse_args())
