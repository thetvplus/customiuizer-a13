import subprocess
import tempfile
import unittest
from pathlib import Path

from tools.check_text_encoding import check, _is_text_file, MOJIBAKE_PATTERNS, UTF8_BOM


class TextEncodingTest(unittest.TestCase):
    def test_tracked_text_is_checked_and_binary_and_untracked_files_are_ignored(self):
        # git ls-files only needs the index. No author, commit or global Git configuration.
        root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        subprocess.run(["git", "init", "-q", str(root)], check=True)
        tracked = {
            "guide.md": "# 你好世界\n简体中文测试".encode(),
            "README.md": b"Hello World\n",
            "CHANGELOG.md": "修复自定义动作保存后回到无动作的问题\n桌面手势页补齐重启桌面入口\n状态栏时钟、日期、温度、网速、电池".encode(),
            "app.apk": b"PK\x03\x04\x80\x81",
            "icon.png": b"\x89PNG\xff\xfe",
        }
        invalid = {
            "bom.md": (UTF8_BOM + b"Hello\n", "BOM"),
            "bad.txt": (b"Hello \x80\x81 World\n", "invalid UTF-8"),
            "replace.md": ("Hello\n\ufffd World\n".encode(), "U+FFFD replacement character at line 2"),
            "mixed.md": ("This is \u00e9\u00a1\u00b9 broken text\n".encode(), "mojibake"),
            "run.py": (UTF8_BOM + b"#!/usr/bin/env python3\nprint(1)\n", "shebang"),
        }
        for name, (data, _) in invalid.items():
            tracked[name] = data
        for name, data in tracked.items():
            (root / name).write_bytes(data)
        subprocess.run(["git", "add", "-f", "--", *tracked], cwd=root, check=True, capture_output=True)
        (root / "untracked.md").write_bytes(b"\x80\x81 broken")
        violations = check(root)
        self.assertEqual(set(invalid), {item["file"] for item in violations})
        for name, (_, reason) in invalid.items():
            with self.subTest(file=name):
                self.assertTrue(any(reason in v["reason"] for v in violations if v["file"] == name), violations)

    def test_is_text_file_coverage(self) -> None:
        self.assertTrue(_is_text_file("README.md"))
        self.assertTrue(_is_text_file("build.gradle.kts"))
        self.assertTrue(_is_text_file("app.properties"))
        self.assertTrue(_is_text_file("data.csv"))
        self.assertTrue(_is_text_file("gradlew"))
        self.assertTrue(_is_text_file(".gitignore"))
        self.assertFalse(_is_text_file("app.apk"))
        self.assertFalse(_is_text_file("icon.png"))
        self.assertFalse(_is_text_file("lib.jar"))

    def test_mojibake_regex_no_false_positives_on_common_chinese(self) -> None:
        safe = [
            "修复", "新增", "项目", "端口", "实现", "特性",
            "更新", "删除", "优化", "调整", "加固", "完成",
            "选择器", "生命周期", "状态栏", "偏好设置",
        ]
        for word in safe:
            self.assertIsNone(
                MOJIBAKE_PATTERNS.search(word),
                f"MOJIBAKE_PATTERNS must not match legitimate Chinese: {word}",
            )


if __name__ == "__main__":
    unittest.main()
