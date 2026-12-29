#!/usr/bin/env python3
"""Verify exact unsigned release package; no signing or publication."""
import argparse
import hashlib
import json
import pathlib
import re
import struct
import subprocess
import xml.etree.ElementTree as ET
import zipfile

from play_symbol_inventory import inventory as symbol_inventory

ANDROID = "{http://schemas.android.com/apk/res/android}"
EXPECTED_ABIS = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40), "x86": (1, 3), "x86_64": (2, 62)}
PAGE = 16384
ORIGINAL_UVC_SHA = "4f12863b00c3410c766e22bcd98d6cf38c145998aff8d43a7cab1f05d0d162d9"
HELD_UVC_SHA = "11f420a729327c2e8a4f3472a29e45433730a85c4187eeeb689eb85f2d114c21"
UVC_LIBS = {"libuvc.so","libUVCCamera.so","libusb1.0.so","libjpeg-turbo212.so","libyuv.so"}
UVC_CHANGED = {"libuvc.so","libUVCCamera.so"}
HELD_UVC_PATCHES = {
    "action6-uvc15.patch":"507535e75cf299888fade0626a1b582438c30a9f36eecd82e68804afa919ebdd",
    "generic-mjpeg/strict-iso-mjpeg.patch":"bdfaeb3c4dea683e728485cae67397784af9d4036b865e644ad5eb4e7cf9e2bf",
    "diagnostics/diagnostics.patch":"a937d66304dad12d3210ae97514fc6c8e6f712d6943a3a7f58ecf52314716dc4",
}

PACKAGE = "com.pocketroar.wired"
REQUIRED_EVIDENCE = {"physical_camera_streaming", "camera_swap_audio_thermal", "official_platform_scope",
                     "native_license_and_relink", "runtime_privacy_and_data_safety", "play_console_test_eligibility",
                     "paid_listing_owner_approval", "exact_release_review"}

def require(ok, message):
    if not ok:
        raise ValueError(message)

def sha256(data):
    return hashlib.sha256(data).hexdigest()

def elf_loads(data, abi):
    require(len(data) >= 64 and data[:4] == b"\x7fELF" and data[5] == 1, "Invalid little-endian ELF")
    cls, machine = EXPECTED_ABIS[abi]
    require(data[4] == cls and struct.unpack_from("<H", data, 18)[0] == machine, "Native ABI mismatch")
    if cls == 2:
        offset = struct.unpack_from("<Q", data, 32)[0]
        size, count = struct.unpack_from("<HH", data, 54)
        minimum = 56
    else:
        offset = struct.unpack_from("<I", data, 28)[0]
        size, count = struct.unpack_from("<HH", data, 42)
        minimum = 32
    require(size >= minimum and count > 0 and offset + count * size <= len(data), "Invalid ELF program table")
    aligns = []
    for i in range(count):
        p = offset + i * size
        if struct.unpack_from("<I", data, p)[0] != 1:
            continue
        if cls == 2:
            fileoff, vaddr = struct.unpack_from("<QQ", data, p + 8)
            alignment = struct.unpack_from("<Q", data, p + 48)[0]
        else:
            fileoff, vaddr = struct.unpack_from("<II", data, p + 4)
            alignment = struct.unpack_from("<I", data, p + 28)[0]
        require(alignment >= PAGE and alignment & (alignment - 1) == 0 and
                (fileoff - vaddr) % PAGE == 0, "Native PT_LOAD not 16 KB compatible")
        aligns.append(alignment)
    require(aligns, "Native ELF has no LOAD segment")
    return min(aligns)

def all_entries(z):
    names = z.namelist()
    require(len(names) == len(set(names)), "Duplicate ZIP entry")
    require(all(not n.startswith("/") and ".." not in pathlib.PurePosixPath(n).parts for n in names), "Unsafe ZIP path")
    return names

def native_inventory(z, prefix):
    found = {}
    for n in all_entries(z):
        if not n.endswith(".so"):
            continue
        require(n.startswith(prefix), "Unexpected native library outside standard module/ABI path")
        parts = n[len(prefix):].split("/")
        require(len(parts) == 2 and parts[0] in EXPECTED_ABIS, "Unknown native ABI")
        found[(parts[0], parts[1])] = elf_loads(z.read(n), parts[0])
    require(set(abi for abi, _ in found) == set(EXPECTED_ABIS), "Expected four supported native ABIs missing")
    return found

def pinned_uvc_bytes(original, candidate=None):
    require(sha256(original.read_bytes()) == ORIGINAL_UVC_SHA, "Pinned original UVC AAR digest mismatch")
    expected={(abi,lib) for abi in EXPECTED_ABIS for lib in UVC_LIBS}
    with zipfile.ZipFile(original) as source:
        require(set(native_inventory(source,"jni/"))==expected, "Original UVC inventory changed")
        if candidate is None:
            return {(abi,lib):sha256(source.read(f"jni/{abi}/{lib}")) for abi,lib in expected}
        require(sha256(candidate.read_bytes()) == HELD_UVC_SHA, "Pinned held UVC AAR digest mismatch")
        with zipfile.ZipFile(candidate) as held:
            require(all_entries(source)==all_entries(held) and set(native_inventory(held,"jni/"))==expected,
                    "Held UVC inventory differs from original")
            changed={n for n in source.namelist() if source.read(n)!=held.read(n)}
            require(changed=={f"jni/{abi}/{lib}" for abi in EXPECTED_ABIS for lib in UVC_CHANGED},
                    "Held UVC must replace only the exact eight reviewed native entries")
            return {(abi,lib):sha256(held.read(f"jni/{abi}/{lib}")) for abi,lib in expected}

def verify_held_uvc_provenance(root, original, candidate, hashes):
    proof_root=root/"docs/patches/uvc15-owner"
    proof=json.loads((proof_root/"all-abi-native-provenance.json").read_text())
    require(proof.get("sourceCommit")=="b789e93cb6cbcd4a0e5528e82da58c964de567a1" and
            proof.get("upstreamCommit")=="fcdae5f9a194e2111d57019176b53470a120415b" and
            proof.get("originalAarSha256")==ORIGINAL_UVC_SHA and proof.get("candidateAarSha256")==HELD_UVC_SHA and
            proof.get("ndkVersion")=="26.1.10909125" and
            proof.get("ndkDarwinArchiveSha256")=="4b0ea6148a9a2337e62a0c0c7ac59ff1edc38d69b81d9c58251897d23f7fa321" and
            proof.get("hostYasmVersion")=="1.3.0" and
            proof.get("hostYasmSourceSha256")=="3dce6601b495f5b3d45b59f7d2492a340ee7e84b5beca17e48f862502bd5603f" and
            proof.get("distributionReady") is False and proof.get("qualifiedPhysicalCamera") is False,
            "Held native provenance identity or status changed")
    require(proof["patches"]==[{"path":name,"sha256":digest} for name,digest in HELD_UVC_PATCHES.items()] and
            all(sha256((proof_root/name).read_bytes())==digest for name,digest in HELD_UVC_PATCHES.items()),
            "Held native source patch digests changed")
    names={f"jni/{abi}/{lib}" for abi,lib in hashes}
    changed={f"jni/{abi}/{lib}" for abi in EXPECTED_ABIS for lib in UVC_CHANGED}
    require(set(proof["libraries"])==names and set(proof["changedEntries"])==changed,
            "Held native provenance inventory changed")
    with zipfile.ZipFile(original) as base,zipfile.ZipFile(candidate) as held:
        for abi,lib in hashes:
            name=f"jni/{abi}/{lib}"; row=proof["libraries"][name]
            require(row["originalSha256"]==sha256(base.read(name)) and
                    row["packagedCandidateSha256"]==sha256(held.read(name))==hashes[(abi,lib)] and
                    row["replacement"]==(name in changed) and row["alignment"]>=PAGE and
                    (name not in changed or (row["rebuiltSha256"]==hashes[(abi,lib)] and
                     row["crossPathReproducibility"]=="byte-identical")),
                    "Held native provenance member mismatch: "+name)

def inspect_zip(file, prefix, notices, expected_native, sentinel, expected_native_hashes=None):
    with zipfile.ZipFile(file) as z:
        names = all_entries(z)
        natives = native_inventory(z, prefix + "lib/")
        require(set(expected_native).issubset(natives), "Pinned UVC native entries missing")
        if expected_native_hashes is not None:
            require(set(expected_native_hashes)==set(expected_native)==set(natives),
                    "Exact native packaged inventory changed")
            require(all(sha256(z.read(f"{prefix}lib/{abi}/{lib}"))==digest
                        for (abi,lib),digest in expected_native_hashes.items()),
                    "Packaged native library differs from exact selected AAR")

        for name, body in notices.items():
            location = prefix + "assets/legal/" + name
            require(location in names and z.read(location) == body, "Missing or changed packaged legal notice: " + name)
        dex_paths = [name for name in names if re.fullmatch(re.escape(prefix) + (r"dex/classes\d*\.dex" if prefix else r"classes\d*\.dex"), name)]
        require(dex_paths, "No compiled DEX files")
        for n in dex_paths:
            b = z.read(n)
            require(not any(value.encode() in b for value in sentinel), "Lab fixture leaked into release DEX")
        if prefix:
            require(not any(re.fullmatch(r"META-INF/[^/]+\.(?:SF|RSA|DSA|EC)", n, re.I) for n in names), "CI AAB must remain unsigned")
        return {"nativeEntries": len(natives), "abis": sorted({x[0] for x in natives}),
                "minNativeAlignment": min(natives.values()), "legalFiles": len(notices), "dexFiles":len(dex_paths)}

def manifest_info(xml):
    m = ET.fromstring(xml)
    a = m.find("application")
    sdk = m.find("uses-sdk")
    require(m.get("package") == PACKAGE and a is not None and sdk is not None, "Unexpected app package/manifest")
    require(sdk.get(ANDROID + "targetSdkVersion") == "36" and sdk.get(ANDROID + "minSdkVersion") == "26", "Unexpected target/min SDK")
    require(a.get(ANDROID + "debuggable", "false") == "false", "Release manifest is debuggable")
    require(a.get(ANDROID + "label") == "PocketRoar Wired", "Release launcher label differs from PocketRoar Wired")
    require(a.get(ANDROID + "allowBackup") == "false" and a.get(ANDROID + "usesCleartextTraffic") == "false", "Release backup/cleartext security changed")
    perms = {p.get(ANDROID + "name") for p in m.findall("uses-permission")}
    require(not perms & {"android.permission.MANAGE_EXTERNAL_STORAGE","android.permission.READ_EXTERNAL_STORAGE",
                         "android.permission.WRITE_EXTERNAL_STORAGE","android.permission.QUERY_ALL_PACKAGES"}, "Unexpected high-risk manifest permission")
    require({"android.permission.INTERNET","android.permission.CAMERA","android.permission.RECORD_AUDIO"} <= perms,
            "Required camera/stream permissions changed")
    # Phone-only and compatible USB capture are distinct, explicitly selected paths.
    # Neither presence of physical hardware nor supported source is inferred from
    # install eligibility. Exact requirements prevent Play silently filtering
    # eligible phone-only or USB-only handsets.
    require(a.get(ANDROID + "fullBackupContent") == "@xml/no_backup_legacy" and
            a.get(ANDROID + "dataExtractionRules") == "@xml/no_backup_rules",
            "Explicit cloud and device-transfer exclusions required")
    optional_capture = {
        "android.hardware.usb.host", "android.hardware.camera.any",
        "android.hardware.camera", "android.hardware.camera.autofocus",
    }
    named_features = [x for x in m.findall("uses-feature") if x.get(ANDROID + "name")]
    require(len(named_features) == len(optional_capture) and
            {x.get(ANDROID + "name") for x in named_features} == optional_capture and
            all(x.get(ANDROID + "required") == "false" for x in named_features),
            "Dual-source optional capture feature contract changed")
    graphics = [x for x in m.findall("uses-feature") if not x.get(ANDROID + "name")]
    require(len(graphics) == 1 and graphics[0].get(ANDROID + "required") == "true" and
            graphics[0].get(ANDROID + "glEsVersion") in {"0x00020000", "0x20000", "131072"},
            "OpenGL ES 2 capture requirement changed")
    exact_permissions = {"android.permission." + name for name in (
        "INTERNET", "CAMERA", "RECORD_AUDIO", "ACCESS_NETWORK_STATE", "WAKE_LOCK",
        "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_CONNECTED_DEVICE",
        "FOREGROUND_SERVICE_CAMERA", "FOREGROUND_SERVICE_MICROPHONE", "POST_NOTIFICATIONS",
    )} | {PACKAGE + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"}
    permission_nodes = [x for x in m if x.tag.startswith("uses-permission")]
    require(len(permission_nodes) == len(exact_permissions) and all(x.tag == "uses-permission" for x in permission_nodes)
            and perms == exact_permissions, "Release permission allowlist changed")
    custom_permissions = m.findall("permission")
    require(len(custom_permissions) == 1 and
            custom_permissions[0].get(ANDROID + "name") == PACKAGE + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION" and
            custom_permissions[0].get(ANDROID + "protectionLevel") in {"signature", "0x2", "0x00000002", "2"},
            "Local receiver signature permission changed")
    services = a.findall("service")
    require(len(services) == 1, "Unexpected release service inventory")
    service = services[0]
    require(service.get(ANDROID + "name") in {".StreamForegroundService", PACKAGE + ".StreamForegroundService"} and
            service.get(ANDROID + "exported") == "false" and service.get(ANDROID + "enabled", "true") == "true" and
            service.get(ANDROID + "stopWithTask") == "true" and not service.findall("intent-filter"),
            "Stream service must be private, task-stoppable and have no external entry filter")
    # ServiceInfo's standard connected device (0x10), camera (0x40) and mic
    # (0x80) flags; bundletool may show the names or their exact bitmask.
    types = service.get(ANDROID + "foregroundServiceType", "")
    named_types = types.split("|")
    require((len(named_types) == 3 and set(named_types) == {"connectedDevice", "camera", "microphone"}) or
            types.lower() in {"0xd0", "0x000000d0", "208"},
            "Exact connected-device/camera/microphone foreground service types required")
    code = m.get(ANDROID + "versionCode", "")
    require(code.isdecimal() and int(code)>0, "Invalid release version code")
    return {"package": PACKAGE, "versionCode": int(code), "versionName": m.get(ANDROID + "versionName", ""),
            "label": a.get(ANDROID + "label", ""), "targetSdk": 36}

NO_BACKUP_DOMAINS = {"root", "file", "database", "sharedpref", "external",
                     "device_root", "device_file", "device_database", "device_sharedpref"}

def backup_rule_contents(legacy_xml, modern_xml):
    def exclusions(node):
        return len(list(node)) == len(NO_BACKUP_DOMAINS) and all(
            child.tag == "exclude" and child.get("path") == "." and
            set(child.attrib) == {"domain", "path"} and not list(child)
            for child in node
        ) and {child.get("domain") for child in node} == NO_BACKUP_DOMAINS
    legacy = ET.fromstring(legacy_xml)
    modern = ET.fromstring(modern_xml)
    require(legacy.tag == "full-backup-content" and not legacy.attrib and exclusions(legacy), "Legacy backup must exclude all data domains")
    require(modern.tag == "data-extraction-rules" and not modern.attrib and [c.tag for c in modern] == ["cloud-backup", "device-transfer"] and
            modern[0].attrib == {"disableIfNoEncryptionCapabilities": "true"} and not modern[1].attrib and
            exclusions(modern[0]) and exclusions(modern[1]), "Cloud/device transfer must explicitly exclude all data domains")

def parse_aapt_backup_tree(text):
    """Decode aapt2's restricted backup XML tree; unexpected constructs fail."""
    stack = []
    root = None
    for line in text.splitlines():
        if not line.strip():
            continue
        elem = re.fullmatch(r"( *)E: ([a-z-]+) \(line=\d+\)", line)
        attr = re.fullmatch(r'( *)A: ([A-Za-z]+)=(?:"([a-z_.]+)" \(Raw: "\3"\)|(true|false))', line)
        if elem:
            indent=len(elem.group(1))
            node=ET.Element(elem.group(2))
            while stack and stack[-1][0] >= indent:
                stack.pop()
            if stack:
                stack[-1][1].append(node)
            else:
                require(root is None, "Unexpected additional backup XML root")
                root=node
            stack.append((indent,node))
        elif attr:
            require(stack and len(attr.group(1)) > stack[-1][0] and
                    attr.group(2) not in stack[-1][1].attrib, "Malformed compiled backup attribute")
            stack[-1][1].set(attr.group(2),attr.group(3) or attr.group(4))
        else:
            raise ValueError("Unexpected compiled backup XML structure")
    require(root is not None, "Missing compiled backup XML root")
    return ET.tostring(root,encoding="unicode")

def verify_packaged_backup(apk, aapt2):
    resources=run(str(aapt2),"dump","resources",str(apk))
    manifest=run(str(aapt2),"dump","xmltree","--file","AndroidManifest.xml",str(apk))
    decoded=[]
    for name, attribute in [("no_backup_legacy","fullBackupContent"),("no_backup_rules","dataExtractionRules")]:
        matches=re.findall(r"(?m)^ +resource (0x[0-9a-fA-F]+) xml/"+name+
                           r"\s*$\n +\(\) \(file\) (res/[A-Za-z0-9_./-]+\.xml) type=XML$",resources)
        require(len(matches)==1 and ".." not in pathlib.PurePosixPath(matches[0][1]).parts,
                "Missing exact compiled backup resource")
        rid,path=matches[0]
        attr=re.findall(r"(?m)^ +A: http://schemas.android.com/apk/res/android:"+attribute+
                        r"\(0x[0-9a-fA-F]+\)=@(0x[0-9a-fA-F]+)$",manifest)
        require(attr==[rid],"APK backup rule resource ID does not match manifest")
        decoded.append(parse_aapt_backup_tree(run(str(aapt2),"dump","xmltree","--file",path,str(apk))))
    backup_rule_contents(*decoded)

def gate_approved(gate, manifest, expected_code):
    require(isinstance(gate,dict) and gate.get("schemaVersion") == 1 and gate.get("ready") is True, "Release gate not approved")
    require(manifest["versionCode"] == expected_code == gate.get("versionCode") and expected_code >= 2, "Approved version code mismatch; lab must not ship")
    name = manifest["versionName"]
    require(name == gate.get("versionName") and re.fullmatch(r"\d+\.\d+\.\d+", name), "Lab/pre-release version cannot ship")
    require(manifest["label"] == "PocketRoar Wired", "Final Play label not qualified")
    evidence = gate.get("evidence", {})
    require(isinstance(evidence,dict) and set(evidence) == REQUIRED_EVIDENCE and
            all(isinstance(v,dict) and v.get("passed") is True and isinstance(v.get("reference"),str) and v["reference"].strip()
                for v in evidence.values()), "Missing explicit release evidence")
    require(gate.get("priceUsdCents") == 999, "Approved paid SKU mismatch")
    require(isinstance(gate.get("ownerApprovalReference"),str) and gate["ownerApprovalReference"].strip(),
            "Exact owner review reference required")

def verify_runtime_legal(root, runtime_dir):
    expected_file=root/"docs/runtime-license-inventory.json"
    expected=json.loads(expected_file.read_text())
    index=json.loads((runtime_dir/"index.json").read_text())
    require(expected.get("schemaVersion")==index.get("schemaVersion")==1,"Runtime inventory schema mismatch")
    declared_items={item["coordinate"]:item for item in expected["components"]}
    declared={item["coordinate"]:(item["license"],item["source"]) for item in expected["components"]}
    components=index["components"]
    actual={item["coordinate"]:(item["license"],item["source"]) for item in components}
    require(len(actual)==len(components)==len(expected["components"]) and actual==declared,"Runtime license coverage mismatch")
    # Independent digest check against exact Gradle dependency verification metadata.
    metadata=ET.parse(root/"gradle/verification-metadata.xml").getroot()
    ns={"v":"https://schema.gradle.org/dependency-verification"}
    pins={}
    for c in metadata.findall(".//v:component",ns):
        coordinate=":".join(c.get(k) for k in ("group","name","version"))
        for a in c.findall("v:artifact",ns):
            pins[(coordinate,a.get("name"))]={v.get("value") for v in a.findall("v:sha256",ns)}
    used=set()
    for component in components:
        coordinate=component["coordinate"]
        artifacts=component["artifacts"]
        require(component["metadataOnly"]==(not artifacts),"Wrong metadata-only runtime record")
        declaration=declared_items[coordinate]
        if declaration.get("licenseText"):
            text_path=declaration["licenseText"]
            require(text_path.startswith("licenses/") and ".." not in pathlib.PurePosixPath(text_path).parts and
                component.get("licenseText")==text_path and component.get("licenseTextSha256")==declaration["licenseTextSha256"] and
                component.get("licenseSource")==declaration.get("licenseSource") and
                sha256((root/text_path).read_bytes())==declaration["licenseTextSha256"],
                "Missing or altered authoritative license text: "+coordinate)
        elif not component["metadataOnly"]:
            require(any("license" in n["entry"].lower() for a in artifacts for n in a["notices"]),"Missing original runtime license text")
        for a in artifacts:
            require(a["sha256"] in pins.get((coordinate,a["file"]),set()),"Unpinned resolved runtime artifact digest: "+coordinate)
            for item in a["notices"]:
                h=item["sha256"]
                require(re.fullmatch(r"[0-9a-f]{64}",h) is not None,"Invalid original notice hash")
                path=runtime_dir/"texts"/(h+".txt")
                require(path.is_file() and sha256(path.read_bytes())==h,"Missing or altered original notice")
                used.add(h)
    require(used==set(index["textSha256"]),"Runtime original text coverage mismatch")
    actual_texts={p.name for p in (runtime_dir/"texts").iterdir() if p.is_file()}
    require(actual_texts=={h+".txt" for h in used},"Unexpected runtime text output")
    require(used,"No original runtime notices were extracted")
    return {"runtime/"+str(p.relative_to(runtime_dir)):p.read_bytes() for p in runtime_dir.rglob("*") if p.is_file()}

def run(*args):
    return subprocess.run(args, check=True, capture_output=True, text=True).stdout

def main():
    p = argparse.ArgumentParser()
    p.add_argument("--aab", type=pathlib.Path, required=True)
    p.add_argument("--apk", type=pathlib.Path, required=True)
    p.add_argument("--buildconfig", type=pathlib.Path, required=True)
    p.add_argument("--bundletool", type=pathlib.Path, required=True)
    p.add_argument("--zipalign", type=pathlib.Path, required=True)
    p.add_argument("--repo-root", type=pathlib.Path, default=pathlib.Path("."))
    p.add_argument("--expected-version-code", type=int)
    p.add_argument("--runtime-notices",type=pathlib.Path,required=True)
    p.add_argument("--require-store-ready", action="store_true")
    p.add_argument("--held-native-aar", type=pathlib.Path,
                   help="Exact locally pinned unsigned-only candidate; never store-ready")
    args = p.parse_args()
    require(not(args.held_native_aar and args.require_store_ready),
            "Held all-ABI native candidate cannot qualify any store release")
    root = args.repo_root
    cfg = args.buildconfig.read_text()
    require(re.search(r"\bWIRED_DEBUG_MODE\s*=\s*false\s*;", cfg) and
            all(re.search(r"\b" + field + r'\s*=\s*""\s*;', cfg) for field in ("WIRED_LAB_SERVER","WIRED_LAB_KEY")),
            "Release BuildConfig exposes lab mode or values")
    require(re.search(r"\bWIRED_OWNER_PHONE_FALLBACK\s*=\s*false\s*;",cfg),
            "Release BuildConfig exposes owner phone experiment")
    notices = {str(x.relative_to(root)):x.read_bytes() for x in (root / "licenses").rglob("*") if x.is_file()}
    notices.update({n:(root/n).read_bytes() for n in ("LICENSE","THIRD_PARTY_NOTICES.md")})
    notices.update({n:(root/"docs"/n).read_bytes() for n in ("RECIPIENT_NATIVE_REBUILD.md","runtime-license-inventory.json")})
    notices.update(verify_runtime_legal(root,args.runtime_notices))
    rules = root/"app/src/main/res/xml"
    backup_rule_contents((rules/"no_backup_legacy.xml").read_text(),(rules/"no_backup_rules.xml").read_text())
    require(len(notices)>=11, "Incomplete existing legal bundle")
    expected_native_hashes=pinned_uvc_bytes(root/"app/libs/UVCAndroid-sony-bulk-patched.aar",args.held_native_aar)
    expected_native=set(expected_native_hashes)
    if args.held_native_aar:
        verify_held_uvc_provenance(root,root/"app/libs/UVCAndroid-sony-bulk-patched.aar",
                                    args.held_native_aar,expected_native_hashes)

    require(sha256(args.bundletool.read_bytes())=="a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29", "Pinned bundletool SHA mismatch")
    run("java","-jar",str(args.bundletool),"validate","--bundle="+str(args.aab))
    manifest = manifest_info(run("java","-jar",str(args.bundletool),"dump","manifest","--bundle="+str(args.aab),"--module=base"))
    config = run("java","-jar",str(args.bundletool),"dump","config","--bundle="+str(args.aab))
    require("PAGE_ALIGNMENT_16K" in config and "PAGE_ALIGNMENT_4K" not in config, "Bundle requests non-16 KB generated APK alignment")
    sentinels = ("wired-test","rtmp://127.0.0.1:19355/live","play-ci-lab-sentinel","play-ci-sentinel")
    a = inspect_zip(args.aab,"base/",notices,expected_native,sentinels,expected_native_hashes)
    apk = inspect_zip(args.apk,"",notices,expected_native,sentinels,expected_native_hashes)
    run(str(args.zipalign),"-c","-P","16","4",str(args.apk))
    verify_packaged_backup(args.apk,args.zipalign.parent/"aapt2")
    with zipfile.ZipFile(args.aab) as bundle:
        require(all(bundle.getinfo("base/res/xml/"+name+".xml").file_size > 0
                    for name in ("no_backup_legacy","no_backup_rules")), "Missing AAB backup resource")
    require(a["nativeEntries"]==apk["nativeEntries"] and a["abis"]==apk["abis"], "AAB/APK native set mismatch")
    gate = json.loads((root/"docs/play-release-gate.json").read_text())
    if args.require_store_ready:
        gate_approved(gate,manifest,args.expected_version_code)
    print(json.dumps({"manifest":manifest,"aab":a,"apk":apk,"aabSha256":sha256(args.aab.read_bytes()),
                      "bundleRequests16KB":True,"apkZipalign16KB":True,"storeReadyGateChecked":args.require_store_ready,
                      "releaseGateReady":gate.get("ready") is True,"unsigned":True,
                      "nativeCandidateHeld":args.held_native_aar is not None,
                      "selectedNativeAarSha256":HELD_UVC_SHA if args.held_native_aar else ORIGINAL_UVC_SHA,
                      "crashDiagnostics":symbol_inventory(args.aab)},sort_keys=True))

if __name__ == "__main__":
    main()
