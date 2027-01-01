"""Validate one extracted A13 ROM and query its DEX definitions with DexSQL."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import sqlite3
import struct
import subprocess
import sys
import tempfile
import tomllib
import zipfile
import zlib
from contextlib import nullcontext
from pathlib import Path

from tools.rom_inventory import sha256

SCOPES = {
    "framework": ("system/system/framework/framework.jar",),
    "services": ("system/system/framework/services.jar",),
    "miui-framework": ("system_ext/framework/miui-framework.jar",),
    "miui-services": ("system_ext/framework/miui-services.jar",),
    "systemui": ("system_ext/priv-app/MiuiSystemUI/MiuiSystemUI.apk",),
    "plugin": ("product/app/MIUISystemUIPlugin/MIUISystemUIPlugin.apk",),
    "screenshot": ("product/app/MIUIScreenshot/MIUIScreenshot.apk",),
    "settings": ("system_ext/priv-app/Settings/Settings.apk",),
    "home": ("product/priv-app/MiuiHomeT/MiuiHomeT.apk",),
    "poco": ("product/priv-app/MiLauncherGlobal/MiLauncherGlobal.apk",),
    "powerkeeper": ("system/system/app/PowerKeeper/PowerKeeper.apk",),
    "incallui": ("product/priv-app/InCallUI/InCallUI.apk",),
    "permissions": ("system_ext/priv-app/AuthManager/AuthManager.apk",),
    "wallpaper": ("product/app/WallpaperT/WallpaperT.apk",),
    "installer": ("product/priv-app/MIUIPackageInstaller/MIUIPackageInstaller.apk",),
    "google-installer": ("system/system/priv-app/GooglePackageInstaller/GooglePackageInstaller.apk",),
    "gallery": ("product/data-app/Gallery_M_Series/Gallery_M_Series.apk",
                "product/priv-app/Gallery_T_CN/Gallery_T_CN.apk",
                "product/priv-app/MIUIGalleryGlobal/MIUIGalleryGlobal.apk"),
    "security": ("product/priv-app/MIUISecurityCenter/MIUISecurityCenter.apk",
                 "product/priv-app/MIUISecurityCenterGlobal/MIUISecurityCenterGlobal.apk"),
}
SQL = Path(__file__).with_name("dexsql")
QUERIES = (
    "definition_sources", "bootstrap_contract", "telephony_contract", "telephony_callers",
    "notification_click_contract", "notification_channel_contract", "maintenance_targets", "screenshot_candidates",
    "duo_statusbar_contract", "alarm_statusbar_contract", "systemui_interactions", "ios_volume_style_contract",
    "launcher_appearance_contract", "ui_rendering_contract", "vpn_automation_contract",
    "radio_actions", "system_toggles",
)

# Full descriptors keep overloads, reference-only IDs and lookalike names distinct.
CLASS = r"L[^.;:()\s\[]+;"
TYPE = rf"\[*(?:[ZBCSIFJD]|{CLASS})"
MEMBER = rf"{CLASS}->[^.;:/()\s\[]+"
METHOD = rf"{MEMBER}\((?:{TYPE})*\)(?:V|{TYPE})"
FIELD = rf"{MEMBER}:{TYPE}"


def identity(root: Path) -> str:
    props = {}
    for name in ("system/system/build.prop", "product/etc/build.prop", "system_ext/etc/build.prop"):
        if name.startswith("system_ext/") and not (root / name).exists():
            continue
        for line in (root / name).read_text(encoding="utf-8").splitlines():
            key, _, value = line.partition("=")
            if key in ("ro.build.version.sdk", "ro.build.version.incremental", "ro.miui.ui.version.name",
                       "ro.product.build.version.incremental", "ro.system_ext.build.version.incremental"):
                if key in props and props[key] != value:
                    raise ValueError(f"conflicting {key}")
                props[key] = value
    if props.get("ro.build.version.sdk") != "33":
        raise ValueError("expected an Android 13 (SDK 33) system image")
    ui = {"V140": "MIUI 14", "V816": "HyperOS 1 (experimental)"}.get(props.get("ro.miui.ui.version.name"))
    build = props.get("ro.build.version.incremental")
    if not ui or not build:
        raise ValueError("unrecognized A13 build or missing version")
    for part in ("product", "system_ext"):
        if props.get(f"ro.{part}.build.version.incremental", build) != build:
            raise ValueError(f"{part} and system build versions differ")
    return f"{root.name} / {ui} / SDK 33 / {build}"


def locate(root: Path, scope: str) -> Path:
    matches = [root / name for name in SCOPES[scope] if (root / name).is_file()]
    if len(matches) != 1 or not matches[0].resolve().is_relative_to(root.resolve()):
        raise ValueError(f"{scope}: expected one in-tree host, found {len(matches)}")
    return matches[0]


DEX_NAME = re.compile(r"classes(?:[2-9]|[1-9][0-9]+)?\.dex")


def dex_entries(path: Path, *, extract: Path | None = None, clues: list[str] | None = None) -> list[str]:
    """Verify the whole host, or copy just one named DEX for an isolated query."""
    entries = []
    with zipfile.ZipFile(path) as archive:
        for entry in archive.infolist():
            name = entry.filename
            if not DEX_NAME.fullmatch(name) or (extract and name != extract.name):
                continue
            if name in entries:
                raise ValueError(f"{path.name}!{name}: duplicate entry")
            with archive.open(entry) as stream, (extract.open("xb") if extract else nullcontext()) as out:
                header = stream.read(44)
                if (entry.file_size < 112 or len(header) != 44 or not re.fullmatch(rb"dex\n0\d\d\0", header[:8])
                        or struct.unpack_from("<III", header, 32) != (entry.file_size, 112, 0x12345678)):
                    raise ValueError(f"{path.name}!{name}: invalid DEX header")
                signature = hashlib.sha1(header[32:], usedforsecurity=False)
                checksum = zlib.adler32(header[12:])
                if out:
                    out.write(header)
                # Reading to EOF also checks the ZIP CRC, including in single-entry mode.
                for chunk in iter(lambda: stream.read(256 * 1024), b""):
                    signature.update(chunk)
                    checksum = zlib.adler32(chunk, checksum)
                    if out:
                        out.write(chunk)
                if checksum != int.from_bytes(header[8:12], "little"):
                    raise ValueError(f"{path.name}!{name}: DEX Adler-32 mismatch")
                if signature.digest() != header[12:32]:
                    if clues is None:
                        raise ValueError(f"{path.name}!{name}: DEX SHA-1 mismatch")
                    clues.append(name)
            entries.append(name)
    if extract:
        if not entries:
            raise ValueError(f"{path.name}: missing {extract.name}")
        return entries
    if "classes.dex" not in entries:
        raise ValueError(f"{path.name}: missing classes.dex")
    for index in range(2, len(entries) + 1):
        if f"classes{index}.dex" not in entries:
            raise ValueError(f"{path.name}: missing classes{index}.dex")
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


def lookup(descriptor: str, kind: str) -> str:
    value = descriptor.replace("'", "''")
    if kind == "callers":
        if not re.fullmatch(METHOD, descriptor):
            raise ValueError("--callers requires a full method descriptor")
        table, column, result = "method_calls", "callee", "t.method, t.callee"
    elif kind == "accesses":
        if not re.fullmatch(FIELD, descriptor):
            raise ValueError("--accesses requires a full field descriptor")
        table, column, result = "method_field_accesses", "field", "t.method, t.using_type, t.field"
    elif re.fullmatch(CLASS, descriptor):
        # Include the class itself even when it declares no methods.
        return (f"SELECT d.source_path, d.entry_name, t.member FROM ("
                f"SELECT file_id, descriptor AS member FROM classes WHERE descriptor = '{value}' "
                f"UNION ALL SELECT file_id, method_descriptor FROM class_methods WHERE class_descriptor = '{value}' "
                f"UNION ALL SELECT file_id, field_descriptor FROM class_fields WHERE class_descriptor = '{value}'"
                f") t JOIN dex_files d ON t.file_id = d.file_id ORDER BY 1, 2, 3;")
    elif re.fullmatch(METHOD, descriptor):
        table, column, result = "class_methods", "method_descriptor", "t.method_descriptor"
    elif re.fullmatch(FIELD, descriptor):
        table, column, result = "class_fields", "field_descriptor", "t.field_descriptor"
    else:
        raise ValueError("--definitions requires a full class, method or field descriptor")
    return (f"SELECT DISTINCT d.source_path, d.entry_name, {result} FROM {table} t "
            f"JOIN dex_files d ON t.file_id = d.file_id WHERE t.{column} = '{value}' ORDER BY 1, 2, 3;")


def dexsql_executable():
    explicit = os.getenv("DEXSQL_EXE") or shutil.which("dexsql")
    if explicit:
        return explicit
    config = Path(os.getenv("CODEX_HOME", Path.home() / ".codex")) / "config.toml"
    if config.is_file():
        servers = tomllib.loads(config.read_text(encoding="utf-8-sig")).get("mcp_servers", {})
        command = servers.get("dexsql", {}).get("command")
        if command and Path(command).is_absolute() and Path(command).is_file():
            return command
    return "dexsql"


def batches(items, execute):
    """Split only if Windows rejected the command before the process started."""
    try:
        result = execute(items)
    except OSError as error:
        if getattr(error, "winerror", None) != 206 or len(items) < 2:
            raise
        middle = len(items) // 2
        yield from batches(items[:middle], execute)
        yield from batches(items[middle:], execute)
    else:
        yield items, result


def run_queries(command: list[str], queries: list[str]) -> int:
    def execute(group):
        return subprocess.run(command + ["--sql=" + sql for sql in group], check=False).returncode

    for _, code in batches(queries, execute):
        if code:
            return code
    return 0


def decode_methods(exe: str, source: str, methods: list[str]) -> int:
    # A reference in an earlier DEX can hide the actual declaration from a bare decode.
    def declarations(group):
        names = ",".join("'" + name.replace("'", "''") + "'" for name in group)
        sql = f"SELECT file_id, method_descriptor FROM class_methods WHERE method_descriptor IN ({names})"
        return subprocess.run([exe, "query", "--input", source, "--mode", "json", "--sql=" + sql],
                              stdout=subprocess.PIPE, check=False)

    owners = {}
    for group, result in batches(methods, declarations):
        if result.returncode:
            return result.returncode
        for line in result.stdout.splitlines():
            row = json.loads(line)
            if not isinstance(row, dict) or type(row.get("file_id")) is not int or row["file_id"] < 0:
                raise ValueError("Invalid DexSQL declaration")
            name = row.get("method_descriptor")
            if name not in group or name in owners:
                raise ValueError(f"Unexpected or ambiguous declaration: {name}. Select one --dex entry.")
            owners[name] = row["file_id"]
        for name in group:
            if name not in owners:
                raise ValueError(f"No declaration in selected input: {name}")
    for name in methods:
        command = [exe, "decode", "--input", source, "--file-id", str(owners[name]), "--method", name]
        code = subprocess.run(command, check=False).returncode
        if code:
            return code
    return 0


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("rom", type=Path, help="one extracted ROM root")
    parser.add_argument("scope", nargs="+", choices=SCOPES)
    parser.add_argument("--query", action="append", choices=QUERIES, default=[])
    parser.add_argument("--definitions", action="append", default=[], metavar="DESCRIPTOR",
                        help="class and members, or a single declared method or field")
    parser.add_argument("--callers", action="append", default=[], metavar="METHOD", help="direct invocations")
    parser.add_argument("--accesses", action="append", default=[], metavar="FIELD", help="field reads and writes")
    parser.add_argument("--decode", action="append", default=[], metavar="METHOD",
                        help="decode a declared method in its defining DEX (one host only)")
    parser.add_argument("--dex", metavar="ENTRY", help="verify and query only one classes*.dex in one host")
    parser.add_argument("--clues", action="store_true", help="Allow a reported DEX SHA-1 mismatch as a clue only")
    parser.add_argument("--limit", type=int, help="optional row limit per statement")
    args = parser.parse_args(argv)
    if args.limit is not None and args.limit < 1:
        parser.error("--limit must be positive")
    try:
        if args.dex is not None and (len(args.scope) != 1 or not DEX_NAME.fullmatch(args.dex)):
            raise ValueError("--dex requires one host and a name such as classes.dex or classes2.dex")
        methods = list(dict.fromkeys(args.decode))
        if methods and (len(set(args.scope)) != 1 or not all(re.fullmatch(METHOD, m) for m in methods)):
            raise ValueError("--decode requires one host and full method descriptors")
        queries = []
        for name in dict.fromkeys(args.query):
            queries.extend(statements((SQL / f"{name}.sql").read_text(encoding="utf-8")))
        for kind in ("definitions", "callers", "accesses"):
            queries.extend(lookup(value, kind) for value in dict.fromkeys(getattr(args, kind)))

        print(identity(args.rom), flush=True)
        command = ["query", "--mode", "table"]
        with (tempfile.TemporaryDirectory(prefix="a13-dex-") if args.dex else nullcontext()) as temp:
            for scope in dict.fromkeys(args.scope):
                path = locate(args.rom, scope)
                print(f"{scope} {path.name} sha256={sha256(path)}", flush=True)
                clues = [] if args.clues else None
                if temp:
                    selected = Path(temp) / args.dex
                    dex_entries(path, extract=selected, clues=clues)
                    label = "SHA-1 mismatch, clue only" if clues else "verified only"
                    print(f"{label} {args.dex} sha256={sha256(selected)} (partial host)", flush=True)
                    path = selected
                else:
                    entries = dex_entries(path, clues=clues)
                    if clues:
                        print("SHA-1 mismatch, clue only:", *clues, flush=True)
                    else:
                        print("verified", *entries, flush=True)
                command.extend(("--input", str(path)))
            if not queries and not methods:
                return 0
            exe = dexsql_executable()
            if args.limit:
                command.extend(("--limit", str(args.limit)))
            if queries:
                code = run_queries([exe, *command], queries)
                if code:
                    return code
            return decode_methods(exe, str(path), methods) if methods else 0
    except (OSError, ValueError, zipfile.BadZipFile, zlib.error) as error:
        print(f"Unverified input or query: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
