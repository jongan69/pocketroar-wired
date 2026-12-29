#!/usr/bin/env python3
import argparse, json, pathlib, zipfile
from verify_play_package import *
from stage_recipient_relink import MEMBERS, MARKER
p=argparse.ArgumentParser(description="Verify disposable unsigned relink fixture, never for distribution")
for name in ("app","held","bundletool","build-tools"):
    p.add_argument("--"+name,required=True,type=pathlib.Path)
args=p.parse_args()
root=args.app.resolve()
require(not (root/".git").exists(),"Disposable non-repository app required")
held=args.held.resolve()
fixture=root/'app/libs/held-recipient-relink-fixture.aar'
pinned_uvc_bytes(root/'app/libs/UVCAndroid-sony-bulk-patched.aar',held)
with zipfile.ZipFile(held) as base,zipfile.ZipFile(fixture) as z:
    require(all_entries(base)==all_entries(z),"Fixture inventory differs")
    require({n for n in base.namelist() if base.read(n)!=z.read(n)}==set(MEMBERS),"Unexpected fixture changes")
    require(all(MARKER in z.read(n) and MARKER not in base.read(n) for n in MEMBERS),"Marker missing")
    hashes={(abi,lib):sha256(z.read(f"jni/{abi}/{lib}")) for abi in EXPECTED_ABIS for lib in UVC_LIBS}
notices={str(x.relative_to(root)):x.read_bytes() for x in (root/'licenses').rglob('*') if x.is_file()}
notices.update({n:(root/n).read_bytes() for n in ("LICENSE","THIRD_PARTY_NOTICES.md")})
notices.update({n:(root/'docs'/n).read_bytes() for n in ("RECIPIENT_NATIVE_REBUILD.md","runtime-license-inventory.json")})
notices.update(verify_runtime_legal(root,root/'app/build/generated/pocketroarRuntimeNotices'))
aab=root/'app/build/outputs/bundle/release/app-release.aab'; apk=root/'app/build/outputs/apk/release/app-release-unsigned.apk'
sentinels=("wired-test","rtmp://127.0.0.1:19355/live","play-ci-lab-sentinel","play-ci-sentinel")
bundletool=str(args.bundletool)
sdk=args.build_tools
require(sha256(pathlib.Path(bundletool).read_bytes())=="a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29","Bundletool pin")
run("java","-jar",bundletool,"validate","--bundle="+str(aab))
m=manifest_info(run("java","-jar",bundletool,"dump","manifest","--bundle="+str(aab),"--module=base"))
require("PAGE_ALIGNMENT_16K" in run("java","-jar",bundletool,"dump","config","--bundle="+str(aab)),"AAB alignment")
a=inspect_zip(aab,"base/",notices,set(hashes),sentinels,hashes)
b=inspect_zip(apk,"",notices,set(hashes),sentinels,hashes)
run(str(sdk/'zipalign'),"-c","-P","16","4",str(apk))
verify_packaged_backup(apk,sdk/'aapt2')
cfg=(root/'app/build/generated/source/buildConfig/release/com/pocketroar/wired/BuildConfig.java').read_text()
require("WIRED_DEBUG_MODE = false;" in cfg and "WIRED_OWNER_PHONE_FALLBACK = false;" in cfg,"Unexpected flags")
print(json.dumps({"status":"HELD-RECIPIENT-PACKAGING-ONLY","distributionReady":False,"runtimeVerified":False,
"aabSha256":sha256(aab.read_bytes()),"apkSha256":sha256(apk.read_bytes()),"fixtureSha256":sha256(fixture.read_bytes()),
"aab":a,"apk":b,"manifest":m,"bundle16KB":True,"zipalign16KB":True},sort_keys=True))
