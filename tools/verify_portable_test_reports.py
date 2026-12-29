#!/usr/bin/env python3
"""Fail closed if the exact portable Android tests did not execute and pass."""
import argparse
from collections import Counter
from pathlib import Path
import xml.etree.ElementTree as ET

EXPECTED = {
    ("com.pocketroar.wired.DeviceStatusDeviceTest", "launchDisplaysAccessibleDeviceStatusBeforeConnecting"),
    ("com.pocketroar.wired.PortableLocalEncoderDeviceTest", "syntheticSourceRecordsDecodableLocalH264WithoutNetwork"),
    ("com.pocketroar.wired.PortableLocalEncoderDeviceTest", "portraitSyntheticSourceRecordsDecodableLocalH264WithoutNetwork"),
}


def verify_reports(directory: Path, *, expected=EXPECTED):
    observed = Counter()
    failed = []
    reports = sorted(directory.glob("TEST-*.xml"))
    if not reports:
        raise ValueError("No managed Android test XML results")
    for report in reports:
        if report.stat().st_size > 4 * 1024 * 1024:
            raise ValueError("Unexpectedly large instrumentation XML")
        root = ET.parse(report).getroot()
        for case in root.iter("testcase"):
            key = (case.get("classname"), case.get("name"))
            observed[key] += 1
            if any(case.find(tag) is not None for tag in ("failure", "error", "skipped")):
                failed.append(key)
    if set(observed) != expected or any(n != 1 for n in observed.values()) or failed:
        raise ValueError(f"Wrong/duplicate/failed/skipped portable tests; observed={dict(observed)}, failed={failed}")
    return len(observed)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("report_dir", type=Path)
    args = p.parse_args()
    try:
        count = verify_reports(args.report_dir)
    except (OSError, ET.ParseError, ValueError) as exc:
        p.exit(1, f"Portable test evidence rejected: {exc}\n")
    print(f"PASS: {count} exact portable instrumentation cases executed, none skipped or failed")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
