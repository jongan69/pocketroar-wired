#!/usr/bin/env python3
"""Separate, default-off, owner-approved internal beta draft lane. No activation."""
import argparse
import hashlib
import io
import json
import os
import pathlib
import re
import zipfile

from play_draft import API, UPLOAD, PlayError, prepare_internal_draft, transport
from play_release_identity import commit, git, sha, version
from qualify_internal_candidate import qualify
from play_track_state import track_digest
from verify_play_package import PACKAGE, manifest_info, require

CONFIRMATION = "PREPARE_NEXT_INTERNAL_BETA_DRAFT_ONLY"
OBSERVE_CONFIRMATION = "OBSERVE_INTERNAL_BETA_ONLY"
WORKFLOW = "jongan69/pocketroar-wired/.github/workflows/play-internal-beta-draft.yml@refs/heads/main"
TRACK = "internal"


def source_version(root):
    gradle = (root / "app/build.gradle").read_text()
    codes = re.findall(r"\bversionCode\s+(\d+)", gradle)
    names = re.findall(r"\bversionName\s+['\"]([^'\"]+)['\"]", gradle)
    require(len(codes) == len(names) == 1, "Ambiguous source version")
    code, name = int(codes[0]), names[0]
    require(version(code) and re.fullmatch(r"\d+\.\d+\.\d+-internal(?:\.\d+)?", name),
            "Nonproduction internal version required")
    return code, name


def checked_config(cfg, observe=False):
    require(cfg.get("schemaVersion") == 1 and cfg.get("package") == PACKAGE and
            cfg.get("track") == TRACK and cfg.get("observationEnabled" if observe else "enabled") is True and
            all(cfg.get(k) is False for k in ("productionEnabled", "closedTestingEnabled", "promotionEnabled")),
            "Separate internal beta automation is disabled or scope is unsafe")
    b = cfg.get("bootstrap", {})
    require(b.get("initialInternalVersionCode") == 2 and sha(b.get("initialInternalBundleSha256")) and
            isinstance(b.get("initialInternalReleaseReference"), str) and b["initialInternalReleaseReference"].strip() and
            sha(b.get("uploadCertificateSha256")) and b.get("testingAccessConfigured") is True and isinstance(b.get("testingAccessReference"), str) and
            b["testingAccessReference"].strip(), "Existing internal release and scoped testing access evidence required")
    return b


def preflight(root, a, env, protected=False, observe=False):
    require(env.get("GITHUB_REPOSITORY") == "jongan69/pocketroar-wired" and
            env.get("GITHUB_REF") == "refs/heads/main" and env.get("GITHUB_WORKFLOW_REF") == WORKFLOW and
            env.get("GITHUB_EVENT_NAME") == "workflow_dispatch" and
            env.get("PLAY_BETA_CONSOLE_EXCLUSIVE") == "true" and
            a.confirmation == (OBSERVE_CONFIRMATION if observe else CONFIRMATION),
            "Exact owner-dispatched main internal beta workflow required")
    if protected:
        key = "PLAY_INTERNAL_BETA_OBSERVE_ENABLED" if observe else "PLAY_INTERNAL_BETA_DRAFT_ENABLED"
        require(env.get(key) == "true", "Protected internal beta environment disabled")
    b = checked_config(json.loads((root / "docs/play-internal-beta-automation.json").read_text()), observe=observe)
    if protected:
        require(env.get("PLAY_UPLOAD_CERT_SHA256") == b["uploadCertificateSha256"],
                "Protected upload certificate does not match approved initial upload key")
    require(commit(a.expected_commit) and env.get("GITHUB_SHA") == a.expected_commit and
            git("rev-parse", "HEAD", root=root) == a.expected_commit and
            git("rev-parse", "refs/remotes/origin/main", root=root) == a.expected_commit,
            "Exact current main source mismatch")
    if observe:
        return {"package": PACKAGE, "track": TRACK, "sourceCommit": a.expected_commit}
    require(version(a.previous_version) and version(a.version_code) and a.previous_version >= 2 and
            a.version_code > a.previous_version and a.version_code >= 3,
            "Version must advance beyond first internal version and current prior release")
    require(sha(a.previous_bundle_sha256) and sha(a.expected_target_digest) and sha(a.unsigned_sha256),
            "Explicit prior artifact, target state and reviewed unsigned digest required")
    if a.previous_version == 2:
        require(a.previous_bundle_sha256 == b["initialInternalBundleSha256"], "Initial version 2 digest mismatch")
    require(source_version(root) == (a.version_code, a.version_name), "Requested version differs from exact source")
    strict_gate = json.loads((root / "docs/play-release-gate.json").read_text())
    require(strict_gate.get("ready") is False, "Stable release gate and beta lane are independent")
    return {"package": PACKAGE, "track": TRACK, "sourceCommit": a.expected_commit,
            "versionCode": a.version_code, "versionName": a.version_name}


def payload_hashes(data):
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        names = z.namelist()
        require(len(names) == len(set(names)), "Duplicate bundle entries")
        require(z.testzip() is None, "Invalid bundle ZIP")
        return {n: hashlib.sha256(z.read(n)).hexdigest() for n in names if not n.endswith("/")}


def verify_signed(unsigned, signed):
    source, result = payload_hashes(unsigned), payload_hashes(signed)
    require(all(result.get(n) == h for n, h in source.items()), "Signing altered unsigned payload")
    signature = set(result) - set(source)
    require(signature and all(re.fullmatch(r"META-INF/[^/]+\.(?:MF|SF|RSA|DSA|EC)", n, re.I)
                              for n in signature) and any(n.endswith(".SF") for n in signature) and
            any(n.endswith((".RSA", ".DSA", ".EC")) for n in signature),
            "Signed bundle missing exact signing-only metadata")


def strict_transport(call, version_code, previous_version, previous_sha):
    """Permit only the exact internal draft adapter's endpoints, guard all artifact versions."""
    def restricted(method, url, body=None, content_type="application/json"):
        lifecycle = API + "/tracks/internal/releases"
        edit_api = re.fullmatch(re.escape(API) + r"/edits/([A-Za-z0-9_-]+)(.*)", url)
        upload = re.fullmatch(re.escape(UPLOAD) + r"/edits/[A-Za-z0-9_-]+/bundles\?uploadType=media", url)
        allowed = url == lifecycle and method == "GET" or url == API + "/edits" and method == "POST"
        if edit_api:
            tail = edit_api[2]
            allowed = allowed or (method, tail) in {
                ("DELETE", ""), ("GET", "/tracks/internal"), ("GET", "/bundles"),
                ("PUT", "/tracks/internal"), ("POST", ":validate"),
                ("POST", ":commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW&changesNotSentForReview=true"),
            }
        if upload:
            allowed = allowed or method == "POST"
        if not allowed:
            raise PlayError("Beta adapter attempted unapproved endpoint")
        if method == "PUT":
            releases = body.get("releases", []) if isinstance(body, dict) else []
            if (body.get("track") != TRACK or len(releases) != 2 or
                    releases[0].get("status") != "completed" or releases[0].get("versionCodes") != [str(previous_version)] or
                    releases[1].get("status") != "draft" or releases[1].get("versionCodes") != [str(version_code)]):
                raise PlayError("Beta adapter may only preserve prior completed internal and add one draft")
        result = call(method, url, body, content_type)
        if url == lifecycle:
            states = result.get("releases")
            if not isinstance(states, list) or any(r.get("releaseLifecycleState") !=
                    "RELEASE_LIFECYCLE_STATE_PUBLISHED" for r in states):
                raise PlayError("Internal draft/review already pending; reconcile Console before retry")
        if edit_api and method == "GET" and edit_api[2] == "/bundles":
            bundles = result.get("bundles")
            apks = call("GET", API + "/edits/" + edit_api[1] + "/apks", None, "application/json").get("apks")
            if not isinstance(bundles, list) or not isinstance(apks, list):
                raise PlayError("Missing global artifact inventory")
            records = bundles + apks
            if any(type(x.get("versionCode")) is not int or not 1 <= x["versionCode"] < version_code for x in records):
                raise PlayError("Version must be globally new, above every existing bundle/APK")
            prior = [b for b in bundles if b["versionCode"] == previous_version]
            if len(prior) != 1 or prior[0].get("sha256", "").lower() != previous_sha:
                raise PlayError("Previously published internal bundle digest mismatch")
        return result
    return restricted


def observe_internal(call):
    """Use a disposable edit only to read exact internal state; always discard it."""
    lifecycle = call("GET", API + "/tracks/internal/releases").get("releases")
    require(isinstance(lifecycle, list) and 0 < len(lifecycle) < 20 and all(
        r.get("track") == TRACK and r.get("releaseLifecycleState") == "RELEASE_LIFECYCLE_STATE_PUBLISHED"
        for r in lifecycle), "Pending/unknown internal release; do not create an edit")
    edit = call("POST", API + "/edits", {}).get("id")
    require(isinstance(edit, str) and re.fullmatch(r"[A-Za-z0-9_-]+", edit), "Invalid edit ID")
    base = API + "/edits/" + edit
    try:
        current = call("GET", base + "/tracks/internal")
        releases = current.get("releases", [])
        require(current.get("track") == TRACK and len(releases) == 1 and
                releases[0].get("status") == "completed", "Exactly one active internal release required")
        digest = track_digest(current)
        previous = int(releases[0]["versionCodes"][0])
        require(previous >= 2 and any(r.get("activeArtifacts") == [{"versionCode": previous}]
                    for r in lifecycle), "Active internal bundle not confirmed published")
        bundles = call("GET", base + "/bundles").get("bundles")
        apks = call("GET", base + "/apks").get("apks")
        require(isinstance(bundles, list) and isinstance(apks, list) and all(
            type(x.get("versionCode")) is int and 1 <= x["versionCode"] <= 2100000000
            for x in bundles + apks), "Incomplete global artifact inventory")
        prior = [x for x in bundles if x["versionCode"] == previous]
        require(len(prior) == 1 and sha(prior[0].get("sha256", "").lower()), "Active internal AAB digest absent")
        require(call("GET", API + "/tracks/internal/releases").get("releases") == lifecycle, "Internal state changed")
        outcome = {"track": TRACK, "previousVersionCode": previous,
                   "previousBundleSha256": prior[0]["sha256"].lower(),
                   "expectedTargetDigest": digest, "maxArtifactVersionCode": max(x["versionCode"] for x in bundles + apks),
                   "activationAuthorized": False, "sentForReview": False}
    finally:
        call("DELETE", base)
    return outcome


def prepare(a, identity, unsigned, signed, receipt, xml, run_id, call):
    provenance = qualify(receipt, unsigned, a.version_code, a.version_name, a.expected_commit, run_id)
    require(provenance["unsignedAabSha256"] == a.unsigned_sha256, "Unsigned build differs from owner-reviewed candidate")
    require(manifest_info(xml) == provenance["manifest"], "Signed manifest differs from exact qualified internal candidate")
    verify_signed(unsigned, signed)
    require(hashlib.sha256(signed).hexdigest() == a.signed_sha256, "Signed bundle changed after signature verification")
    out = prepare_internal_draft(strict_transport(call, a.version_code, a.previous_version, a.previous_bundle_sha256),
                                 signed, a.version_code, a.version_name, TRACK, a.previous_version, a.expected_target_digest)
    require(out.get("sentForReview") is False and out.get("status") == "draft-edit-committed", "Unexpected beta draft outcome")
    return {**out, "source": identity, "buildProvenance": provenance, "activationAuthorized": False}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("action", choices=("source-version", "preflight", "observe-preflight", "protected-preflight", "protected-observe-preflight", "observe", "qualify", "prepare"))
    p.add_argument("--expected-commit")
    p.add_argument("--version-code", type=int)
    p.add_argument("--version-name")
    p.add_argument("--previous-version", type=int)
    p.add_argument("--previous-bundle-sha256")
    p.add_argument("--expected-target-digest")
    p.add_argument("--unsigned-sha256")
    p.add_argument("--confirmation")
    p.add_argument("--unsigned", type=pathlib.Path)
    p.add_argument("--signed", type=pathlib.Path)
    p.add_argument("--signed-sha256")
    p.add_argument("--package-receipt", type=pathlib.Path)
    p.add_argument("--manifest-xml", type=pathlib.Path)
    args = p.parse_args()
    root = pathlib.Path(".")
    if args.action == "source-version":
        code, name = source_version(root)
        print(f"{code} {name}")
        return
    identity = preflight(root, args, os.environ, protected=args.action not in ("preflight", "observe-preflight"),
                         observe=args.action in ("observe-preflight", "protected-observe-preflight", "observe"))
    if args.action in ("preflight", "observe-preflight", "protected-preflight", "protected-observe-preflight"):
        print(json.dumps(identity, sort_keys=True))
        return
    if args.action == "observe":
        print(json.dumps(observe_internal(transport(os.environ.get("PLAY_ACCESS_TOKEN"))), sort_keys=True))
        return
    receipt = json.loads(args.package_receipt.read_text())
    unsigned = args.unsigned.read_bytes()
    run = os.environ.get("GITHUB_RUN_ID")
    candidate = qualify(receipt, unsigned, args.version_code, args.version_name, args.expected_commit, run)
    require(candidate["unsignedAabSha256"] == args.unsigned_sha256, "Unsigned build differs from owner-reviewed candidate")
    if args.action == "qualify":
        print(json.dumps(candidate, sort_keys=True))
        return
    result = prepare(args, identity, unsigned, args.signed.read_bytes(), receipt, args.manifest_xml.read_text(),
                     run, transport(os.environ.get("PLAY_ACCESS_TOKEN")))
    print(json.dumps(result, sort_keys=True))


if __name__ == "__main__":
    main()
