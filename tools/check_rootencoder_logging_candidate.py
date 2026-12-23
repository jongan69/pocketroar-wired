#!/usr/bin/env python3
"""Verify source-only RootEncoder log patch against exact 2.8.2 archive.
No network, SDK install, or production dependency change.
"""
import argparse
import hashlib
import json
import pathlib
import subprocess
import tarfile
import tempfile

ROOT = pathlib.Path(__file__).resolve().parents[1]
PATCH = ROOT / "docs/patches/rootencoder-2.8.2-redact-rtmp-logs.patch"
SPEC = PATCH.with_suffix(".json")


def digest(data):
    return hashlib.sha256(data).hexdigest()


def verify(archive):
    spec = json.loads(SPEC.read_text())
    if digest(archive.read_bytes()) != spec["archiveSha256"]:
        raise ValueError("RootEncoder source archive SHA-256 mismatch")
    delta = PATCH.read_text().splitlines()
    changed = [line for line in delta if line.startswith(("+", "-"))
               and not line.startswith(("+++", "---"))]
    if not changed or any(not line[1:].strip().startswith("Log.") for line in changed):
        raise ValueError("Patch must alter Android logging statements only")
    with tempfile.TemporaryDirectory(prefix="wired-rootencoder-log-audit-") as tmp:
        tree = pathlib.Path(tmp)
        with tarfile.open(archive, "r:gz") as tar:
            for relative, hashes in spec["files"].items():
                # Extract exact named regular files only, no paths from untrusted archive.
                parts = pathlib.PurePosixPath(relative)
                if parts.is_absolute() or ".." in parts.parts:
                    raise ValueError("Unsafe audited source path")
                member = tar.getmember(f"RootEncoder-{spec['sourceTag']}/{relative}")
                if not member.isfile() or member.size > 1024 * 1024:
                    raise ValueError("Unexpected source file")
                with tar.extractfile(member) as stream:
                    before = stream.read()
                if digest(before) != hashes["before"]:
                    raise ValueError(f"Preimage mismatch: {relative}")
                dest = tree / relative
                dest.parent.mkdir(parents=True, exist_ok=True)
                dest.write_bytes(before)
        subprocess.run(["patch", "--batch", "--fuzz=0", "-p1", "-i", str(PATCH)],
                       cwd=tree, check=True, capture_output=True)
        for relative, hashes in spec["files"].items():
            if digest((tree / relative).read_bytes()) != hashes["after"]:
                raise ValueError(f"Patched file hash mismatch: {relative}")
    print(f"PASS source-only exact patch: {len(spec['files'])} files, {len(changed) // 2} logging statements; no SDK build or installed dependency change")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("archive", type=pathlib.Path)
    verify(parser.parse_args().archive)
