import hashlib
import io
import json
import shutil
import sqlite3
import struct
import tempfile
import unittest
import zipfile
import zlib
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from unittest.mock import patch

from tools import rom_catalog as catalog, rom_index


class RomCatalogTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name) / 'fuxi'
        self.path = self.root / catalog.SCOPES["services"][0]
        self.path.parent.mkdir(parents=True)
        (self.root / "system/system/build.prop").write_text(
            "ro.build.version.sdk=33\nro.build.version.incremental=V14.example\n")
        product = self.root / "product/etc"
        product.mkdir(parents=True)
        (product / "build.prop").write_text("ro.miui.ui.version.name=V140\n")

    @staticmethod
    def dex(payload, *, stale=False):
        payload = struct.pack("<III", 112 + len(payload), 112, 0x12345678) + bytes(68) + payload
        body = (bytes(20) if stale else hashlib.sha1(payload, usedforsecurity=False).digest()) + payload
        return b"dex\n039\0" + zlib.adler32(body).to_bytes(4, "little") + body

    def test_codex_executable_is_used_when_not_on_path(self):
        config = self.root / "config.toml"
        binary = self.root / "dexsql.exe"
        binary.touch()
        config.write_text(f'[mcp_servers.dexsql]\ncommand = "{binary.as_posix()}"\n', encoding="utf-8")
        env = dict(catalog.os.environ, CODEX_HOME=str(self.root), DEXSQL_EXE="")
        with patch.object(catalog.os, "environ", env), patch.object(shutil, "which", return_value=None):
            self.assertEqual(Path(catalog.dexsql_executable()), binary)
            catalog.os.environ["DEXSQL_EXE"] = "override"
            self.assertEqual(catalog.dexsql_executable(), "override")

    def test_one_session_keeps_descriptor_delimiters_and_all_queries(self):
        with zipfile.ZipFile(self.path, "w") as archive:
            archive.writestr("classes.dex", self.dex(b"example"))
        with patch.object(catalog.subprocess, "run") as run, redirect_stdout(io.StringIO()):
            run.return_value.returncode = 7
            caller = "Lpkg/C;->method(Ljava/lang/String;)V"
            self.assertEqual(7, catalog.main([str(self.root), "services", "services", "--callers", caller,
                                               "--query", "telephony_contract", "--query", "telephony_callers"]))
        run.assert_called_once()
        args = run.call_args.args[0]
        self.assertEqual(1, args.count("--input"))
        self.assertEqual(3, sum(arg.startswith("--sql=") for arg in args))
        self.assertIn(caller, args[-1])
        self.assertNotIn("--trusted-input", args)

    def test_windows_command_limit_splits_between_statements_and_stops_on_failure(self):
        too_long = OSError()
        too_long.winerror = 206
        base = ["dexsql", "query", "--input", "a.apk", "--limit", "2"]
        queries = ["SELECT 'Lp/C;'", "SELECT 2", "SELECT 3", "SELECT 4"]
        ok = catalog.subprocess.CompletedProcess([], 0)
        failed = catalog.subprocess.CompletedProcess([], 9)
        with patch.object(catalog.subprocess, "run", side_effect=[too_long, ok, too_long, failed]) as run:
            self.assertEqual(9, catalog.run_queries(base, queries))
        sql = ["--sql=" + q for q in queries]
        self.assertEqual([base + sql, base + sql[:2], base + sql[2:], base + sql[2:3]],
                         [call.args[0] for call in run.call_args_list])

    def test_decode_uses_the_declaring_file_even_when_a_reference_precedes_it(self):
        with zipfile.ZipFile(self.path, "w") as archive:
            archive.writestr("classes.dex", self.dex(b"reference"))
            archive.writestr("classes2.dex", self.dex(b"definition"))
        name = "Lpkg/Clock;->updateTime()V"
        target = {"file_id": 1, "method_descriptor": name}
        args = [str(self.root), "services", "--decode", name, "--decode", name]
        found = catalog.subprocess.CompletedProcess([], 0, json.dumps(target).encode())
        with patch.object(catalog.subprocess, "run", side_effect=[found, catalog.subprocess.CompletedProcess([], 0)]) as run, \
                redirect_stdout(io.StringIO()):
            self.assertEqual(0, catalog.main(args))
        lookup, decode = [call.args[0] for call in run.call_args_list]
        self.assertIn("FROM class_methods", lookup[-1])
        self.assertEqual(lookup[-1].count(name), 1)
        self.assertEqual(decode[1:], ["decode", "--input", str(self.path), "--file-id", "1", "--method", name])
        for rows in ([], [target, dict(target, file_id=0)]):
            data = "\n".join(map(json.dumps, rows)).encode()
            with self.subTest(rows=rows), patch.object(catalog.subprocess, "run",
                    return_value=catalog.subprocess.CompletedProcess([], 0, data)) as run, \
                    redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()):
                self.assertEqual(1, catalog.main(args))
                run.assert_called_once()

    def test_decode_rejects_unverified_code_and_ambiguous_input(self):
        with zipfile.ZipFile(self.path, "w") as archive:
            archive.writestr("classes.dex", self.dex(b"corrupt", stale=True))
            archive.writestr("classes2.dex", self.dex(b"ok"))
        name = "Lpkg/C;->f()I"
        with patch.object(catalog.subprocess, "run") as run, redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()):
            for args in (["services", "--decode", name], ["services", "settings", "--decode", name],
                         ["services", "--dex", "classes2.dex", "--decode", "f"]):
                self.assertEqual(1, catalog.main([str(self.root), *args]))
            run.assert_not_called()
        data = json.dumps({"method_descriptor": name, "file_id": 0}).encode()
        with patch.object(catalog.subprocess, "run", side_effect=[
                catalog.subprocess.CompletedProcess([], 0, data), catalog.subprocess.CompletedProcess([], 9)]) as run, \
                redirect_stdout(io.StringIO()):
            self.assertEqual(9, catalog.main([str(self.root), "services", "--dex", "classes2.dex", "--decode", name]))
        first, second = [call.args[0] for call in run.call_args_list]
        selected = Path(second[second.index("--input") + 1])
        self.assertEqual(first[first.index("--input") + 1], str(selected))
        self.assertEqual(selected.name, "classes2.dex")
        self.assertFalse(selected.exists())

    def test_wrong_sdk_and_damaged_secondary_dex_stop_before_query(self):
        with zipfile.ZipFile(self.path, "w") as archive:
            archive.writestr("classes.dex", self.dex(b"first"))
            archive.writestr("classes2.dex", self.dex(b"second")[:-1] + b"x")
        with patch.object(catalog.subprocess, "run") as run, redirect_stderr(io.StringIO()), redirect_stdout(io.StringIO()):
            self.assertEqual(1, catalog.main([str(self.root), "services", "--query", "definition_sources"]))
            (self.root / "system/system/build.prop").write_text("ro.build.version.sdk=34\n")
            with self.assertRaisesRegex(ValueError, "SDK 33"):
                catalog.identity(self.root)
            run.assert_not_called()

    def test_partial_query_only_receives_the_verified_entry_and_cleans_up_after_failure(self):
        valid = self.dex(b"second")
        with zipfile.ZipFile(self.path, "w") as archive:
            archive.writestr("classes.dex", valid[:-1])
            archive.writestr("classes2.dex", valid)

        def query(args, queries):
            nonlocal selected
            selected = Path(args[args.index("--input") + 1])
            self.assertEqual("classes2.dex", selected.name)
            self.assertEqual(valid, selected.read_bytes())
            return 9

        selected = None
        args = [str(self.root), "services", "--query", "definition_sources", "--dex"]
        with patch.object(catalog, "run_queries", query), redirect_stdout(io.StringIO()) as output:
            self.assertEqual(9, catalog.main([*args, "classes2.dex"]))
        self.assertIn("partial host", output.getvalue())
        self.assertFalse(selected.parent.exists())
        with patch.object(catalog, "run_queries") as run, redirect_stderr(io.StringIO()), redirect_stdout(io.StringIO()):
            for name in ("classes.dex", "classes3.dex", "../classes2.dex", ""):
                self.assertEqual(1, catalog.main([*args, name]))
            self.assertEqual(1, catalog.main([str(self.root), "services", "home", "--dex", "classes2.dex"]))
            run.assert_not_called()

    def test_missing_dex_cannot_turn_an_incomplete_archive_into_a_negative_match(self):
        for entries in (("classes2.dex",), ("classes.dex", "classes3.dex")):
            with self.subTest(entries=entries):
                with zipfile.ZipFile(self.path, "w") as archive:
                    for name in entries:
                        archive.writestr(name, self.dex(b"content"))
                with self.assertRaisesRegex(ValueError, "missing classes"):
                    catalog.dex_entries(self.path)

    def test_lookup_distinguishes_declarations_overloads_and_cross_dex_references(self):
        db = sqlite3.connect(":memory:")
        self.addCleanup(db.close)
        # The declaration and the caller have different source entries.
        db.executescript("""
            CREATE TABLE dex_files(file_id, source_path, entry_name);
            INSERT INTO dex_files VALUES (0,'ui.apk','classes.dex'),(1,'ui.apk','classes2.dex');
            CREATE TABLE classes(file_id,descriptor);
            INSERT INTO classes VALUES (1,'Lx/A;');
            CREATE TABLE class_methods(file_id,class_descriptor,method_descriptor);
            INSERT INTO class_methods VALUES (1,'Lx/A;','Lx/A;->update(I)V'),(1,'Lx/A;','Lx/A;->update()V');
            CREATE TABLE class_fields(file_id,class_descriptor,field_descriptor);
            INSERT INTO class_fields VALUES (1,'Lx/A;','Lx/A;->flag:Z');
            CREATE TABLE method_calls(file_id,method,callee);
            INSERT INTO method_calls VALUES (0,'Lx/B;->a()V','Lx/A;->update(I)V'),(0,'Lx/B;->b()V','Lx/A;->update()V');
            CREATE TABLE method_field_accesses(file_id,method,using_type,field);
            INSERT INTO method_field_accesses VALUES (1,'Lx/A;->update()V','put','Lx/A;->flag:Z'),
                                                    (0,'Lx/B;->a()V','get','Lx/A;->flag:Z');
        """)

        def rows(descriptor, kind="definitions"):
            return list(db.execute(catalog.lookup(descriptor, kind)))

        self.assertEqual(4, len(rows("Lx/A;")))
        self.assertEqual([("ui.apk", "classes2.dex", "Lx/A;->flag:Z")], rows("Lx/A;->flag:Z"))
        self.assertEqual([("ui.apk", "classes2.dex", "Lx/A;->update()V")], rows("Lx/A;->update()V"))
        self.assertEqual([("ui.apk", "classes.dex", "Lx/B;->b()V", "Lx/A;->update()V")],
                         rows("Lx/A;->update()V", "callers"))
        self.assertEqual({("classes.dex", "get"), ("classes2.dex", "put")},
                         {(row[1], row[3]) for row in rows("Lx/A;->flag:Z", "accesses")})

    def test_invalid_descriptor_is_not_reported_as_an_empty_match(self):
        for kind, value in (("callers", "Lx/A;->f("), ("accesses", "Lx/A;->f()V"),
                            ("definitions", "Lx/A;->f:V"), ("definitions", "x.A")):
            with self.subTest(kind=kind, value=value), self.assertRaises(ValueError):
                catalog.lookup(value, kind)

    def test_ambiguous_security_build_is_not_chosen_by_directory_order(self):
        for relative in catalog.SCOPES["security"]:
            path = self.root / relative
            path.parent.mkdir(parents=True)
            path.touch()
        with self.assertRaisesRegex(ValueError, "expected one"):
            catalog.locate(self.root, "security")

    def test_clues_allow_only_a_stale_sha1(self):
        stale = self.dex(b"body", stale=True)
        with zipfile.ZipFile(self.path, "w") as archive:
            archive.writestr("classes.dex", stale)
        with self.assertRaisesRegex(ValueError, "SHA-1"):
            catalog.dex_entries(self.path)
        clues = []
        self.assertEqual(catalog.dex_entries(self.path, clues=clues), ["classes.dex"])
        self.assertEqual(clues, ["classes.dex"])
        for damaged in (stale[:-1], stale[:-1] + b"x"):
            with zipfile.ZipFile(self.path, "w") as archive:
                archive.writestr("classes.dex", damaged)
            with self.assertRaises(ValueError):
                catalog.dex_entries(self.path, clues=[])

    def test_mixed_partitions_are_not_one_rom(self):
        (self.root / "product/etc/build.prop").write_text(
            "ro.miui.ui.version.name=V140\nro.product.build.version.incremental=another\n")
        with self.assertRaisesRegex(ValueError, "product and system"):
            catalog.identity(self.root)

    def index(self, *args, error=None):
        with redirect_stdout(io.StringIO()) as out, redirect_stderr(io.StringIO()) as err:
            code = rom_index.main(["--root", str(self.root.parent), *args])
        if error:
            self.assertEqual(code, 2)
            self.assertIn(error, err.getvalue())
            return
        self.assertEqual(code, 0, err.getvalue())
        return json.loads(out.getvalue())

    @patch.object(rom_index, "engine", return_value=("dexsql", "v1"))
    @patch.object(rom_index, "run")
    def test_shared_queries_keep_origins_strict_mode_and_empty_tables(self, run, _engine):
        with zipfile.ZipFile(self.path, "w") as archive:
            archive.writestr("classes.dex", self.dex(b"body", stale=True))
        shutil.copytree(self.root, self.root.parent / "zeus")

        def reply(exe, command, *args):
            self.assertNotIn("--trusted-input", args)
            if command == "query-cache":
                self.assertEqual(args[args.index("--input") + 1], self.path)
                self.assertEqual(args[args.index("--mode") + 1], "table")
                self.assertEqual(args[args.index("--cache-file") + 1].name, "cache.dxa3")
            if command == "prepare-cache":
                (Path(args[-1]) / "cache.dxa3").write_bytes(b"cache")
            elif "entry_name FROM dex_files" in args[-1]:
                return "| entry_name |\n| classes.dex |"
            else:
                self.assertEqual(sum(a.startswith("--sql=") for a in args if isinstance(a, str)), 2)
                return "| dex_row |\n| dex_row |\n| V41:V42 |"

        run.side_effect = reply
        self.assertEqual(self.index("update")["built"], 1)
        self.assertEqual(self.index("update")["hashed"], 0)
        args = ["search", "class", "Absent", "Type", "Type", "--component", "services"]
        first = self.index(*args)
        self.assertEqual(first["dexsql_calls"], 1)
        empty, hit = (q["results"][0] for q in first["queries"])
        self.assertEqual(empty["rows"], [])
        self.assertEqual(hit["rows"], [["A", "B"]])
        self.assertEqual(hit["evidence"], "CLUE_ONLY")
        self.assertEqual([s["rom"] for s in hit["sources"]], ["fuxi", "zeus"])
        self.assertEqual(self.index(*args)["answer_hits"], 2)
        self.assertEqual(len(self.index(*args, "--strict")["skipped"]), 2)
        self.assertEqual(run.call_count, 3)
        self.path.write_bytes(b"new archive")
        self.index(*args, "--rom", "zeus", error="Host changed")

    @patch.object(rom_index, "engine", return_value=("dexsql", "v2"))
    @patch.object(rom_index, "run")
    def test_direct_query_requires_verified_entries_and_unchanged_source(self, run, _engine):
        with zipfile.ZipFile(self.path, "w") as archive:
            archive.writestr("classes.dex", self.dex(b"body"))
        run.side_effect = ["", "| entry_name |", "", "| entry_name |\n| classes.dex |", "| dex_row |\n| V41:V42 |"]
        self.index("update", error="Unexpected DexSQL entries")
        result = self.index("update")
        self.assertEqual((result["built"], result["direct"], result["caches"]), (0, 1, 0))
        self.index("update")
        args = ["search", "class", "Type", "--component", "services"]
        self.assertEqual(self.index(*args)["queries"][0]["results"][0]["rows"], [["A", "B"]])
        self.assertEqual(run.call_args.args[1:6], ("query", "--input", self.path, "--mode", "table"))
        self.assertEqual(self.index(*args)["answer_hits"], 1)
        self.path.write_bytes(b"changed")
        self.index(*args, error="Host changed")

    @patch.object(rom_index, "engine", return_value=("dexsql", "v2"))
    @patch.object(rom_index, "run")
    def test_index_splits_long_commands_and_never_caches_a_partial_answer(self, run, _engine):
        with zipfile.ZipFile(self.path, "w") as archive:
            archive.writestr("classes.dex", self.dex(b"body"))
        too_long = OSError()
        too_long.winerror = 206
        run.side_effect = ["", "| entry_name |\n| classes.dex |"]
        self.index("update")
        args = ["compare", "class", "TypeA", "TypeB", "--component", "services", "--limit", "1"]
        first, second = "| dex_row |\n| V41:V42 |", "| dex_row |\n| V43:V44 |"
        run.side_effect = [too_long, first, ValueError("batch failed")]
        self.index(*args, error="batch failed")
        self.assertEqual(self.index("status")["answers"], 0)
        run.side_effect = [too_long, first, second]
        result = self.index(*args)
        self.assertEqual(result["dexsql_calls"], 2)
        self.assertEqual([q["results"][0]["rows"] for q in result["queries"]], [[["A", "B"]], [["C", "D"]]])
        self.assertEqual(self.index(*args)["answer_hits"], 2)

    def test_incomplete_dexsql_batch_is_not_an_empty_result(self):
        with self.assertRaisesRegex(ValueError, "Expected 2"):
            rom_index.tables("| dex_row |", 2)

    def vpn_automation_db(self):
        sql = (catalog.SQL / "vpn_automation_contract.sql").read_text(encoding="utf-8")
        db = sqlite3.connect(":memory:")
        self.addCleanup(db.close)
        db.executescript("""
            CREATE TABLE dex_files(file_id,entry_name);
            INSERT INTO dex_files VALUES (1,'classes2.dex');
            CREATE TABLE class_methods(file_id,class_descriptor,method_name,method_descriptor);
            CREATE TABLE class_fields(class_descriptor,field_name,field_descriptor);
            CREATE TABLE method_calls(method_class,method_name,method,callee_class,callee_name,callee);
        """)
        return db, list(catalog.statements(sql))

    def test_vpn_automation_matches_both_sdk33_connectivity_owners(self):
        db, queries = self.vpn_automation_db()
        owners = ("Lcom/android/server/ConnectivityService;",
                  "Landroid/net/connectivity/com/android/server/ConnectivityService;",
                  "Lexample/ConnectivityService;")
        name = "callCallbackForRequest"
        callee = "createWithLocationInfoSanitizedIfNecessaryWhenParceled"
        for owner in owners:
            db.execute("INSERT INTO class_methods VALUES (1,?,?,?)", (owner, name, owner + name))
            db.execute("INSERT INTO method_calls VALUES (?,?,?,?,?,?)",
                       (owner, name, owner + name, owner, callee, owner + callee))
        methods, fields, calls = [db.execute(query).fetchall() for query in queries]
        self.assertCountEqual([("classes2.dex", owner + name) for owner in owners[:2]], methods)
        self.assertEqual([], fields)
        self.assertCountEqual([(owner + name, owner + callee) for owner in owners[:2]], calls)

    def test_wifi_state_reads_and_worker_waits_have_distinct_owners(self):
        db, queries = self.vpn_automation_db()
        service = "Lcom/android/server/wifi/WifiServiceImpl;"
        runner = "Lcom/android/server/wifi/WifiThreadRunner;"
        block = "Lcom/android/server/wifi/WifiThreadRunner$BlockingRunnable;"
        warden = "Lcom/android/server/wifi/ActiveModeWarden;"
        reads = (
            (service, "getWifiEnabledState", warden, "getWifiState()I"),
            (warden, "getWifiState", "Ljava/util/concurrent/atomic/AtomicInteger;", "get()I"),
            (service, "getConnectionInfo", runner, "call"),
            (service, "getScanResults", runner, "call"),
            (service, "startScan", runner, "call"),
            (runner, "call", runner, "runWithScissors"),
            (runner, "runWithScissors", block, "postAndWait"),
            (block, "postAndWait", "Ljava/lang/Object;", "wait(J)V"),
        )
        unrelated = (
            ("Lexample/WifiServiceImpl;", "startScan", runner, "call"),
            (service, "doSomethingElse", runner, "call"),
            (runner, "post", "Landroid/os/Handler;", "post"),
        )
        for owner, method, target, name in reads + unrelated:
            db.execute("INSERT INTO class_methods VALUES (1,?,?,?)", (owner, method, owner + method))
            db.execute("INSERT INTO method_calls VALUES (?,?,?,?,?,?)",
                       (owner, method, owner + method, target, name.split("(")[0], target + "->" + name))
        methods, fields, calls = [db.execute(query).fetchall() for query in queries]
        self.assertCountEqual([("classes2.dex", owner + method) for owner, method, _, _ in reads], methods)
        self.assertEqual([], fields)
        self.assertCountEqual([(o + m, target + "->" + n) for o, m, target, n in reads], calls)

    def test_toggle_queries_share_one_verified_input_and_keep_service_owners(self):
        with zipfile.ZipFile(self.path, "w") as archive:
            archive.writestr("classes.dex", self.dex(b"example"))
        with patch.object(catalog, "run_queries", return_value=0) as run, redirect_stdout(io.StringIO()):
            self.assertEqual(0, catalog.main([str(self.root), "services", "--query", "radio_actions",
                                              "--query", "system_toggles", "--query", "radio_actions"]))
        run.assert_called_once()
        command, queries = run.call_args.args
        self.assertEqual(1, command.count("--input"))
        radio = list(catalog.statements((catalog.SQL / "radio_actions.sql").read_text(encoding="utf-8")))
        self.assertEqual(radio, queries[:len(radio)])
        methods, calls, fields = queries[len(radio):]
        db = sqlite3.connect(":memory:")
        self.addCleanup(db.close)
        db.executescript("""
            CREATE TABLE dex_files(file_id,entry_name);
            INSERT INTO dex_files VALUES (1,'classes.dex');
            CREATE TABLE class_methods(file_id,class_descriptor,method_name,method_descriptor);
            CREATE TABLE method_calls(method_class,method_name,method,callee_name,callee);
            CREATE TABLE method_field_accesses(method_class,method_name,method,field_name,field,using_type);
        """)
        rotation = "Lcom/android/server/wm/DisplayRotation;"
        for owner in (rotation, "Lexample/DisplayRotation;"):
            name = owner + "->freezeRotation(I)V"
            db.execute("INSERT INTO class_methods VALUES (1,?,'freezeRotation',?)", (owner, name))
            db.execute("INSERT INTO method_calls VALUES (?,'freezeRotation',?,'setUserRotation',?)",
                       (owner, name, owner + "->setUserRotation(II)V"))
            db.execute("INSERT INTO method_field_accesses VALUES (?,'freezeRotation',?,'mRotation',?,'read')",
                       (owner, name, owner + "->mRotation:I"))
        method = rotation + "->freezeRotation(I)V"
        self.assertEqual([("classes.dex", method)], db.execute(methods).fetchall())
        self.assertEqual([(method, rotation + "->setUserRotation(II)V")], db.execute(calls).fetchall())
        self.assertEqual([(method, "read", rotation + "->mRotation:I")], db.execute(fields).fetchall())

    def test_bundled_queries_are_complete(self):
        for name in catalog.QUERIES:
            sql = (catalog.SQL / f"{name}.sql").read_text(encoding="utf-8")
            self.assertTrue(list(catalog.statements(sql)), name)
        self.assertEqual(["SELECT 'a;b';", "SELECT 2;"], list(catalog.statements("SELECT 'a;b'; SELECT 2;")))
        with self.assertRaisesRegex(ValueError, "unterminated"):
            list(catalog.statements("SELECT 1; SELECT 'bad"))
