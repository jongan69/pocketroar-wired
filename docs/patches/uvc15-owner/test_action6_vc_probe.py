#!/usr/bin/env python3
"""Extract exact candidate C functions from pinned original SDK patch checkout.
No Android, USB, camera, provider, AAR or APK operations.
"""
from pathlib import Path
import subprocess,tempfile,hashlib,sys
root=Path(sys.argv[1])
assert subprocess.check_output(["git","-C",str(root),"rev-parse","HEAD"],text=True).strip()=="b789e93cb6cbcd4a0e5528e82da58c964de567a1"
base=root/"third_party/UVCAndroid/libuvccamera/src/main/jni/libuvc"
device=(base/"src/device.c").read_text();stream=(base/"src/stream.c").read_text()
internal=(base/"include/libuvc/libuvc_internal.h").read_text();header=(base/"include/libuvc/libuvc.h").read_text()
def extract(src, name):
    start=src.index(name)
    stop=src.index("\n}\n",start)+3
    return src[start:stop]
def sha(p):return hashlib.sha256(p.read_bytes()).hexdigest()
print("Candidate source SHA256",sha(base/"src/device.c"),sha(base/"src/stream.c"),flush=True)
with tempfile.TemporaryDirectory(prefix="action6-vc-probe-") as td:
    d=Path(td)
    # Skip the declaration earlier in device.c.
    start=device.index("/** @internal\n * @brief Parse a VideoControl header.")
    (d/"vc.inc").write_text(extract(device[start:],"uvc_error_t uvc_parse_vc_header("))
    (d/"query.inc").write_text(extract(stream,"uvc_error_t uvc_query_stream_ctrl("))
    (d/"probe.inc").write_text(extract(stream,"static int _uvc_stream_params_negotiated(")+"\n"+extract(stream,"uvc_error_t uvc_probe_stream_ctrl("))
    (d/"commit.inc").write_text(extract(stream,"uvc_error_t uvc_stream_ctrl("))
    (d/"select.inc").write_text(extract(stream,"uvc_error_t uvc_get_stream_ctrl_format_size("))
    endian=internal[internal.index("#define QW_TO_LONG"):internal.index("/** Selects the nth item")]
    start=header.index("typedef struct uvc_stream_ctrl {")
    control=header[start:header.index("} uvc_stream_ctrl_t;",start)+len("} uvc_stream_ctrl_t;")]
    (d/"helpers.inc").write_text(endian+"\n"+control)
    binary=d/"test"
    subprocess.run(["cc","-std=c11","-g","-O1","-Wall","-Wextra","-Werror","-Wno-sign-compare",
      "-fsanitize=address,undefined","-fno-sanitize-recover=all","-I",str(d),str(Path(__file__).with_name("native_action6_vc_probe.c")),"-o",str(binary)],check=True)
    subprocess.run([str(binary)],check=True,timeout=15)
