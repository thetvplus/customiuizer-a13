#!/usr/bin/env python3
from __future__ import annotations

import argparse
import os
import re
from datetime import date, datetime, timezone
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent


MONTHLY = re.compile(r"r([0-9]{2}(?:0[1-9]|1[0-2]))")
CALVER = re.compile(rf"{MONTHLY.pattern}(?:\.([1-9][0-9]*))?")
VERSION = re.compile(rf"(?:{CALVER.pattern}|r13\.[0-9]+\.[0-9]+)")


def source_version(text: str) -> tuple[str, int]:
    names = re.findall(r'^val\s+lastVersionName\s*=\s*"([^"]+)"\s*$', text, re.M)
    codes = re.findall(r"^val\s+lastVersion\s*=\s*([0-9]+)\s*$", text, re.M)
    if len(names) != 1 or len(codes) != 1 or not VERSION.fullmatch(names[0]) or not 1 <= int(codes[0]) <= 2_100_000_000:
        raise ValueError("missing or invalid A13 lastVersion/lastVersionName")
    return names[0], int(codes[0])


def version_order(name: str) -> tuple[int, ...]:
    if not VERSION.fullmatch(name):
        raise ValueError(f"Invalid release name {name}")
    stable = CALVER.fullmatch(name)
    if stable:
        return 1, int(stable[1]), int(stable[2] is None), int(stable[2] or 0)
    return (0, *map(int, name[1:].split(".")))


def monthly_release(previous: str) -> str:
    stable = CALVER.fullmatch(previous)
    if not stable or not stable[2]:
        raise ValueError("Monthly finalization requires an open daily series")
    return f"r{stable[1]}"


def next_release(previous: str, day: date) -> str:
    month = day.strftime("%y%m")
    if not VERSION.fullmatch(previous):
        raise ValueError("Unrecognized previous A13 release")
    stable = CALVER.fullmatch(previous)
    if stable and stable[1] > month:
        raise ValueError("Release month precedes the latest stable release")
    if stable and stable[1] == month and not stable[2]:
        raise ValueError("This month is already final")
    sequence = int(stable[2]) + 1 if stable and stable[1] == month else 1
    return f"r{month}.{sequence}"


def validate_metadata(gradle: str, changelogs: dict[str, str], tag: str | None = None) -> tuple[str, int]:
    version_name, version_code = source_version(gradle)
    for filename, text in changelogs.items():
        first = re.search(r"(?m)^## (r[0-9]\S*)(?=\s|$)", text)
        if not first or first[1] != version_name:
            raise ValueError(f"{filename} top version differs from {version_name}")
        section = re.split(r"(?m)^## ", text[first.end():], maxsplit=1)[0]
        code = re.search(r"versionCode\s+(\d+)\b", section)
        if not code or int(code[1]) != version_code:
            raise ValueError(f"{filename} versionCode differs from {version_code}")
    if tag is not None and tag != version_name:
        raise ValueError("tag/version mismatch or missing tag")
    return version_name, version_code


def main() -> int:
    p = argparse.ArgumentParser()
    p.add_argument("--require-tag", action="store_true")
    preview = p.add_mutually_exclusive_group()
    preview.add_argument("--monthly", action="store_true", help="preview closing the latest daily series")
    preview.add_argument("--next", action="store_true", help="preview the next UTC version from the checked-out release")
    args = p.parse_args()

    gradle = (REPO / "app" / "build.gradle.kts").read_text(encoding="utf-8")
    changelogs = {name: (REPO / name).read_text(encoding="utf-8") for name in ("CHANGELOG.md", "CHANGELOG_EN.md")}
    try:
        version_name, version_code = validate_metadata(gradle, changelogs,
            os.environ.get("GITHUB_REF_NAME", "") if args.require_tag else None)
        if args.next or args.monthly:
            upcoming = monthly_release(version_name) if args.monthly else next_release(version_name, datetime.now(timezone.utc).date())
            print("Next from this version:", upcoming)
    except ValueError as error:
        print(error)
        return 1

    print(f"release metadata OK: {version_name} ({version_code})")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
