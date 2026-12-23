#!/usr/bin/env python3
"""Stage only patched common/rtmp AARs in an isolated, disposable app copy.
This is CI-only. Refuses the tracked repo, keeps original module dependencies,
and updates exactly four verified metadata digests in the copy.
"""
import argparse
import hashlib
import json
import pathlib
import re
import shutil
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[1]
GROUP = "com.github.pedroSG94.RootEncoder"
VERSION = "2.8.2"
LOCKS = {
    "common": (
        "b2a2eafdc1111b58dc3b7041e2a2f7d9c5489dfe943b24974bb885b16c32cfba",
        "6c513b5386c71e2aa445c291d609e9fe49ecfb902f7f00083791b3ee28516ee6"),
    "rtmp": (
        "944dcb5ec31d10783f996cc80e671114a656eb27f77aa70d0e9fe799935ebed5",
        "8aba5f8ae62668b9c42c129bfa5e61ca263b98681e1e8ce87f0f1f30f5945e86"),
}


def sha(data, algorithm="sha256"):
    return hashlib.new(algorithm, data).hexdigest()


def replace_digest(xml, module, artifact, old, new):
    pattern = (r'(<component group="' + re.escape(GROUP) + r'" name="' + module +
               r'" version="' + VERSION + r'">.*?</component>)')
    found = re.findall(pattern, xml, flags=re.S)
    if len(found) != 1:
        raise ValueError(f"Unexpected component lock: {module}")
    block = found[0]
    pattern = (r'(<artifact name="' + re.escape(artifact) + r'">\s*<sha256 value=")' +
               old + r'(")')
    changed, count = re.subn(pattern, lambda x: x.group(1) + new + x.group(2), block)
    if count != 1:
        raise ValueError(f"Expected exact artifact preimage: {artifact}")
    return xml.replace(block, changed, 1)


def stage(app, upstream, metadata, local_repo):
    app = app.resolve()
    local_repo = local_repo.resolve()
    # The workflow creates a git-archive copy outside the real checkout.
    if app == ROOT or ROOT in app.parents or (app / ".git").exists():
        raise ValueError("Refuse modifying tracked app checkout")
    if app == local_repo or app in local_repo.parents or local_repo in app.parents:
        raise ValueError("Local Maven repository must be isolated from app copy")
    if local_repo.exists():
        raise ValueError("Candidate local repository must not already exist")
    vendored_repo = app / "third_party/rootencoder/maven"
    vendored = vendored_repo.is_dir()
    verification = app / "gradle/verification-metadata.xml"
    xml = verification.read_text()
    original_xml = xml
    hashes = {}
    for module, (old_aar, old_module) in LOCKS.items():
        candidate = upstream / module / "build/outputs/aar" / f"{module}-release.aar"
        if not zipfile.is_zipfile(candidate):
            raise ValueError(f"Missing candidate AAR for {module}")
        with zipfile.ZipFile(candidate) as aar:
            if "classes.jar" not in aar.namelist():
                raise ValueError(f"{module} candidate has no classes.jar")
        data = candidate.read_bytes()
        new_aar = sha(data)
        if new_aar == old_aar:
            raise ValueError(f"{module} did not change; refusing baseline")
        name = f"{module}-{VERSION}"
        raw_module = (metadata / f"{name}.module").read_bytes()
        if sha(raw_module) != old_module:
            raise ValueError(f"Original module metadata hash mismatch: {module}")
        model = json.loads(raw_module)
        for variant in model["variants"]:
            files = variant.get("files", [])
            if len(files) != 1 or files[0]["name"] != f"{name}.aar" or files[0]["sha256"] != old_aar:
                raise ValueError(f"Unexpected module artifact metadata: {module}")
            f = files[0]
            f["size"] = len(data)
            for algorithm in ("sha512", "sha256", "sha1", "md5"):
                f[algorithm] = sha(data, algorithm)
        new_module_bytes = (json.dumps(model, indent=2) + "\n").encode()
        new_module = sha(new_module_bytes)
        folder = local_repo / GROUP.replace(".", "/") / module / VERSION
        folder.mkdir(parents=True)
        shutil.copyfile(candidate, folder / f"{name}.aar")
        (folder / f"{name}.module").write_bytes(new_module_bytes)
        if vendored:
            # Production switch already uses the qualified bytes. Compare both
            # rebuild outputs and original-graph-derived metadata byte-for-byte;
            # never substitute a different candidate or weaken verification.
            expected_folder = vendored_repo / GROUP.replace(".", "/") / module / VERSION
            if (expected_folder / f"{name}.aar").read_bytes() != data or (
                    expected_folder / f"{name}.module").read_bytes() != new_module_bytes:
                raise ValueError(f"Vendored dependency differs from exact rebuild: {module}")
            xml = replace_digest(xml, module, f"{name}.aar", new_aar, new_aar)
            xml = replace_digest(xml, module, f"{name}.module", new_module, new_module)
        else:
            xml = replace_digest(xml, module, f"{name}.aar", old_aar, new_aar)
            xml = replace_digest(xml, module, f"{name}.module", old_module, new_module)
        hashes[module] = {"aar_sha256": new_aar, "module_sha256": new_module}
    if vendored:
        settings = (app / "settings.gradle").read_text()
        probe = (app / "app/src/androidTest/java/com/pocketroar/wired/DeviceStatusDeviceTest.java").read_text()
        if (xml != original_xml or 'url = uri("third_party/rootencoder/maven")' not in settings
                or "exclusiveContent" not in settings
                or any(f'includeModule("{GROUP}", "{module}")' not in settings for module in LOCKS)
                or probe.count("RootEncoderLoggingDeviceProbe.requireNoLeaks();") != 1
                or "RootEncoderLoggingDeviceProbe.characterize();" in probe):
            raise ValueError("Vendored shipping lock, exclusive routing or strict privacy test differs")
        print(json.dumps({"shipping_vendor_matches_exact_rebuild": True, "modules": hashes}, sort_keys=True))
        return
    if xml == original_xml:
        raise ValueError("No candidate substitution")
    verification.write_text(xml)
    settings = app / "settings.gradle"
    s = settings.read_text()
    anchor = "  repositories {\n    google(); mavenCentral()"
    if s.count(anchor) != 1:
        raise ValueError("Expected exact existing app dependency repository stanza")
    replacement = """  repositories {
    exclusiveContent {
      forRepository {
        maven {
          url = uri(""" + json.dumps(str(local_repo)) + """)
          metadataSources { gradleMetadata() }
        }
      }
      filter {
        includeModule("com.github.pedroSG94.RootEncoder", "common")
        includeModule("com.github.pedroSG94.RootEncoder", "rtmp")
      }
    }
    google(); mavenCentral()"""
    settings.write_text(s.replace(anchor, replacement, 1))
    probe = app / "app/src/androidTest/java/com/pocketroar/wired/DeviceStatusDeviceTest.java"
    content = probe.read_text()
    if content.count("RootEncoderLoggingDeviceProbe.characterize();") != 1:
        raise ValueError("Expected exact baseline test call")
    probe.write_text(content.replace("RootEncoderLoggingDeviceProbe.characterize();",
                                     "RootEncoderLoggingDeviceProbe.requireNoLeaks();"))
    print(json.dumps({"temporary_candidate_only": True, "modules": hashes}, sort_keys=True))


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    for option in ("app", "upstream", "metadata", "local-repo"):
        p.add_argument("--" + option, type=pathlib.Path, required=True)
    a = p.parse_args()
    stage(a.app, a.upstream, a.metadata, a.local_repo)
