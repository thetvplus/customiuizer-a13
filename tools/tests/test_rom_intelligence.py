#!/usr/bin/env python3
"""ROM tool regressions and optional veux image integration tests."""
from __future__ import annotations

import csv
import hashlib
import io
import json
import os
import shutil
import struct
import subprocess
import sys
import tempfile
import unittest
import zipfile
from contextlib import redirect_stdout
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

REPO = Path(__file__).resolve().parent.parent.parent


def run_py(script: str, *args: str, cwd: Path = REPO) -> tuple[int, str, str]:
    env = os.environ.copy()
    env["PYTHONIOENCODING"] = "utf-8"
    proc = subprocess.run(
        [sys.executable, str(REPO / "tools" / script), *args],
        cwd=cwd,
        capture_output=True,
        text=True,
        env=env,
        encoding="utf-8",
        errors="replace",
    )
    return proc.returncode, proc.stdout, proc.stderr


def veux_super_image() -> Path:
    configured = os.environ.get("A13_VEUX_SUPER_IMG")
    if not configured:
        raise unittest.SkipTest("set A13_VEUX_SUPER_IMG to run the veux integration tests")
    path = Path(configured).resolve()
    if not path.is_file():
        raise FileNotFoundError(f"A13_VEUX_SUPER_IMG does not point to a file: {path}")
    return path


class RomInventoryTests(unittest.TestCase):
    def test_help_returns_zero(self):
        rc, out, _ = run_py("rom_inventory.py", "--help")
        self.assertEqual(rc, 0, f"--help failed: {out}")

    def test_scan_empty_directory(self):
        """Scanning an empty directory must produce an empty JSON inventory."""
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp) / "out.json"
            rc, _, _ = run_py("rom_inventory.py", "-d", tmp, "-o", str(out), "-f", "json")
            self.assertEqual(rc, 0, f"non-zero exit for empty dir: {rc}")
            data = json.loads(out.read_text(encoding="utf-8"))
            self.assertEqual(data, [])

    def test_mixed_inventory_hashes_once_and_keeps_later_metadata_columns(self):
        from tools import rom_inventory

        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "a.apk").write_bytes(b"a")
            with zipfile.ZipFile(root / "b.jar", "w") as jar:
                jar.writestr("p/One.class", b"")
                jar.writestr("classes.dex", b"")
            out = root / "inventory.csv"
            with (
                patch.object(rom_inventory, "sha256", wraps=rom_inventory.sha256) as digest,
                patch.object(rom_inventory, "tool_available", return_value=False),
                redirect_stdout(io.StringIO()),
            ):
                self.assertEqual(0, rom_inventory.main(["-d", tmp, "-o", str(out), "-f", "csv", "--with-tools"]))
            self.assertEqual(2, digest.call_count)
            with out.open(encoding="utf-8", newline="") as stream:
                apk, jar = csv.DictReader(stream)
            self.assertEqual("", apk["class_count"])
            self.assertEqual("1", jar["class_count"])
            self.assertIn("classes.dex", jar["dex_entries"])
            self.assertEqual(jar["sampleId"], jar["SHA256"])

    def test_scan_tools_directory_finds_no_roms(self):
        """Scanning `tools` (no APK/JAR) must not report any APK or JAR samples."""
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp) / "out.json"
            # Copy one .py file as a non-ROM sample.
            shutil.copy(REPO / "tools" / "rom_inventory.py", Path(tmp) / "rom_inventory.py")
            rc, _, _ = run_py("rom_inventory.py", "-d", tmp, "-o", str(out), "-f", "json")
            self.assertEqual(rc, 0, f"non-zero exit: {rc}")
            data = json.loads(out.read_text(encoding="utf-8"))
            types = {row["sample_type"] for row in data}
            self.assertNotIn("APK", types)
            self.assertNotIn("JAR", types)

    def test_scan_directory_with_json_output(self):
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp) / "out.json"
            (Path(tmp) / "readme.txt").write_text("not a rom", encoding="utf-8")
            rc, _, _ = run_py("rom_inventory.py", "-d", tmp, "-o", str(out), "-f", "json")
            self.assertIn(rc, (0, 2), f"unexpected exit {rc}")
            if rc == 0:
                data = json.loads(out.read_text(encoding="utf-8"))
                self.assertIsInstance(data, list)




class RomSuperInspectorTests(unittest.TestCase):
    def test_help_returns_zero(self):
        rc, out, _ = run_py("rom_super_inspector.py", "--help")
        self.assertEqual(rc, 0, f"--help failed: {out}")

    def test_missing_rom_directory_fails(self):
        missing = REPO / "nonexistent_rom_dir"
        rc, out, err = run_py("rom_super_inspector.py", "-r", str(missing))
        self.assertIn(rc, (1, 2), f"expected failure for missing dir: {rc}")

    def test_empty_directory_with_allow_missing_returns_zero(self):
        with tempfile.TemporaryDirectory() as tmp:
            rc, out, _ = run_py("rom_super_inspector.py", "-r", tmp, "--allow-missing")
            self.assertEqual(rc, 0, f"--allow-missing empty dir failed: {rc}")


class LpOffsetRegressionTests(unittest.TestCase):
    """Regression tests for LP linear extent offset semantics.

    These intentionally fail under the old formula:
        start_bytes = (first_logical_sector + target_data) * 512
    and pass under the corrected formula:
        start_bytes = target_data * 512
    """

    def test_veux_like_product_a_offset_no_first_logical_sector_added(self):
        """first_logical_sector=2048, target_data=6144 -> 3145728, not 4194304."""

        from tools.rom_super_inspector import inspect_super

        class FakeExtent:
            target_source = 0
            target_type = 0
            target_data = 6144
            num_sectors = 1

        class FakePartition:
            name = b"product_a" + b"\x00" * (36 - len("product_a"))
            attributes = 0
            first_extent_index = 0
            num_extents = 1

        class FakeBlockDevice:
            partition_name = b"super" + b"\x00" * (36 - len("super"))
            first_logical_sector = 2048
            size = 10000000

        class FakeMetadata:
            partitions = [FakePartition()]
            extents = [FakeExtent()]
            block_devices = [FakeBlockDevice()]

        class FakeLiblp:
            LP_TARGET_TYPE_LINEAR = 0
            LP_TARGET_TYPE_ZERO = 1

            @staticmethod
            def ReadMetadata(path, slot):
                return FakeMetadata()

        with tempfile.TemporaryDirectory() as tmp:
            src = Path(tmp) / "super.img"
            src.write_bytes(struct.pack("<IHHHHIIII", 0xED26FF3A, 1, 0, 28, 12, 4096, 1, 1, 0)
                            + struct.pack("<HHII", 0xCAC3, 0, 1, 12))
            meta = inspect_super(src, FakeLiblp)

        self.assertEqual(len(meta["logical_partitions"]), 1)
        part = meta["logical_partitions"][0]
        self.assertEqual(part["name"], "product_a")
        ext = part["extents"][0]
        # Correct formula gives target_data * 512 = 6144 * 512
        self.assertEqual(ext["start_bytes_on_target_device"], 6144 * 512)
        # Old formula would have given (2048 + 6144) * 512
        self.assertNotEqual(ext["start_bytes_on_target_device"], (2048 + 6144) * 512)
        self.assertEqual(
            ext["target_device_first_logical_sector"], 2048,
            "first_logical_sector must be preserved as metadata, not added",
        )

    def test_multi_extent_partition_preserves_order_and_source(self):
        """A partition with multiple linear extents keeps them in order."""

        from tools.rom_super_inspector import inspect_super

        class FakeExtent:
            def __init__(self, src, ttype, data, sectors):
                self.target_source = src
                self.target_type = ttype
                self.target_data = data
                self.num_sectors = sectors

        class FakePartition:
            name = b"vendor_a" + b"\x00" * (36 - len("vendor_a"))
            attributes = 0
            first_extent_index = 0
            num_extents = 3

        class FakeBlockDevice:
            partition_name = b"super" + b"\x00" * (36 - len("super"))
            first_logical_sector = 1024
            size = 10000000

        class FakeMetadata:
            partitions = [FakePartition()]
            extents = [
                FakeExtent(0, 0, 1000, 10),
                FakeExtent(0, 0, 2000, 20),
                FakeExtent(0, 0, 3000, 30),
            ]
            block_devices = [FakeBlockDevice()]

        class FakeLiblp:
            LP_TARGET_TYPE_LINEAR = 0
            LP_TARGET_TYPE_ZERO = 1

            @staticmethod
            def ReadMetadata(path, slot):
                return FakeMetadata()

        with tempfile.TemporaryDirectory() as tmp:
            src = Path(tmp) / "super.img"
            src.write_bytes(struct.pack("<IHHHHIIII", 0xED26FF3A, 1, 0, 28, 12, 4096, 1, 1, 0)
                            + struct.pack("<HHII", 0xCAC3, 0, 1, 12))
            meta = inspect_super(src, FakeLiblp)

        part = meta["logical_partitions"][0]
        self.assertEqual(part["num_extents"], 3)
        self.assertEqual(part["extents"][0]["start_bytes_on_target_device"], 1000 * 512)
        self.assertEqual(part["extents"][1]["start_bytes_on_target_device"], 2000 * 512)
        self.assertEqual(part["extents"][2]["start_bytes_on_target_device"], 3000 * 512)

    def test_unsupported_target_type_is_warned_not_crash(self):
        """A non-linear extent must be skipped with a warning."""

        from tools.rom_super_inspector import inspect_super

        class FakeExtent:
            target_source = 0
            target_type = 99
            target_data = 100
            num_sectors = 10

        class FakePartition:
            name = b"odm_a" + b"\x00" * (36 - len("odm_a"))
            attributes = 0
            first_extent_index = 0
            num_extents = 1

        class FakeBlockDevice:
            partition_name = b"super" + b"\x00" * (36 - len("super"))
            first_logical_sector = 0
            size = 10000000

        class FakeMetadata:
            partitions = [FakePartition()]
            extents = [FakeExtent()]
            block_devices = [FakeBlockDevice()]

        class FakeLiblp:
            LP_TARGET_TYPE_LINEAR = 0
            LP_TARGET_TYPE_ZERO = 1

            @staticmethod
            def ReadMetadata(path, slot):
                return FakeMetadata()

        with tempfile.TemporaryDirectory() as tmp:
            src = Path(tmp) / "super.img"
            src.write_bytes(struct.pack("<IHHHHIIII", 0xED26FF3A, 1, 0, 28, 12, 4096, 1, 1, 0)
                            + struct.pack("<HHII", 0xCAC3, 0, 1, 12))
            meta = inspect_super(src, FakeLiblp)

        part = meta["logical_partitions"][0]
        self.assertEqual(part["extents"], [])
        self.assertTrue(any("target_type" in w for w in meta["warnings"]))


class RomFsProbeTests(unittest.TestCase):
    def test_authoritative_fs_detection_ext4(self):
        """ext4 superblock magic is at 1024+56, not byte 0."""

        from tools.rom_fs_probe import detect_fs

        with tempfile.TemporaryDirectory() as tmp:
            img = Path(tmp) / "fake_ext4.img"
            data = bytearray(4096)
            data[1024 + 56] = 0x53
            data[1024 + 57] = 0xEF
            img.write_bytes(bytes(data))
            fs, _ = detect_fs(img)
            self.assertEqual(fs, "EXT4")

    def test_authoritative_fs_detection_erofs(self):
        """EROFS superblock magic is at 1024."""

        from tools.rom_fs_probe import detect_fs

        with tempfile.TemporaryDirectory() as tmp:
            img = Path(tmp) / "fake_erofs.img"
            data = bytearray(4096)
            struct.pack_into("<I", data, 1024, 0xE0F5E1E2)
            img.write_bytes(bytes(data))
            fs, _ = detect_fs(img)
            self.assertEqual(fs, "EROFS")

    def test_authoritative_fs_detection_f2fs(self):
        """F2FS primary superblock magic is at 1024."""

        from tools.rom_fs_probe import detect_fs

        with tempfile.TemporaryDirectory() as tmp:
            img = Path(tmp) / "fake_f2fs.img"
            data = bytearray(8192)
            struct.pack_into("<I", data, 1024, 0xF2F52010)
            img.write_bytes(bytes(data))
            fs, _ = detect_fs(img)
            self.assertEqual(fs, "F2FS")

    def test_authoritative_fs_detection_squashfs(self):
        """squashfs magic is at byte 0."""

        from tools.rom_fs_probe import detect_fs

        with tempfile.TemporaryDirectory() as tmp:
            img = Path(tmp) / "fake_squashfs.img"
            data = bytearray(4096)
            data[0:4] = b"hsqs"
            img.write_bytes(bytes(data))
            fs, _ = detect_fs(img)
            self.assertEqual(fs, "SQUASHFS")

    def test_unknown_when_no_magic(self):

        from tools.rom_fs_probe import detect_fs

        with tempfile.TemporaryDirectory() as tmp:
            img = Path(tmp) / "empty.img"
            img.write_bytes(b"\x00" * 8192)
            fs, _ = detect_fs(img)
            self.assertEqual(fs, "UNKNOWN")


class RomPartExtractorTests(unittest.TestCase):
    def test_help_returns_zero(self):
        rc, out, _ = run_py("rom_part_extractor.py", "--help")
        self.assertEqual(rc, 0, f"--help failed: {out}")

    def test_sparse_range_crosses_raw_fill_and_hole_with_extended_headers(self):
        from tools.rom_part_extractor import _copy_from_sparse

        def chunk(kind, count, data=b""):
            return struct.pack("<HHII", kind, 0, count, len(data) + 16) + bytes(4) + data

        image = (struct.pack("<IHHHHIIII", 0xED26FF3A, 1, 0, 32, 16, 4, 6, 5, 0) + bytes(4)
                 + chunk(0xCAC1, 1, b"skip") + chunk(0xCAC2, 2, b"ABCD")
                 + chunk(0xCAC4, 0, bytes(4)) + chunk(0xCAC3, 2) + chunk(0xCAC1, 1, b"tail"))
        out = io.BytesIO()
        self.assertEqual(18, _copy_from_sparse(io.BytesIO(image), out, 5, 18))
        self.assertEqual(b"BCDABCD" + bytes(8) + b"tai", out.getvalue())
        with self.assertRaises(ValueError):
            _copy_from_sparse(io.BytesIO(image[:-2]), io.BytesIO(), 5, 18)

    def test_raw_extent_never_succeeds_on_short_read(self):
        from tools.rom_part_extractor import _copy_bytes

        with self.assertRaises(ValueError):
            _copy_bytes(io.BytesIO(b"x"), io.BytesIO(), 2)

    def test_zero_extents_preserve_following_offsets_and_final_length(self):
        from tools.rom_part_extractor import extract_partition
        from tools.rom_super_inspector import inspect_super

        part = SimpleNamespace(name=b"system_a", attributes=0, first_extent_index=0, num_extents=3)
        device = SimpleNamespace(partition_name=b"super", first_logical_sector=1, size=1024)
        zero = SimpleNamespace(target_type=1, num_sectors=1)
        linear = SimpleNamespace(target_type=0, num_sectors=1, target_source=0, target_data=1)
        metadata = SimpleNamespace(partitions=[part], block_devices=[device], extents=[zero, linear, zero])
        liblp = SimpleNamespace(LP_TARGET_TYPE_LINEAR=0, LP_TARGET_TYPE_ZERO=1, ReadMetadata=lambda *_: metadata)
        with tempfile.TemporaryDirectory() as tmp:
            src, out = Path(tmp) / "super.img", Path(tmp) / "system.img"
            src.write_bytes(b"a" * 512 + b"b" * 512)
            result = extract_partition(src, "system_a", out, liblp)
            self.assertEqual([], result["warnings"])
            info = inspect_super(src, liblp)["logical_partitions"][0]
            self.assertEqual(out.stat().st_size, info["size_bytes"])
            self.assertEqual(bytes(512) + b"b" * 512 + bytes(512), out.read_bytes())

    def test_bad_extents_never_replace_an_existing_image(self):
        from tools.rom_part_extractor import extract_partition

        part = SimpleNamespace(name=b"system_a", first_extent_index=0, num_extents=2)
        device = SimpleNamespace(partition_name=b"super", first_logical_sector=1, size=1536)
        first = SimpleNamespace(target_type=0, target_source=0, target_data=1, num_sectors=1)
        metadata = SimpleNamespace(partitions=[part], block_devices=[device])
        liblp = SimpleNamespace(LP_TARGET_TYPE_LINEAR=0, LP_TARGET_TYPE_ZERO=1, ReadMetadata=lambda *_: metadata)
        with tempfile.TemporaryDirectory() as tmp:
            src, out = Path(tmp) / "super.img", Path(tmp) / "system.img"
            src.write_bytes(bytes(1024))
            out.write_bytes(b"known good")
            for change in (None, {"target_type": 2}, {"target_source": 1}, {"target_data": 0}, {"target_data": 2}):
                with self.subTest(extent=change):
                    metadata.extents = [first]
                    if change:
                        metadata.extents.append(SimpleNamespace(**(vars(first) | change)))
                    with self.assertRaises(ValueError):
                        extract_partition(src, "system_a", out, liblp)
                    self.assertEqual(b"known good", out.read_bytes())
                    self.assertEqual({src, out}, set(Path(tmp).iterdir()))
            with self.assertRaisesRegex(ValueError, "overwrite"):
                extract_partition(src, "system_a", src, liblp)
            self.assertEqual(bytes(1024), src.read_bytes())

    def test_partition_names_cannot_select_an_output_directory(self):
        from tools.rom_part_extractor import partition_filename

        self.assertEqual("system_ext_a.img", partition_filename("system_ext_a"))
        for name in ("../system", r"..\system", "C:system", "/system", "", ".."):
            with self.subTest(name=name), self.assertRaises(ValueError):
                partition_filename(name)

    def test_default_run_cleans_temp_partition(self):
        super_img = veux_super_image()
        with tempfile.TemporaryDirectory() as tmp, patch.dict(os.environ, {"TMPDIR": tmp}):
            workdir = Path(tmp)
            rc, out, err = run_py("rom_part_extractor.py", str(super_img), "system_ext_a", cwd=workdir)
            self.assertEqual(rc, 0, out + err)
            self.assertIn("system_ext_a", out)
            self.assertEqual([], list(workdir.iterdir()))


class RomApkExtractTests(unittest.TestCase):
    def test_help_returns_zero(self):
        rc, out, _ = run_py("rom_apk_extract.py", "--help")
        self.assertEqual(rc, 0, f"--help failed: {out}")

    def test_default_pipeline_cleans_temp_partition(self):
        super_img = veux_super_image()

        with tempfile.TemporaryDirectory() as tmp, patch.dict(os.environ, {"TMPDIR": tmp}):
            out = Path(tmp) / "MiuiSystemUI.apk"
            rc, out_text, err = run_py(
                "rom_apk_extract.py",
                str(super_img),
                "/priv-app/MiuiSystemUI/MiuiSystemUI.apk",
                "--partition", "system_ext_a",
                "--out", str(out),
            )
            self.assertEqual(rc, 0, out_text + err)
            self.assertTrue(out.is_file(), "MiuiSystemUI.apk was not written")
            self.assertEqual({out}, set(out.parent.iterdir()))
            data = json.loads(out_text.splitlines()[-1])
            with out.open("rb") as stream:
                digest = hashlib.file_digest(stream, "sha256").hexdigest()
            self.assertEqual(data["sha256"], digest)
            self.assertEqual(data["bytes"], out.stat().st_size)
            # These identify the extracted bytes only. DEX integrity is checked separately.
            self.assertIn(digest, {
                "bb0c60c06dbb773979a0ffe9aa80b626cabff26416d0d54f9cdc48c946c47453",  # OS1.0.9
                "dd2271dfcd6975c0d8997d4a00a7ee975b0b45f7da6737487f4bf7dfed867b94",  # previous fixture
            })


if __name__ == "__main__":
    unittest.main()
