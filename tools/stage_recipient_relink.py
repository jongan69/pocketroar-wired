#!/usr/bin/env python3
"""CI-only recipient replacement exercise; never modifies a tracked app checkout."""
import argparse
import pathlib
import re
import subprocess
import tempfile
import zipfile
from verify_play_package import EXPECTED_ABIS, all_entries, elf_loads, native_inventory, require, sha256

SOURCE="b789e93cb6cbcd4a0e5528e82da58c964de567a1"
PIN="4f12863b00c3410c766e22bcd98d6cf38c145998aff8d43a7cab1f05d0d162d9"
MARKER=b"-pocketroar-recipient-relink-fixture"
VERSION=pathlib.Path("third_party/UVCAndroid/libuvccamera/src/main/jni/libusb/libusb/version.h")
MEMBERS={f"jni/{abi}/libusb1.0.so":abi for abi in EXPECTED_ABIS}
ROOT=pathlib.Path(__file__).resolve().parents[1]

def git(root,*args):
    return subprocess.run(["git","-C",str(root),*args],check=True,capture_output=True,text=True).stdout.strip()

def prepare(source):
    require(git(source,"rev-parse","HEAD")==SOURCE and not git(source,"status","--porcelain"),"Exact clean corresponding source required")
    original=source/"android/libs/UVCAndroid-sony-bulk-patched.aar"
    require(sha256(original.read_bytes())==PIN,"Corresponding source AAR does not match shipping artifact")
    header=source/VERSION
    text=header.read_bytes()
    old=b'#define LIBUSB_RC ""'
    require(text.count(old)==1,"Unexpected libusb version source")
    header.write_bytes(text.replace(old,b'#define LIBUSB_RC "'+MARKER+b'"'))
    require(git(source,"diff","--name-only")==str(VERSION),"Unexpected corresponding source modification")

def dynamic_info(data, require_libusb=True):
    with tempfile.TemporaryDirectory() as t:
        p=pathlib.Path(t)/"library.so";p.write_bytes(data)
        sections=subprocess.run(["readelf","--dynamic","--wide",str(p)],check=True,capture_output=True,text=True).stdout
        symbols=subprocess.run(["readelf","--dyn-syms","--wide",str(p)],check=True,capture_output=True,text=True).stdout
    soname=re.findall(r"\(SONAME\).*?\[(.*?)\]",sections)
    needed=set(re.findall(r"\(NEEDED\).*?\[(.*?)\]",sections))
    exports=set()
    for line in symbols.splitlines():
        fields=line.split()
        if len(fields)>=8 and fields[0].endswith(":") and fields[4] in ("GLOBAL","WEAK") and fields[6]!="UND":
            exports.add(fields[7])
    require(len(soname)==1 and (not require_libusb or (len(exports)>10 and "libusb_get_version" in exports)),"Missing expected dynamic ABI")
    return soname[0],needed,exports

def replace(original,built,destination):
    require(sha256(original.read_bytes())==PIN and not destination.exists(),"Exact original AAR and new candidate output required")
    with zipfile.ZipFile(original) as base,zipfile.ZipFile(built) as new:
        base_names=all_entries(base);all_entries(new)
        require(set(MEMBERS)<=set(base_names) and set(MEMBERS)<=set(new.namelist()),"All four rebuilt libusb libraries required")
        for name,abi in sorted(MEMBERS.items()):
            before,after=base.read(name),new.read(name)
            require(MARKER not in before and MARKER in after and before!=after,"Missing actual source marker")
            elf_loads(after,abi)
            soname,needed,exports=dynamic_info(before);new_soname,new_needed,new_exports=dynamic_info(after)
            require(soname==new_soname and needed==new_needed and exports<=new_exports,"Altered native shared library lost existing dynamic ABI")
            for consumer in ("libUVCCamera.so","libuvc.so"):
                path=f"jni/{abi}/{consumer}"
                require(path in base_names and soname in dynamic_info(base.read(path),require_libusb=False)[1],"Expected dynamic consumer missing")
            print(f"{abi}: rebuilt libusb ELF 16KiB, SONAME={soname}, preserved {len(exports)} exported symbols, SHA256={sha256(after)}",flush=True)
        with zipfile.ZipFile(destination,"x") as out:
            for info in base.infolist():
                out.writestr(info,new.read(info.filename) if info.filename in MEMBERS else base.read(info.filename))
    with zipfile.ZipFile(original) as base,zipfile.ZipFile(destination) as out:
        require(set(all_entries(base))==set(all_entries(out)),"Unexpected archive members")
        changed={name for name in base.namelist() if base.read(name)!=out.read(name)}
        require(changed==set(MEMBERS),"Only the four replaceable LGPL shared objects may change")
        native_inventory(out,"jni/")
    print("Recipient-relinked AAR SHA256:",sha256(destination.read_bytes()),flush=True)

def stage(app,source):
    require(app!=ROOT and ROOT not in app.parents and not (app/".git").exists(),"Only disposable non-repository app copy allowed")
    require(git(source,"rev-parse","HEAD")==SOURCE and git(source,"diff","--name-only")==str(VERSION),"Wrong source change")
    require(MARKER in (source/VERSION).read_bytes(),"Missing source modification")
    original=app/"app/libs/UVCAndroid-sony-bulk-patched.aar"
    built=source/"third_party/UVCAndroid/libuvccamera/build/outputs/aar/libuvccamera-release.aar"
    candidate=original.with_name("recipient-relink-test.aar")
    replace(original,built,candidate)
    fingerprint=sha256(candidate.read_bytes())
    gradle=app/"app/build.gradle";text=gradle.read_text()
    require(text.count(PIN)==1 and text.count("UVCAndroid-sony-bulk-patched.aar")==2,"Unexpected source pin layout")
    gradle.write_text(text.replace(PIN,fingerprint).replace("UVCAndroid-sony-bulk-patched.aar",candidate.name))
    print("Original shipping AAR unchanged; disposable app explicitly uses modified per-ABI AAR.")

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("mode",choices=("prepare","stage"));p.add_argument("--source",required=True,type=pathlib.Path)
    p.add_argument("--app",type=pathlib.Path)
    a=p.parse_args()
    if a.mode=="prepare":prepare(a.source.resolve())
    else:stage(a.app.resolve(),a.source.resolve())
