"""Prepare the two editable monthly sections. Only --write changes the checkout."""
from __future__ import annotations

import argparse
import re
from datetime import datetime, timezone
from pathlib import Path

if __package__:
    from .check_release_metadata import monthly_release, validate_metadata
else:
    from check_release_metadata import monthly_release, validate_metadata

GRADLE = "app/build.gradle.kts"
LOGS = {"CHANGELOG.md": ("未发布", "其他改进"), "CHANGELOG_EN.md": ("Unreleased", "Other improvements")}


def sections(text: str) -> list[str]:
    return re.split(r"(?m)(?=^## )", text)


def heading(section: str) -> str:
    parts = section.partition("\n")[0].removeprefix("## ").split()
    if not parts:
        raise ValueError("Missing changelog heading")
    return parts[0]


def month_parts(text: str, latest: str, filename: str) -> tuple[str, list[str], str]:
    month = monthly_release(latest)
    intro, *entries = sections(text)
    selected = []
    if entries and heading(entries[0]) == LOGS[filename][0]:
        selected.append(entries.pop(0))
    for number in range(int(latest.split(".")[1]), 0, -1):
        expected = f"{month}.{number}"
        if not entries or heading(entries[0]) != expected:
            raise ValueError(f"{filename} missing or unordered {expected}")
        selected.append(entries.pop(0))
    if any(heading(entry).split(".")[0] == month for entry in entries):
        raise ValueError(f"{filename} duplicate or already finalized month")
    return intro, selected, "".join(entries)


def key(value: str) -> str:
    return " ".join(value.casefold().split()).rstrip(".。")


def groups(entries: list[str], fallback: str, *, reviewed: bool = False) -> dict[str, list[str]]:
    result = {}
    seen = set()
    for entry in entries:
        title = None
        for line in entry.splitlines()[1:]:
            if not line.strip() or line.startswith("`versionCode "):
                continue
            if line.startswith("### ") and line[4:].strip():
                title = line[4:].strip()
                if reviewed and title in result:
                    raise ValueError("Merge repeated monthly headings")
                result.setdefault(title, [])
                continue
            if not line.startswith("- ") or not key(line[2:]) or (reviewed and not title):
                raise ValueError(f"Expected a categorized changelog bullet: {line}")
            item = key(line[2:])
            if item in seen:
                if reviewed:
                    raise ValueError("Duplicate monthly change")
                continue
            seen.add(item)
            result.setdefault(title or fallback, []).append(line.rstrip())
    if not seen or (reviewed and not all(result.values())):
        raise ValueError("Empty monthly change list or category")
    return result


def check_notes(previous: str, old: dict[str, str], new: dict[str, str]) -> None:
    month = monthly_release(previous)
    for filename in LOGS:
        _, _, tail = month_parts(old[filename], previous, filename)
        _, current, *older = sections(new[filename])
        if heading(current) != month or "".join(older) != tail:
            raise ValueError(f"{filename} must replace only the current month and preserve older history")
        if len(re.findall(r"(?m)^`versionCode \d+`", current)) != 1:
            raise ValueError(f"{filename} needs one monthly versionCode")
        groups([current], "", reviewed=True)


def prepare(gradle: str, logs: dict[str, str], month: str, day: str) -> tuple[str, dict[str, str]]:
    previous, code = validate_metadata(gradle, logs)
    if month != monthly_release(previous):
        raise ValueError("Only the latest open month can be finalized")
    gradle = re.sub(r'(?m)^val lastVersionName\s*=.*$', f'val lastVersionName = "{month}"', gradle)
    gradle = re.sub(r"(?m)^val lastVersion\s*=.*$", f"val lastVersion = {code + 1}", gradle)
    updated = {}
    for filename, (_, fallback) in LOGS.items():
        intro, entries, tail = month_parts(logs[filename], previous, filename)
        parts = [f"## {month} — {day}", f"`versionCode {code + 1}`"]
        for title, items in groups(entries, fallback).items():
            if items:
                parts.extend([f"### {title}", "\n".join(items)])
        updated[filename] = intro + "\n\n".join(parts) + "\n\n" + tail
    validate_metadata(gradle, updated, month)
    check_notes(previous, logs, updated)
    return gradle, updated


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("month")
    parser.add_argument("--write", action="store_true")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    logs = {name: (root / name).read_text(encoding="utf-8") for name in LOGS}
    try:
        gradle, drafts = prepare((root / GRADLE).read_text(encoding="utf-8"), logs, args.month,
                                 datetime.now(timezone.utc).date().isoformat())
    except ValueError as error:
        parser.error(str(error))
    if args.write:
        for name, text in {**drafts, GRADLE: gradle}.items():
            (root / name).write_text(text, encoding="utf-8", newline="\n")
    else:
        for name, text in drafts.items():
            print(name, sections(text)[1], sep="\n")


if __name__ == "__main__":
    main()
