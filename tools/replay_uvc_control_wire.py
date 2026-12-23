#!/usr/bin/env python3
"""Actual pinned native query serializer, simulated USB control endpoint."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
from replay_pinned_uvc import COMMIT, SOURCE, SOURCE_HASH, ROOT

HEADER_BASE = "third_party/UVCAndroid/libuvccamera/src/main/jni/libuvc/include/libuvc/"
HEADERS = {
    "libuvc_internal.h": "d295068b201e89685360b010c14364d434cc57f698f46bb5e4de84da7414b8be",
    "libuvc.h": "60f1358e1b62ea87e0e17eb3ddc1812229a00ea614d91a604e724b5dcf3b1488",
}


def read_locked(checkout, path, expected):
    b = subprocess.check_output(["git", "-C", str(checkout), "show", COMMIT + ":" + path],
        env={**os.environ, "GIT_NO_LAZY_FETCH": "1"})
    if hashlib.sha256(b).hexdigest() != expected:
        raise ValueError("Pinned source/header hash mismatch: " + path)
    return b.decode().replace("\r\n", "\n")


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--sdk-checkout", type=Path, required=True)
    args = p.parse_args()
    source = read_locked(args.sdk_checkout, SOURCE, SOURCE_HASH)
    internal = read_locked(args.sdk_checkout, HEADER_BASE + "libuvc_internal.h", HEADERS["libuvc_internal.h"])
    header = read_locked(args.sdk_checkout, HEADER_BASE + "libuvc.h", HEADERS["libuvc.h"])
    start = source.index("uvc_error_t uvc_query_stream_ctrl(")
    query = source[start:source.index("\n}\n", start)+3]
    endian = internal[internal.index("#define QW_TO_LONG"):internal.index("/** Selects the nth item")]
    start = header.index("typedef struct uvc_stream_ctrl {")
    control = header[start:header.index("} uvc_stream_ctrl_t;", start)+len("} uvc_stream_ctrl_t;")]
    with tempfile.TemporaryDirectory(prefix="wired-uvc-wire-") as tmp:
        d = Path(tmp)
        (d / "pinned-control-query.inc").write_text(query)
        (d / "pinned-control-helpers.inc").write_text(endian + "\n" + control)
        binary = d / "wire"
        subprocess.run(["cc", "-std=c11", "-g", "-O1", "-Wall", "-Wextra", "-Werror",
            "-Wno-sign-compare", "-fsanitize=address,undefined", "-fno-sanitize-recover=all",
            "-no-pie", "-I", str(d), str(ROOT/"tools/native_uvc_control_wire.c"), "-o", str(binary)],check=True,timeout=45)
        subprocess.run([str(binary)],check=True,timeout=15)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
