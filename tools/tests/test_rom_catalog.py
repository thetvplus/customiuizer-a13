import hashlib
import io
import sqlite3
import tempfile
import unittest
import zipfile
import zlib
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from unittest.mock import patch

from tools import rom_catalog as catalog


class RomCatalogTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.path = self.root / catalog.SCOPES["services"][0]
        self.path.parent.mkdir(parents=True)
        (self.root / "system/system/build.prop").write_text(
            "ro.build.version.sdk=33\nro.build.version.incremental=V14.example\n")
        product = self.root / "product/etc"
        product.mkdir(parents=True)
        (product / "build.prop").write_text("ro.miui.ui.version.name=V140\n")

    @staticmethod
    def dex(payload):
        body = hashlib.sha1(payload, usedforsecurity=False).digest() + payload
        return b"dex\n039\0" + zlib.adler32(body).to_bytes(4, "little") + body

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

    def test_bundled_queries_are_complete(self):
        for name in catalog.QUERIES:
            sql = (catalog.SQL / f"{name}.sql").read_text(encoding="utf-8")
            self.assertTrue(list(catalog.statements(sql)), name)
        self.assertEqual(["SELECT 'a;b';", "SELECT 2;"], list(catalog.statements("SELECT 'a;b'; SELECT 2;")))
        with self.assertRaisesRegex(ValueError, "unterminated"):
            list(catalog.statements("SELECT 1; SELECT 'bad"))
