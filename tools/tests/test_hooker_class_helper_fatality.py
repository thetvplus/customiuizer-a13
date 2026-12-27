#!/usr/bin/env python3
"""Static contract tests for HookerClassHelper fatal propagation."""
import re
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent.parent
UTILS = REPO / "app/src/main/java/tv/withaibuild/customiuizer/mods/utils"


class HookerClassHelperFatalityContractTest(unittest.TestCase):
    text = (UTILS / "HookerClassHelper.kt").read_text(encoding="utf-8")

    def test_only_shared_fatality_policy(self):
        self.assertNotIn("fun throwIfFatal", self.text)
        self.assertNotIn("throwIfOutOfMemory", self.text)
        self.assertEqual(self.text.count("RuntimeFatality.throwIfFatal("), 4)
        policy = (UTILS / "RuntimeFatality.kt").read_text(encoding="utf-8")
        self.assertEqual(policy.count("fun throwIfFatal("), 1)
        for error in ("OutOfMemoryError", "ThreadDeath", "VirtualMachineError"):
            self.assertIn(f"is {error} -> throw current", policy)
        self.assertNotRegex(policy, r"is Error\b|initCause|setCause|XposedHelpers.log|Log\.")
        for required in ("0 until 8", "current == null", "current.cause", "next === current"):
            self.assertIn(required, policy)

    def test_callback_failure_order(self):
        for method in ("beforeHook", "afterHook"):
            with self.subTest(method=method):
                body = self.method(method)
                check = body.index("RuntimeFatality.throwIfFatal(t)")
                self.assertLess(check, body.index("XposedHelpers.log(t)"))

    def test_host_failure_precedes_after_hook(self):
        body = self.method("intercept")
        check = body.index("RuntimeFatality.throwIfFatal(t)")
        self.assertLess(body.index("RuntimeFatality.throwIfFatal(callback.throwable)"), body.index("afterHook(callback)"))
        self.assertLess(body.index("chain.proceed()"), check)
        self.assertLess(body.index("chain.proceed(args)"), check)
        self.assertLess(check, body.index("afterHook(callback)"))

    def test_constant_hook_java_api(self):
        self.assertIn("@JvmField val DO_NOTHING", self.text)
        self.assertRegex(self.text, r"@JvmStatic\s+fun returnConstant\(")

    def method(self, name):
        return self.text.split(f"fun {name}(", 1)[1].split("\n        }", 1)[0]

    def test_no_printStackTrace_globally(self):
        for path in (REPO / "app" / "src" / "main" / "java").rglob("*"):
            if path.is_file() and path.suffix in (".kt", ".java"):
                with self.subTest(path=path.relative_to(REPO)):
                    text = path.read_text(encoding="utf-8")
                    self.assertIsNone(
                        re.search(r"\.printStackTrace\s*\(", text),
                        f"{path} still contains printStackTrace",
                    )

    def test_source_hazard_baseline_empty(self):
        baseline = REPO / "docs" / "audit" / "SOURCE_HAZARD_BASELINE.json"
        text = baseline.read_text(encoding="utf-8")
        self.assertIn('"schema": 1', text)
        self.assertIn('"fingerprints": []', text)
        self.assertIn('"findings": []', text)

if __name__ == "__main__":
    unittest.main()
