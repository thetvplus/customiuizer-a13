"""Local A13 host index. Only update inspects archives or prepares official DexSQL caches."""
from __future__ import annotations

import argparse
from contextlib import closing
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import sqlite3
import subprocess
import sys
import tempfile
import zipfile

from tools.rom_catalog import SCOPES, batches, dex_entries, dexsql_executable, identity, locate, sha256


def stamp(path):
    s = path.stat()
    return f"{s.st_size}:{s.st_mtime_ns}:{s.st_ctime_ns}:{s.st_ino}"


def engine(db):
    exe = shutil.which(dexsql_executable())
    if not exe:
        raise ValueError("Set DEXSQL_EXE to the installed DexSQL executable")
    path = Path(exe).resolve()
    signature = stamp(path)
    saved = db.execute("SELECT sha FROM engine WHERE path=? AND stamp=?", (str(path), signature)).fetchone()
    if saved:
        return path, saved[0]
    digest = sha256(path)
    if signature != stamp(path):
        raise ValueError("DexSQL changed during identification")
    if db.in_transaction:
        db.execute("DELETE FROM engine")
        db.execute("INSERT INTO engine VALUES(?,?,?)", (str(path), signature, digest))
    return path, digest


def run(exe, *args):
    result = subprocess.run([exe, "--threads", "4", *args], capture_output=True, timeout=180)
    if result.returncode:
        raise ValueError((result.stderr or result.stdout)[-1600:].decode("utf-8", "replace"))
    return result.stdout.decode("utf-8")


def cache_path(index, digest):
    path = index / "dexsql" / digest / "cache.dxa3"
    if not re.fullmatch("[a-f0-9]{64}", digest) or path.resolve() != path:
        raise ValueError("Invalid cache path")
    return path


def run_query(exe, source, cache, statements):
    args = ["query-cache", "--cache-file", cache] if cache else ["query"]
    return run(exe, *args, "--input", source, "--mode", "table", *("--sql=" + sql for sql in statements))


def prepare(exe, index, source, digest, entries):
    cache = cache_path(index, digest)
    cache.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=cache.parent) as folder:
        run(exe, "prepare-cache", "--input", source, "--output", folder)
        built = Path(folder) / cache.name
        # Windows 0.2.0 can succeed without writing a cache. Validate the original in that case.
        direct = not any(Path(folder).iterdir())
        output = run_query(exe, source, None if direct else built, ["SELECT entry_name FROM dex_files ORDER BY entry_name"])
        actual = [line.strip("| ") for line in output.splitlines() if line.startswith("|")]
        if actual != ["entry_name", *sorted(entries)]:
            raise ValueError(f"Unexpected DexSQL entries in {source.name}: {actual}")
        if sha256(source) != digest:
            raise ValueError(f"Changed while preparing {source}")
        if direct:
            return None  # NULL stamp records a verified direct query, never a missing cache.
        os.replace(built, cache)
    return stamp(cache)


def cache_valid(cache, signature):
    return signature is None or (cache.is_file() and stamp(cache) == signature)


def update(db, root, rebuild=False):
    db.executescript("""
        CREATE TABLE IF NOT EXISTS engine(path TEXT, stamp TEXT, sha TEXT);
        CREATE TABLE IF NOT EXISTS hosts(
            rom TEXT, scope TEXT, build TEXT, path TEXT, stamp TEXT, sha TEXT,
            entries TEXT, clues TEXT, error TEXT, PRIMARY KEY(rom,scope));
        CREATE TABLE IF NOT EXISTS caches(
            sha TEXT PRIMARY KEY, engine TEXT, owner TEXT, stamp TEXT);
        CREATE TABLE IF NOT EXISTS answers(
            key TEXT PRIMARY KEY, data TEXT);
    """)
    db.execute("BEGIN IMMEDIATE")
    exe, version = engine(db)
    previous = {(r["rom"], r["scope"]): r for r in db.execute("SELECT * FROM hosts")}
    hosts, caches = [], {}
    prepared = False
    built = hashed = 0
    for rom in sorted(root.iterdir()):
        if rom.name.startswith(".") or not rom.is_dir():
            continue
        if rom.resolve() != rom:
            raise ValueError(f"Linked ROM directory: {rom}")
        build = identity(rom)
        for scope, candidates in SCOPES.items():
            if not any((rom / name).is_file() for name in candidates):
                continue
            path = locate(rom, scope)
            relative = path.relative_to(root).as_posix()
            before = stamp(path)
            old = previous.get((rom.name, scope))
            if (not rebuild and old and not old["error"] and old["build"] == build
                    and old["path"] == relative and old["stamp"] == before):
                digest, entries, clues = old["sha"], old["entries"], old["clues"]
                error = None
            else:
                digest = sha256(path)
                hashed += 1
                warnings = []
                try:
                    entries = ",".join(dex_entries(path, clues=warnings))
                    clues, error = ",".join(warnings), None
                except (ValueError, zipfile.BadZipFile) as exc:
                    entries, clues, error = "", "", str(exc)
            if not error and digest not in caches:
                cache = cache_path(root / ".index", digest)
                saved = db.execute("SELECT * FROM caches WHERE sha=?", (digest,)).fetchone()
                if (not rebuild and saved and saved["engine"] == version and saved["owner"] == relative
                        and old and old["stamp"] == before and cache_valid(cache, saved["stamp"])):
                    signature = saved["stamp"]
                else:
                    signature = prepare(exe, root / ".index", path, digest, entries.split(","))
                    prepared = True
                    built += signature is not None
                caches[digest] = (digest, version, relative, signature)
            if before != stamp(path):
                raise ValueError(f"Changed during indexing: {path}")
            hosts.append((rom.name, scope, build, relative, before, digest, entries, clues, error))
    if not hosts:
        raise ValueError("No matching A13 hosts. Previous index retained.")
    if hashed or prepared or len(hosts) != len(previous):
        db.execute("DELETE FROM hosts")
        db.executemany("INSERT INTO hosts VALUES(?,?,?,?,?,?,?,?,?)", hosts)
        db.execute("DELETE FROM caches")
        db.executemany("INSERT INTO caches VALUES(?,?,?,?)", caches.values())
    if rebuild:
        db.execute("DELETE FROM answers")
    db.commit()
    return dict(status(db), hashed=hashed, built=built)


def status(db):
    return dict(roms=[dict(r) for r in db.execute("""
        SELECT rom,build,count(*) AS hosts,sum(clues!='') AS clues,sum(error IS NOT NULL) AS failed
        FROM hosts GROUP BY rom,build ORDER BY rom""")],
        caches=db.execute("SELECT count(stamp) FROM caches").fetchone()[0],
        direct=db.execute("SELECT count(*) FROM caches WHERE stamp IS NULL").fetchone()[0],
        answers=db.execute("SELECT count(*) FROM answers").fetchone()[0])


def source(root, row):
    rom = root / row["rom"]
    if rom.parent != root or rom.resolve() != rom or identity(rom) != row["build"]:
        raise ValueError(f"ROM changed: {rom.name}. Run update.")
    path = locate(rom, row["scope"])
    if path.relative_to(root).as_posix() != row["path"] or stamp(path) != row["stamp"]:
        raise ValueError(f"Host changed: {path}. Run update.")
    return dict(rom=rom.name, path=row["path"], build=row["build"])


def select(db, rom, component):
    if component == "launcher":
        scopes = ("home", "poco")
    else:
        scopes = (component,) if component else SCOPES
    rows = [r for r in db.execute("SELECT * FROM hosts ORDER BY rom,scope")
            if r["scope"] in scopes and (not rom or rom.casefold() in r["rom"].casefold())]
    if not rows:
        raise ValueError("No matching indexed host. Check status or run update.")
    return rows


# Keep the definition views separate from references. Column order is also the result order.
VIEWS = {
    "class": ("classes", "descriptor", "descriptor"),
    "method": ("class_methods", "method_descriptor", "method_descriptor"),
    "field": ("class_fields", "field_descriptor", "field_descriptor"),
    "string": ("method_strings", "value", "method", "substr(value,1,240)", "length(value)"),
    "callers": ("method_calls", "callee", "method", "callee"),
    "callees": ("method_calls", "method", "method", "callee"),
    "accesses": ("method_field_accesses", "field", "method", "using_type", "field"),
}


def statement(kind, term, exact, limit, offset):
    table, column, *fields = VIEWS[kind]
    literal = "'" + term.replace("'", "''") + "'"
    condition = f"{column}={literal}" if exact else f"instr({column},{literal})>0"
    values = ["d.entry_name", *fields]
    # Encode each cell so vendor strings cannot introduce table separators or new lines.
    names = [f"v{i}" for i in range(len(values))]
    projection = ",".join(f"{value} AS {name}" for value, name in zip(values, names))
    cells = "||':'||".join(f"'V'||hex(CAST({name} AS TEXT))" for name in names)
    return (f"SELECT {cells} AS dex_row FROM (SELECT DISTINCT {projection} FROM {table} t "
            f"JOIN dex_files d ON t.file_id=d.file_id WHERE {condition}) "
            f"ORDER BY {','.join(names)} LIMIT {limit + 1} OFFSET {offset}")


def decode(value):
    raw = bytes.fromhex(value[1:]).replace(b"\xc0\x80", b"\0")
    text = raw.decode("utf-8", "surrogatepass")
    return text.encode("utf-16le", "surrogatepass").decode("utf-16le", "surrogatepass")


def tables(output, expected):
    results = []
    for line in output.splitlines():
        if not line.startswith("|"):
            continue
        value = line.strip("| ")
        if value == "dex_row":
            results.append([])
        elif results and re.fullmatch(r"V[0-9a-fA-F]*(?::V[0-9a-fA-F]*)*", value):
            results[-1].append([decode(cell) for cell in value.split(":")])
        else:
            raise ValueError("Unexpected DexSQL output")
    if len(results) != expected:
        raise ValueError(f"Expected {expected} DexSQL tables, received {len(results)}")
    return results


def search(db, root, rows, args):
    terms = list(dict.fromkeys(args.needle))
    if not 1 <= len(terms) <= 16 or not all(terms) or any("\0" in t for t in terms):
        raise ValueError("Provide 1..16 distinct non-empty search terms")
    queries = [dict(needle=t, results=[]) for t in terms]
    sql = [statement(args.kind, t, args.exact, args.limit, args.offset) for t in terms]
    groups, skipped = {}, []
    for row in rows:
        origin = source(root, row)
        if row["error"] or (args.strict and row["clues"]):
            skipped.append(dict(origin, reason=row["error"] or "DEX SHA-1 mismatch"))
        else:
            groups.setdefault(row["sha"], []).append(origin)

    calls = hits = 0
    pending = []
    owners = []
    if groups:
        exe, version = engine(db)
    for digest, origins in groups.items():
        cache = cache_path(root / ".index", digest)
        saved = db.execute("SELECT * FROM caches WHERE sha=?", (digest,)).fetchone()
        if not saved or saved["engine"] != version or not cache_valid(cache, saved["stamp"]):
            raise ValueError("Cache or DexSQL changed. Run update.")
        owner = db.execute("SELECT * FROM hosts WHERE sha=? AND path=?", (digest, saved["owner"])).fetchone()
        if not owner:
            raise ValueError("Cache owner missing. Run update.")
        if owner["path"] != origins[0]["path"]:
            source(root, owner)
            owners.append(owner)
        matches, missing = {}, {}
        for i, query in enumerate(sql):
            key = hashlib.sha256((digest + version + query).encode()).hexdigest()
            answer = None if args.fresh else db.execute("SELECT data FROM answers WHERE key=?", (key,)).fetchone()
            if answer:
                matches[i] = json.loads(answer[0])
                hits += 1
            else:
                missing[i] = key
        if missing:
            def execute(group):
                return run_query(exe, root / owner["path"], cache if saved["stamp"] else None,
                                 [sql[i] for i in group])

            for indices, output in batches(list(missing), execute):
                calls += 1
                for i, data in zip(indices, tables(output, len(indices))):
                    matches[i] = data
                    encoded = json.dumps(data, separators=(",", ":"))
                    if len(encoded) <= 65536:
                        pending.append((missing[i], encoded))
        for i, query in enumerate(queries):
            data = matches[i]
            query["results"].append(dict(
                sources=origins, sha256=digest, evidence="CLUE_ONLY" if owner["clues"] else "DEX_STATIC",
                sha1_mismatches=owner["clues"].split(",") if owner["clues"] else [],
                rows=data[:args.limit], next_offset=args.offset + args.limit if len(data) > args.limit else None))
    if calls:
        for row in rows + owners:
            source(root, row)
    if pending:
        with db:
            db.executemany("INSERT OR REPLACE INTO answers VALUES(?,?)", pending)
            db.execute("DELETE FROM answers WHERE rowid NOT IN (SELECT rowid FROM answers ORDER BY rowid DESC LIMIT 128)")
    return dict(kind=args.kind, columns=["dex", *VIEWS[args.kind][2:]], queries=queries,
                skipped=skipped, dexsql_calls=calls, answer_hits=hits)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=os.getenv("A13_ROM_ROOT") or
                        Path(__file__).resolve().parents[2] / "forA13-ROM-ext")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("update").add_argument("--rebuild", action="store_true")
    commands.add_parser("status")
    for command in ("locate", "search", "compare"):
        p = commands.add_parser(command)
        p.add_argument("--rom", help="ROM directory substring, e.g. xaga-in")
        p.add_argument("--component", choices=(*SCOPES, "launcher"), required=command != "locate")
        if command != "locate":
            p.add_argument("kind", choices=VIEWS)
            p.add_argument("needle", nargs="+")
            p.add_argument("--exact", action="store_true")
            p.add_argument("--fresh", action="store_true", help="Bypass the answer cache")
            p.add_argument("--strict", action="store_true", help="Exclude all hosts with SHA-1 mismatches")
            p.add_argument("--limit", type=int, default=20)
            p.add_argument("--offset", type=int, default=0)
    args = parser.parse_args(argv)
    try:
        root = args.root.resolve(strict=True)
        index = root / ".index"
        database = index / "catalog.sqlite3"
        if (index.resolve() != index or database.resolve() != database
                or root.is_relative_to(Path(__file__).resolve().parents[1]) or (root / "system").is_dir()):
            raise ValueError("Choose the external parent of the extracted A13 ROMs")
        if args.command == "update":
            index.mkdir(exist_ok=True)
        elif not database.is_file():
            raise ValueError("No A13 index. Run update first.")
        with closing(sqlite3.connect(database)) as db:
            db.row_factory = sqlite3.Row
            # Other ROM tools may also use .index/catalog.sqlite3.
            if db.execute("PRAGMA user_version").fetchone()[0] != 0:
                raise ValueError("Incompatible index. Check the A13 ROM root.")
            if args.command == "update":
                result = update(db, root, args.rebuild)
            elif args.command == "status":
                result = status(db)
            else:
                rows = select(db, args.rom, args.component)
                if args.command == "locate":
                    result = [dict(source(root, row), scope=row["scope"], sha256=row["sha"],
                                   entries=row["entries"], sha1_mismatches=row["clues"], error=row["error"])
                              for row in rows]
                else:
                    if not 1 <= args.limit <= 100 or not 0 <= args.offset <= 100000:
                        raise ValueError("limit must be 1..100 and offset 0..100000")
                    result = search(db, root, rows, args)
        print(json.dumps(result, separators=(",", ":")))
        return 0
    except (ValueError, OSError, sqlite3.Error, subprocess.TimeoutExpired, zipfile.BadZipFile) as exc:
        print(json.dumps(dict(error=str(exc))), file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
