import hashlib
import io
import json
import os
import pathlib
import subprocess
import sys
import tempfile
import types
import unittest
import zipfile
from unittest.mock import patch

from play_draft import API, UPLOAD, PlayError
from play_internal_beta_draft import (CONFIRMATION, OBSERVE_CONFIRMATION, WORKFLOW,
    checked_config, observe_internal, preflight, prepare, source_version, strict_transport)
from play_track_state import track_digest
from verify_play_package import EXPECTED_ABIS

ROOT = pathlib.Path(__file__).resolve().parents[1]
REAL_CONFIG = json.loads((ROOT / "docs/play-internal-beta-automation.json").read_text())
COMMIT = "a" * 40
PREVIOUS_SHA = REAL_CONFIG["bootstrap"]["initialInternalBundleSha256"]
PRIOR = {"track": "internal", "releases": [{"name": "0.1.0-internal (2)", "versionCodes": ["2"], "status": "completed"}]}
ARGS = types.SimpleNamespace(expected_commit=COMMIT, version_code=3, version_name="0.1.1-internal",
    previous_version=2, previous_bundle_sha256=PREVIOUS_SHA, expected_target_digest=track_digest(PRIOR),
    unsigned_sha256="b"*64, confirmation=CONFIRMATION)
ENV = {"GITHUB_REPOSITORY": "jongan69/pocketroar-wired", "GITHUB_REF": "refs/heads/main",
       "GITHUB_WORKFLOW_REF": WORKFLOW, "GITHUB_EVENT_NAME": "workflow_dispatch", "GITHUB_SHA": COMMIT,
       "PLAY_BETA_CONSOLE_EXCLUSIVE": "true", "PLAY_INTERNAL_BETA_DRAFT_ENABLED": "true",
       "PLAY_INTERNAL_BETA_OBSERVE_ENABLED": "true",
       "PLAY_UPLOAD_CERT_SHA256": REAL_CONFIG["bootstrap"]["uploadCertificateSha256"]}
MANIFEST = """<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.pocketroar.wired" android:versionCode="3" android:versionName="0.1.1-internal">
<uses-sdk android:minSdkVersion="26" android:targetSdkVersion="36"/>
<uses-permission android:name="android.permission.INTERNET"/><uses-permission android:name="android.permission.CAMERA"/><uses-permission android:name="android.permission.RECORD_AUDIO"/>
<uses-feature android:name="android.hardware.usb.host" android:required="true"/>
<application android:label="PocketRoar Wired" android:allowBackup="false" android:usesCleartextTraffic="false"/>
</manifest>"""


def approved_config():
    return {**REAL_CONFIG, "enabled": True, "observationEnabled": True, "bootstrap": {**REAL_CONFIG["bootstrap"],
        "testingAccessConfigured": True, "testingAccessReference": "synthetic-only"}}


def fixture(signed=False, payload=b"unchanged"):
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as z:
        z.writestr("base/dex/classes.dex", payload)
        if signed:
            z.writestr("META-INF/MANIFEST.MF", b"synthetic")
            z.writestr("META-INF/TEST.SF", b"synthetic")
            z.writestr("META-INF/TEST.RSA", b"synthetic")
    return buf.getvalue()


def receipt(data):
    shape = {"abis": sorted(EXPECTED_ABIS), "nativeEntries": 20, "minNativeAlignment": 16384, "legalFiles": 20, "dexFiles": 3}
    return {"manifest": {"package": "com.pocketroar.wired", "versionCode": 3, "versionName": "0.1.1-internal",
        "label": "PocketRoar Wired", "targetSdk": 36}, "unsigned": True, "storeReadyGateChecked": False,
        "releaseGateReady": False, "bundleRequests16KB": True, "apkZipalign16KB": True,
        "aabSha256": hashlib.sha256(data).hexdigest(), "aab": shape, "apk": shape}


def fake_transport(*, higher=None, same=None, previous_sha=PREVIOUS_SHA, pending=False, uncertain=False):
    calls = []
    def call(method, url, body=None, content_type="application/json"):
        calls.append((method, url, body))
        if url == API + "/tracks/internal/releases":
            return {"releases": [{"track": "internal", "activeArtifacts": [{"versionCode": 2}],
                "releaseLifecycleState": "RELEASE_LIFECYCLE_STATE_DRAFT" if pending else "RELEASE_LIFECYCLE_STATE_PUBLISHED"}]}
        if url == API + "/edits" and method == "POST":
            return {"id": "fixture"}
        if url.endswith("/tracks/internal") and method == "GET":
            return PRIOR
        if url.endswith("/bundles"):
            return {"bundles": [{"versionCode": 2, "sha256": previous_sha}] +
                    ([{"versionCode": same, "sha256": "f"*64}] if same else [])}
        if url.endswith("/apks"):
            return {"apks": [{"versionCode": higher}] if higher else []}
        if url.startswith(UPLOAD):
            return {"versionCode": 3, "sha256": hashlib.sha256(body).hexdigest()}
        if method == "PUT":
            return body
        if ":commit" in url and uncertain:
            raise PlayError("synthetic ambiguous commit")
        return {}
    return calls, call


class InternalBetaDraftTests(unittest.TestCase):
    def test_default_off_cli_and_exact_source_version(self):
        with tempfile.TemporaryDirectory() as d:
            root = pathlib.Path(d)
            (root / "app").mkdir()
            gradle = root / "app/build.gradle"
            gradle.write_text('versionCode 3\nversionName "0.1.1-internal"\n')
            self.assertEqual(source_version(root), (3, "0.1.1-internal"))
            gradle.write_text('versionCode 3\nversionName "1.0.0"\n')
            with self.assertRaises(ValueError):
                source_version(root)
        with self.assertRaisesRegex(ValueError, "disabled"):
            checked_config(REAL_CONFIG)
        call = subprocess.run([sys.executable, str(ROOT / "tools/play_internal_beta_draft.py"), "observe-preflight",
            "--expected-commit", COMMIT, "--confirmation", OBSERVE_CONFIRMATION],
            cwd=ROOT, env={**os.environ, **ENV}, capture_output=True, text=True)
        self.assertNotEqual(call.returncode, 0)
        self.assertIn("automation is disabled", call.stderr)

    def test_exact_scope_and_version_before_credentials(self):
        with tempfile.TemporaryDirectory() as d, patch("play_internal_beta_draft.git", return_value=COMMIT):
            root = pathlib.Path(d)
            (root / "docs").mkdir()
            (root / "app").mkdir()
            (root / "docs/play-internal-beta-automation.json").write_text(json.dumps(approved_config()))
            (root / "docs/play-release-gate.json").write_text('{"ready": false}')
            (root / "app/build.gradle").write_text('versionCode 3\nversionName "0.1.1-internal"\n')
            self.assertEqual(preflight(root, ARGS, ENV, protected=True)["versionCode"], 3)
            observer = types.SimpleNamespace(expected_commit=COMMIT, confirmation=OBSERVE_CONFIRMATION)
            self.assertEqual(preflight(root, observer, ENV, protected=True, observe=True)["track"], "internal")
            # Observation may be allowed while the entire draft lane remains disabled.
            (root / "docs/play-internal-beta-automation.json").write_text(json.dumps({**approved_config(), "enabled": False}))
            self.assertEqual(preflight(root, observer, {**ENV, "PLAY_INTERNAL_BETA_DRAFT_ENABLED":"false"},
                                       protected=True, observe=True)["track"], "internal")
            with self.assertRaisesRegex(ValueError, "disabled"):
                preflight(root, ARGS, ENV, protected=True)
            with self.assertRaisesRegex(ValueError, "disabled"):
                preflight(root, observer, {**ENV, "PLAY_INTERNAL_BETA_OBSERVE_ENABLED":"false"},
                          protected=True, observe=True)
            (root / "docs/play-internal-beta-automation.json").write_text(json.dumps(approved_config()))
            for updates in ({"version_code": 2}, {"previous_version": 3}, {"previous_bundle_sha256": "0"*64},
                            {"version_name": "1.0.0"}, {"unsigned_sha256": "missing"}, {"confirmation": "activate"}):
                with self.assertRaises(ValueError):
                    preflight(root, types.SimpleNamespace(**{**vars(ARGS), **updates}), ENV, protected=True)
            for updates in ({"GITHUB_REF": "refs/heads/feature"}, {"GITHUB_WORKFLOW_REF": "other"},
                            {"PLAY_INTERNAL_BETA_DRAFT_ENABLED": "false"}, {"GITHUB_SHA": "b"*40},
                            {"PLAY_BETA_CONSOLE_EXCLUSIVE": "false"}, {"PLAY_UPLOAD_CERT_SHA256": "0"*64}):
                with self.assertRaises(ValueError):
                    preflight(root, ARGS, {**ENV, **updates}, protected=True)
            (root / "docs/play-release-gate.json").write_text('{"ready": true}')
            with self.assertRaisesRegex(ValueError, "independent"):
                preflight(root, ARGS, ENV, protected=True)

    def test_observation_discards_edit_never_uploads_or_commits(self):
        calls, call = fake_transport()
        out = observe_internal(call)
        self.assertEqual(out["previousVersionCode"], 2)
        self.assertEqual(out["previousBundleSha256"], PREVIOUS_SHA)
        self.assertEqual(out["expectedTargetDigest"], track_digest(PRIOR))
        self.assertEqual(out["maxArtifactVersionCode"], 2)
        self.assertEqual(calls[-1][:2], ("DELETE", API + "/edits/fixture"))
        self.assertFalse(any(u.startswith(UPLOAD) or ":commit" in u or m == "PUT" for m, u, _ in calls))
        calls, call = fake_transport(pending=True)
        with self.assertRaises(ValueError):
            observe_internal(call)
        self.assertEqual(len(calls), 1)

    def run_draft(self, call, unsigned=None, signed=None, **updates):
        u = unsigned or fixture()
        s = signed or fixture(signed=True)
        a = types.SimpleNamespace(**{**vars(ARGS), "unsigned_sha256": hashlib.sha256(u).hexdigest(),
            "signed_sha256": hashlib.sha256(s).hexdigest(), **updates})
        return prepare(a, {"sourceCommit": COMMIT}, u, s, receipt(u), MANIFEST, "12345", call)

    def test_exact_mock_draft_preserves_completed_and_never_activates(self):
        calls, call = fake_transport()
        out = self.run_draft(call)
        self.assertEqual(out["status"], "draft-edit-committed")
        self.assertFalse(out["sentForReview"])
        self.assertFalse(out["activationAuthorized"])
        put = [body for method, _, body in calls if method == "PUT"][0]
        self.assertEqual(put["releases"][0], PRIOR["releases"][0])
        self.assertEqual(put["releases"][1]["status"], "draft")
        self.assertIn("changesNotSentForReview=true", calls[-1][1])
        self.assertFalse(any("/tracks/production" in u or "/tracks/beta" in u or "/tracks/closed" in u for _, u, _ in calls))

    def test_unsafe_inventory_and_uncertain_commit_fail_closed(self):
        for flags in ({"higher": 4}, {"same": 3}, {"previous_sha": "1"*64}, {"pending": True}):
            calls, call = fake_transport(**flags)
            with self.assertRaises(PlayError):
                self.run_draft(call)
            self.assertFalse(any(u.startswith(UPLOAD) or ":commit" in u for _, u, _ in calls))
        calls, call = fake_transport(uncertain=True)
        with self.assertRaises(PlayError):
            self.run_draft(call)
        self.assertEqual(sum(":commit" in u for _, u, _ in calls), 1)
        self.assertFalse(any(m == "DELETE" for m, _, _ in calls))

    def test_payload_mismatch_and_cross_track_never_call_provider(self):
        calls, call = fake_transport()
        for kwargs in ({"signed": fixture(signed=True, payload=b"changed")}, {"unsigned_sha256": "0"*64}, {"signed_sha256": "0"*64}):
            with self.assertRaises(ValueError):
                self.run_draft(call, **kwargs)
        with self.assertRaises(PlayError):
            strict_transport(call, 3, 2, PREVIOUS_SHA)("PUT", API+"/edits/fixture/tracks/production", {})
        self.assertEqual(calls, [])


if __name__ == "__main__":
    unittest.main()
