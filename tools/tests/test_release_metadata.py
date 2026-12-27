import unittest
from datetime import date

from tools.check_release_metadata import monthly_release, next_release, source_version, validate_metadata, version_order


class ReleaseMetadataTest(unittest.TestCase):
    def setUp(self):
        self.gradle = 'val lastVersion = 142\nval lastVersionName = "r13.14.1"'
        self.logs = {"CHANGELOG.md": "## r13.14.1\n`versionCode 142`\n## r13.13.0\n`versionCode 141`",
                     "CHANGELOG_EN.md": "## r13.14.1\n`versionCode 142`"}

    def test_both_languages_current_version_and_tag(self):
        self.assertEqual(("r13.14.1", 142), validate_metadata(self.gradle, self.logs, "r13.14.1"))

    def test_wrong_or_missing_tag_fails(self):
        for tag in ("", "r13.13.0", "142-r13.14.1"):
            with self.subTest(tag=tag), self.assertRaises(ValueError):
                validate_metadata(self.gradle, self.logs, tag)

    def test_stale_english_or_chinese_version_code_fails(self):
        for filename in self.logs:
            for old, new in (("r13.14.1", "r13.13.0"), ("142", "141")):
                bad = self.logs | {filename: self.logs[filename].replace(old, new)}
                with self.subTest(filename=filename, old=old), self.assertRaises(ValueError):
                    validate_metadata(self.gradle, bad)

    def test_a14_metadata_cannot_pass(self):
        with self.assertRaises(ValueError):
            validate_metadata(self.gradle.replace("r13.14.1", "r14.14.0"), self.logs)

    def test_stable_release_sequence_and_numeric_order(self):
        self.assertEqual("r2612.1", next_release("r13.14.3", date(2026, 12, 31)))
        self.assertEqual("r2701.1", next_release("r2612.1", date(2027, 1, 1)))
        self.assertEqual("r2701.2", next_release("r2701.1", date(2027, 1, 2)))
        self.assertEqual("r2701.10", next_release("r2701.9", date(2027, 1, 31)))
        versions = ["r13.14.3", "r2612.9", "r2612.10", "r2612", "r2701.1"]
        self.assertEqual(versions, sorted(reversed(versions), key=version_order))
        with self.assertRaises(ValueError):
            next_release("r2701.1", date(2026, 12, 31))

    def test_monthly_follows_all_daily_versions_and_closes_the_series(self):
        self.assertEqual("r2612", monthly_release("r2612.128"))
        self.assertEqual("r2701.1", next_release("r2612", date(2027, 1, 1)))
        with self.assertRaises(ValueError):
            next_release("r2612", date(2026, 12, 31))
        for name in ("r2612", "r2600", "r2613", "r13.14.3"):
            with self.subTest(name=name), self.assertRaises(ValueError):
                monthly_release(name)

    def test_calendar_headings_and_invalid_months(self):
        gradle = self.gradle.replace("r13.14.1", "r2612.1")
        logs = {k: v.replace("r13.14.1", "r2612.1 — 2026-12-04") for k, v in self.logs.items()}
        self.assertEqual(("r2612.1", 142), validate_metadata(gradle, logs, "r2612.1"))
        for invalid in ("r2600.1", "r2613.1", "r2612.0", "r2612.01", "r2612.1-rc1", "r2612.1.2"):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                source_version(gradle.replace("r2612.1", invalid))
