"""Validate one extracted A13 ROM and query its DEX definitions in a single DexSQL session."""
from __future__ import annotations

import argparse
import hashlib
import os
import re
import sqlite3
import subprocess
import sys
import zipfile
import zlib
from pathlib import Path

from tools.rom_inventory import sha256

SCOPES = {
    "framework": ("system/system/framework/framework.jar",),
    "services": ("system/system/framework/services.jar",),
    "miui-services": ("system_ext/framework/miui-services.jar",),
    "systemui": ("system_ext/priv-app/MiuiSystemUI/MiuiSystemUI.apk",),
    "plugin": ("product/app/MIUISystemUIPlugin/MIUISystemUIPlugin.apk",),
    "screenshot": ("product/app/MIUIScreenshot/MIUIScreenshot.apk",),
    "settings": ("system_ext/priv-app/Settings/Settings.apk",),
    "home": ("product/priv-app/MiuiHomeT/MiuiHomeT.apk",),
    "security": ("product/priv-app/MIUISecurityCenter/MIUISecurityCenter.apk",
                 "product/priv-app/MIUISecurityCenterGlobal/MIUISecurityCenterGlobal.apk"),
}
QUERIES = ("definition_sources", "bootstrap_contract", "telephony_contract", "telephony_callers",
           "notification_channel_contract", "maintenance_targets", "screenshot_candidates")
SQL = Path(__file__).with_name("dexsql")


def identity(root: Path) -> str:
    props = {}
    for name in ("system/system/build.prop", "product/etc/build.prop"):
        for line in (root / name).read_text(encoding="utf-8").splitlines():
            key, _, value = line.partition("=")
            if key in ("ro.build.version.sdk", "ro.build.version.incremental", "ro.miui.ui.version.name"):
                if key in props and props[key] != value:
                    raise ValueError(f"conflicting {key}")
                props[key] = value
    if props.get("ro.build.version.sdk") != "33":
        raise ValueError("expected an Android 13 (SDK 33) system image")
    ui = {"V140": "MIUI 14", "V816": "HyperOS 1 (experimental)"}.get(props.get("ro.miui.ui.version.name"))
    build = props.get("ro.build.version.incremental")
    if not ui or not build:
        raise ValueError("unrecognized A13 build or missing version")
    return f"{root.name} / {ui} / SDK 33 / {build}"


def locate(root: Path, scope: str) -> Path:
    matches = [root / name for name in SCOPES[scope] if (root / name).is_file()]
    if len(matches) != 1 or not matches[0].resolve().is_relative_to(root.resolve()):
        raise ValueError(f"{scope}: expected one in-tree host, found {len(matches)}")
    return matches[0]


def dex_entries(path: Path) -> list[str]:
    entries = []
    with zipfile.ZipFile(path) as archive:
        for entry in archive.infolist():
            name = entry.filename
            if not re.fullmatch(r"classes(?:[2-9]|[1-9]\d+)?\.dex", name):
                continue
            if name in entries:
                raise ValueError(f"{path.name}!{name}: duplicate entry")
            with archive.open(entry) as stream:
                header = stream.read(32)
                if len(header) != 32 or not re.fullmatch(rb"dex\n0\d\d\0", header[:8]):
                    raise ValueError(f"{path.name}!{name}: invalid DEX header")
                signature = hashlib.sha1(usedforsecurity=False)
                checksum = zlib.adler32(header[12:])
                # Reading to EOF also verifies the ZIP entry CRC. Keep memory bounded for framework.jar.
                for chunk in iter(lambda: stream.read(256 * 1024), b""):
                    signature.update(chunk)
                    checksum = zlib.adler32(chunk, checksum)
                if signature.digest() != header[12:] or checksum != int.from_bytes(header[8:12], "little"):
                    raise ValueError(f"{path.name}!{name}: DEX signature or checksum mismatch")
            entries.append(name)
    if not entries:
        raise ValueError(f"{path.name}: no classes DEX")
    return entries


def statements(text: str):
    """Preserve comments, quoted semicolons and DEX type terminators."""
    start = 0
    for i, char in enumerate(text):
        if char == ";" and sqlite3.complete_statement(text[start:i + 1]):
            yield text[start:i + 1].strip()
            start = i + 1
    if re.sub(r"--[^\n]*", "", text[start:]).strip():
        raise ValueError("unterminated SQL statement")


def lookup(descriptor: str, callers: bool) -> str:
    value = descriptor.replace("'", "''")
    if callers:
        if "->" not in value or "(" not in value:
            raise ValueError("--callers requires a full method descriptor")
        table, column, result = "method_calls", "callee", "t.method, t.callee"
    else:
        table, result = "class_methods", "t.method_descriptor"
        column = "method_descriptor" if "->" in value else "class_descriptor"
    return (f"SELECT DISTINCT d.source_path, d.entry_name, {result} FROM {table} t "
            f"JOIN dex_files d ON t.file_id = d.file_id WHERE t.{column} = '{value}' ORDER BY 1, 2, 3;")


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("rom", type=Path, help="one extracted ROM root")
    parser.add_argument("scope", nargs="+", choices=SCOPES)
    parser.add_argument("--query", action="append", choices=QUERIES, default=[])
    parser.add_argument("--definitions", metavar="DESCRIPTOR")
    parser.add_argument("--callers", metavar="METHOD")
    parser.add_argument("--limit", type=int, help="optional row limit per statement")
    args = parser.parse_args(argv)
    if args.limit is not None and args.limit < 1:
        parser.error("--limit must be positive")
    try:
        print(identity(args.rom), flush=True)
        command = [os.getenv("DEXSQL_EXE") or "dexsql", "query"]
        for scope in dict.fromkeys(args.scope):
            path = locate(args.rom, scope)
            print(f"{scope} {path.name} sha256={sha256(path)}", flush=True)
            print("verified", *dex_entries(path), flush=True)
            command.extend(("--input", str(path)))
        queries = []
        for name in args.query:
            queries.extend(statements((SQL / f"{name}.sql").read_text(encoding="utf-8")))
        if args.definitions:
            queries.append(lookup(args.definitions, False))
        if args.callers:
            queries.append(lookup(args.callers, True))
        if not queries:
            return 0
        for query in queries:
            command.append("--sql=" + query)
        if args.limit:
            command.extend(("--limit", str(args.limit)))
        return subprocess.run(command, check=False).returncode
    except (OSError, ValueError, zipfile.BadZipFile, zlib.error) as error:
        print(f"Unverified input or query: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
