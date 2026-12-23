#!/usr/bin/env python3
"""Characterize the exact Sony patched native assembler; never opens USB."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parent.parent
COMMIT = "b789e93cb6cbcd4a0e5528e82da58c964de567a1"
SOURCE = "third_party/UVCAndroid/libuvccamera/src/main/jni/libuvc/src/stream.c"
SOURCE_HASH = "07d58c378170120ba19258f3a7197b231708f0c8bf0910f1767d72395e42259d"
AAR_HASH = "4f12863b00c3410c766e22bcd98d6cf38c145998aff8d43a7cab1f05d0d162d9"


def extract(source):
    if hashlib.sha256(source).hexdigest() != SOURCE_HASH:
        raise ValueError("Native upstream source does not match exact pinned hash")
    native = source.decode().replace("\r\n", "\n")
    names = ("uvc_error_t uvc_stream_ctrl(", "static int _uvc_stream_params_negotiated(", "uvc_error_t uvc_probe_stream_ctrl(",
             "void _uvc_process_payload(")
    functions = []
    for name in names:
        start = native.index(name)
        end = native.index("\n}\n", start) + 3
        functions.append(native[start:end])
    return "\n\n".join(functions) + "\n"


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--sdk-checkout", type=Path, required=True, help="Existing local expo-sony-camera checkout")
    p.add_argument("--characterize-pinned-baseline", action="store_true",
        help="Permit only the exact known defects to be characterized; normal release gate stays failing")
    args = p.parse_args()
    if hashlib.sha256((ROOT / "app/libs/UVCAndroid-sony-bulk-patched.aar").read_bytes()).hexdigest() != AAR_HASH:
        p.error("shipping AAR differs; qualify new source and binary explicitly")
    source = subprocess.check_output(["git", "-C", str(args.sdk_checkout), "show", COMMIT + ":" + SOURCE],
        env={**os.environ, "GIT_NO_LAZY_FETCH": "1"})
    functions = extract(source)
    with tempfile.TemporaryDirectory(prefix="wired-uvc-replay-") as tmp:
        d = Path(tmp)
        (d / "pinned-functions.inc").write_text(functions)
        fixture = d / "fixture.jpg"
        subprocess.run(["ffmpeg", "-nostdin", "-v", "error", "-f", "lavfi", "-i",
            "testsrc2=size=1280x720:rate=30", "-frames:v", "1", "-c:v", "mjpeg", "-q:v", "3",
            "-threads", "1", str(fixture)], check=True, timeout=30)
        binary = d / "replay"
        subprocess.run(["cc", "-std=c11", "-g", "-O1", "-Wall", "-Wextra", "-Werror",
            "-fsanitize=address,undefined", "-fno-sanitize-recover=all", "-no-pie",
            "-I", str(d), str(ROOT / "tools/native_uvc_replay.c"), "-o", str(binary)],
            check=True, timeout=45)
        run = subprocess.run([str(binary), str(fixture)], capture_output=True, text=True, timeout=15)
        print("Pinned SDK source", COMMIT, SOURCE_HASH, "shipping AAR", AAR_HASH)
        print(run.stdout, end="")
        if run.stderr:
            print(run.stderr, end="")
        expected = re.findall(r"^KNOWN-GAP (.*)$",run.stdout,re.M)
        known = [
            "second standard UVC payload header contaminates JPEG bytes",
            "frame cap publishes truncated MJPEG without EOI",
            "SOI split over transfers loses frame",
            "failed SET_CUR and GET_CUR incorrectly succeed on unchanged struct",
        ]
        if args.characterize_pinned_baseline and run.returncode == 2 and expected == known and not run.stderr:
            print("Baseline characterization succeeded; release gate FAILS these known defects.")
            return 0
        return run.returncode if run.returncode >= 0 else 1


if __name__ == "__main__":
    raise SystemExit(main())
