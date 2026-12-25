import hashlib
import io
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
