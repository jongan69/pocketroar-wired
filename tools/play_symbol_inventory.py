#!/usr/bin/env python3
"""Report actual AAB crash-symbol coverage; never synthesize or upload symbols."""
import argparse
import hashlib
import json
import pathlib
import re
import struct
import zipfile

SYMBOL_PREFIX = "BUNDLE-METADATA/com.android.tools.build.debugsymbols/"
MAPPING_PATH = "BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map"


def require(ok, message):
    if not ok:
        raise ValueError(message)


def elf_debug_info(data):
    require(len(data) >= 64 and data[:4] == b"\x7fELF" and data[5] == 1, "Expected little-endian ELF")
    cls = data[4]
    machine = struct.unpack_from("<H", data, 18)[0]
    require(cls in (1, 2), "Invalid ELF class")
    if cls == 2:
        where = struct.unpack_from("<Q", data, 40)[0]
        entry, count, names_idx = struct.unpack_from("<HHH", data, 58)
        fmt = "<IIQQQQIIQQ"
    else:
        where = struct.unpack_from("<I", data, 32)[0]
        entry, count, names_idx = struct.unpack_from("<HHH", data, 46)
        fmt = "<IIIIIIIIII"
    require(entry >= struct.calcsize(fmt) and 0 < count < 0xff00 and
            0 < names_idx < count and where + entry * count <= len(data), "Invalid ELF section table")
    sections = [struct.unpack_from(fmt, data, where + i * entry) for i in range(count)]

    def body(s):
        require(s[4] + s[5] <= len(data), "ELF section out of bounds")
        return data[s[4]:s[4] + s[5]]

    names = body(sections[names_idx])
    identified = {}
    for s in sections:
        i = s[0]
        end = names.find(b"\0", i)
        require(i < len(names) and end >= i, "Invalid ELF section name")
        name = names[i:end].decode("ascii")
        require(name not in identified, "Duplicate ELF section name")
        identified[name] = s
    note = identified.get(".note.gnu.build-id")
    build_id = None
    if note:
        n = body(note)
        require(len(n) >= 16, "Truncated GNU build ID note")
        ns, ds, kind = struct.unpack_from("<III", n)
        start = 12 + ((ns + 3) & ~3)
        require(n[12:12+ns] == b"GNU\0" and kind == 3 and 0 < ds <= 64 and start + ds <= len(n),
                "Invalid GNU build ID note")
        build_id = n[start:start+ds].hex()
    def nonempty(name):
        s = identified.get(name)
        return s is not None and s[5] > 0 and s[1] != 8 and bool(body(s))
    return {
        "elfClass": cls, "elfMachine": machine, "buildId": build_id,
        "symbolTable": nonempty(".symtab"), "dynamicSymbols": nonempty(".dynsym"),
        "dwarfInfo": nonempty(".debug_info") or nonempty(".zdebug_info"),
        "dwarfLine": nonempty(".debug_line") or nonempty(".zdebug_line"),
    }


def inventory(aab):
    with zipfile.ZipFile(aab) as z:
        names = z.namelist()
        require(len(names) == len(set(names)), "Duplicate bundle ZIP entry")
        actual = {}
        for name in names:
            match = re.fullmatch(r"base/lib/([^/]+)/([^/]+\.so)", name)
            if not match:
                continue
            data = z.read(name)
            info = elf_debug_info(data)
            actual[match.groups()] = {**info, "payloadSha256": hashlib.sha256(data).hexdigest(),
                                      "matchingDebugMetadata": None}
        require(actual and all(x["buildId"] for x in actual.values()), "Native build-ID evidence missing")
        for name in names:
            if not name.startswith(SYMBOL_PREFIX) or name.endswith("/"):
                continue
            match = re.fullmatch(r"([^/]+)/([^/]+\.so)\.(?:sym|dbg)", name[len(SYMBOL_PREFIX):])
            require(match and match.groups() in actual, "Unrecognized or unmatched native debug metadata")
            row = actual[match.groups()]
            info = elf_debug_info(z.read(name))
            require(info["buildId"] == row["buildId"] and info["elfClass"] == row["elfClass"] and
                    info["elfMachine"] == row["elfMachine"], "Native debug metadata build-ID/ABI mismatch")
            require(info["symbolTable"] or info["dwarfInfo"] or info["dwarfLine"],
                    "Native debug metadata is stripped; no useful symbol information")
            require(row["matchingDebugMetadata"] is None, "Duplicate debug metadata for native library")
            row["matchingDebugMetadata"] = {"path": name, "symbolTable": info["symbolTable"],
                                            "dwarfInfo": info["dwarfInfo"], "dwarfLine": info["dwarfLine"]}
        mapping = MAPPING_PATH in names
        require(not mapping or bool(z.read(MAPPING_PATH).strip()), "Empty embedded mapping file")
        return {
            "embeddedMappingPresent": mapping,
            "nativeLibraries": len(actual),
            "nativeLibrariesWithMatchingDebugMetadata": sum(r["matchingDebugMetadata"] is not None for r in actual.values()),
            "nativeLibrariesWithEmbeddedSymbolTable": sum(r["symbolTable"] for r in actual.values()),
            "nativeLibrariesWithEmbeddedDwarf": sum(r["dwarfInfo"] or r["dwarfLine"] for r in actual.values()),
            "native": [{"abi": a, "library": n, **r} for (a, n), r in sorted(actual.items())],
        }


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--aab", type=pathlib.Path, required=True)
    args = p.parse_args()
    print(json.dumps(inventory(args.aab), sort_keys=True))
