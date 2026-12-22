#!/usr/bin/env python3
"""Replace only the two opt-in Java types in a verified original AAR.
No native library, resource, manifest, or other Java class changes.
"""
import hashlib
import io
import pathlib
import sys
import zipfile

ORIGINAL = "4f12863b00c3410c766e22bcd98d6cf38c145998aff8d43a7cab1f05d0d162d9"
PREFIX = ("com/herohan/uvcapp/CameraInternal", "com/serenegiant/usb/UVCParam")

def selected(name):
    return any(name == p + ".class" or (name.startswith(p + "$") and name.endswith(".class")) for p in PREFIX)

def main():
    if len(sys.argv) != 4:
        raise SystemExit("usage: repack-direct-aar.py ORIGINAL_AAR COMPILED_CLASSES_DIR OUTPUT_AAR")
    source, classes, output = map(pathlib.Path, sys.argv[1:])
    if output.resolve() == source.resolve():
        raise SystemExit("never overwrite the verified original AAR")
    assert hashlib.sha256(source.read_bytes()).hexdigest() == ORIGINAL
    with zipfile.ZipFile(source) as aar, zipfile.ZipFile(io.BytesIO(aar.read("classes.jar"))) as jar:
        candidates = {p.relative_to(classes).as_posix(): p.read_bytes()
                      for p in classes.rglob("*.class") if selected(p.relative_to(classes).as_posix())}
        required = {p + ".class" for p in PREFIX}
        if not required.issubset(candidates):
            raise SystemExit("missing compiled direct-surface classes")
        old_selected = {n for n in jar.namelist() if selected(n)}
        if old_selected != set(candidates):
            raise SystemExit(f"class set changed: old={sorted(old_selected)} new={sorted(candidates)}")
        buffer = io.BytesIO()
        with zipfile.ZipFile(buffer, "w") as result:
            for entry in jar.infolist():
                result.writestr(entry, candidates[entry.filename] if entry.filename in candidates else jar.read(entry.filename))
        output.parent.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(output, "w") as result:
            for entry in aar.infolist():
                result.writestr(entry,buffer.getvalue() if entry.filename == "classes.jar" else aar.read(entry.filename))
    with zipfile.ZipFile(source) as a, zipfile.ZipFile(output) as b:
        assert a.namelist() == b.namelist()
        for name in a.namelist():
            if name != "classes.jar":
                assert a.read(name) == b.read(name), name
        with zipfile.ZipFile(io.BytesIO(a.read("classes.jar"))) as x, zipfile.ZipFile(io.BytesIO(b.read("classes.jar"))) as y:
            assert x.namelist() == y.namelist()
            for name in x.namelist():
                if not selected(name):
                    assert x.read(name) == y.read(name), name
    print("native libraries, other Java classes and resources byte-identical")
    print("candidate SHA256:", hashlib.sha256(output.read_bytes()).hexdigest())
if __name__ == "__main__":
    main()
