#!/usr/bin/env python3
"""Rebuild the original-source + three-patch held AAR in a new local directory.

No network, signing, upload, app installation or existing source mutation. Uses
only the exact pinned SDK repo, NDK r26b, native host YASM 1.3.0, and original AAR.
"""
import argparse, copy, hashlib, pathlib, re, shutil, subprocess, zipfile
from verify_play_package import (ORIGINAL_UVC_SHA, HELD_UVC_SHA, EXPECTED_ABIS,
                                 UVC_CHANGED, UVC_LIBS, HELD_UVC_PATCHES, elf_loads, pinned_uvc_bytes, require)

ROOT=pathlib.Path(__file__).resolve().parents[1]
BASE="b789e93cb6cbcd4a0e5528e82da58c964de567a1"
PATCHES=HELD_UVC_PATCHES
def digest(path): return hashlib.sha256(path.read_bytes()).hexdigest()
def capture(*args): return subprocess.check_output([str(a) for a in args],text=True).strip()
def run(*args,**kwargs): subprocess.run([str(a) for a in args],check=True,**kwargs)
def native_facts(path,tool):
    dynamic=capture(tool/"llvm-readelf","-d",path)
    symbols=capture(tool/"llvm-nm","-D","--defined-only",path)
    return (
        re.search(r"\(SONAME\).*?\[([^]]+)\]",dynamic).group(1),
        sorted(re.findall(r"\(NEEDED\).*?\[([^]]+)\]",dynamic)),
        sorted(" ".join(line.split()[1:]) for line in symbols.splitlines() if line.strip()),
    )

def rebuild(args):
    sdk_input=args.sdk_source.resolve(); ndk=args.ndk.resolve(); yasm=args.host_yasm.resolve(); out=args.out.resolve()
    require(not out.exists() and not sdk_input in out.parents and not ROOT in out.parents,
            "Use a new disposable directory outside source trees")
    require(capture("git","-C",sdk_input,"cat-file","-t",BASE)=="commit","Pinned corresponding source absent")
    require(re.search(r"(?m)^Pkg.Revision\s*=\s*26\.1\.10909125\s*$",(ndk/"source.properties").read_text()) is not None,
            "Exact NDK 26.1.10909125 required")
    require(capture(yasm,"--version").splitlines()[0]=="yasm 1.3.0","Exact host YASM 1.3.0 required")
    original=ROOT/"app/libs/UVCAndroid-sony-bulk-patched.aar"
    require(digest(original)==ORIGINAL_UVC_SHA,"Original AAR pin mismatch")
    patches=ROOT/"docs/patches/uvc15-owner"
    for name,sha in PATCHES.items(): require(digest(patches/name)==sha,"Patch digest mismatch: "+name)
    out.mkdir(parents=True); sdk=out/"sdk"
    run("git","clone","--local","--no-hardlinks","--no-checkout",sdk_input,sdk)
    run("git","-C",sdk,"checkout","--detach",BASE)
    require(capture("git","-C",sdk,"status","--porcelain")=="","Disposable source not clean")
    for patch in PATCHES:
        run("git","-C",sdk,"apply","--check",patches/patch)
        run("git","-C",sdk,"apply",patches/patch)
    run("python3",patches/"test_action6_vc_probe.py",sdk)
    tests=out/"parser-tests"; tests.mkdir()
    for filename in ("test.py","test.c"): shutil.copyfile(patches/"diagnostics"/filename,tests/filename)
    run("python3",tests/"test.py",sdk/"third_party/UVCAndroid/libuvccamera/src/main/jni/libuvc/src/stream.c")
    main=sdk/"third_party/UVCAndroid/libuvccamera/src/main"
    with (out/"native-build.log").open("w") as log:
        run(ndk/"ndk-build","-j2",f"NDK_PROJECT_PATH={main}",f"APP_BUILD_SCRIPT={main/'jni/Android.mk'}",
            f"NDK_APPLICATION_MK={main/'jni/Application.mk'}","APP_PLATFORM=android-21",
            "APP_MODULES=uvc UVCCamera","APP_ABI=arm64-v8a armeabi-v7a x86 x86_64","NDK_DEBUG=0",
            f"TARGET_ASM={yasm}",f"APP_CFLAGS=-DLOG_NDEBUG -ffile-prefix-map={sdk}=expo-sony-camera",
            f"APP_CPPFLAGS=-ffile-prefix-map={sdk}=expo-sony-camera",
            f"NDK_OUT={out/'obj'}",f"NDK_LIBS_OUT={out/'libs'}",cwd=main,stdout=log,stderr=subprocess.STDOUT)
    tools=[d/"bin" for d in (ndk/"toolchains/llvm/prebuilt").iterdir() if (d/"bin/llvm-readelf").is_file()]
    require(len(tools)==1,"Expected exactly one NDK host tool directory")
    dest=out/"UVCAndroid-uvc15-release-candidate.aar"; verified=set()
    with zipfile.ZipFile(original) as base, zipfile.ZipFile(dest,"x") as z:
        for info in base.infolist():
            name=info.filename; content=base.read(name)
            if name.startswith("jni/") and name.endswith(".so"):
                _,abi,lib=name.split("/")
                require(abi in EXPECTED_ABIS and lib in UVC_LIBS,"Unexpected original native member")
                elf_loads(content,abi)
                if lib in UVC_CHANGED:
                    replacement=out/"libs"/abi/lib; data=replacement.read_bytes()
                    require(data!=content and str(sdk).encode() not in data,"Native build not normalized")
                    elf_loads(data,abi)
                    old=out/"original"/abi/lib; old.parent.mkdir(parents=True,exist_ok=True);old.write_bytes(content)
                    require(native_facts(old,tools[0])==native_facts(replacement,tools[0]),"Native ABI exports/dependencies changed")
                    content=data; verified.add((abi,lib))
            z.writestr(copy.copy(info),content)
    require(verified=={(abi,lib) for abi in EXPECTED_ABIS for lib in UVC_CHANGED},"Exact eight wrapper builds required")
    require(digest(dest)==HELD_UVC_SHA,"Candidate digest changed; hold for independent source review")
    pinned_uvc_bytes(original,dest)
    print("Rebuilt exact held all-ABI AAR",digest(dest),dest)

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    for k in ("sdk-source","ndk","host-yasm","out"):p.add_argument("--"+k,type=pathlib.Path,required=True)
    rebuild(p.parse_args())
