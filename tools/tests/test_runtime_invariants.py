"""Runtime safety invariant tests."""

import importlib.util
import sys
import unittest
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent.parent
INVARIANTS_PATH = REPO_ROOT / "tools" / "check-invariants.py"
INSTALLER_PATH = (
    REPO_ROOT
    / "app"
    / "src"
    / "main"
    / "java"
    / "tv"
    / "withaibuild"
    / "customiuizer"
    / "installers"
    / "SampleInstaller.java"
)
PREFERENCE_BOOTSTRAP_PATH = (
    REPO_ROOT
    / "app"
    / "src"
    / "main"
    / "java"
    / "tv"
    / "withaibuild"
    / "customiuizer"
    / "utils"
    / "PreferenceBootstrap.java"
)

_spec = importlib.util.spec_from_file_location("runtime_invariants", INVARIANTS_PATH)
runtime_invariants = importlib.util.module_from_spec(_spec)
sys.modules["runtime_invariants"] = runtime_invariants
_spec.loader.exec_module(runtime_invariants)


class ArgumentCopyInvariant(unittest.TestCase):
    def test_expression_body_does_not_consume_another_method_or_require_braces(self):
        check = runtime_invariants.check_no_redundant_arg_marshalling
        path = Path("customiuizer/mods/Blur.kt")
        head = "override fun intercept(chain: Chain): Any? =\n    "
        self.assertFalse(check(path, head + "chain.proceed()"))
        copy = "chain.proceed(chain.args.toTypedArray())"
        self.assertEqual(1, len(check(path, head + copy + "\nfun next() { args[1] = 42 }")))
        self.assertFalse(check(path, head + "chain.proceed(chain.args.toTypedArray().also { it[1] = 42 })"))


class DeferredCallbackInvariant(unittest.TestCase):
    def test_literal_touch_result_does_not_exempt_work_in_the_callback(self):
        check = runtime_invariants.check_guard_deferred_callbacks
        path = Path("customiuizer/mods/Slider.kt")
        self.assertFalse(check(path, "slider.setOnTouchListener { _, _ -> true }"))
        self.assertTrue(check(path, "slider.setOnTouchListener { _, _ -> update(); true }"))
        self.assertTrue(check(path, "slider.setOnTouchListener { _, _ -> view.isEnabled }"))


class InstallerOomBoundaryInvariant(unittest.TestCase):
    def test_throwable_catch_without_oom_rethrow_fails(self) -> None:
        text = "try { install(); } catch (Throwable ignored) { return; }"
        self.assertTrue(runtime_invariants.check_installer_oom_boundary(INSTALLER_PATH, text))

    def test_java_oom_rethrow_passes(self) -> None:
        text = (
            "try { install(); } catch (Throwable t) {"
            " if (t instanceof OutOfMemoryError) throw (OutOfMemoryError) t;"
            " return; }"
        )
        self.assertEqual(
            runtime_invariants.check_installer_oom_boundary(INSTALLER_PATH, text),
            [],
        )

    def test_kotlin_oom_rethrow_passes(self) -> None:
        path = INSTALLER_PATH.with_suffix(".kt")
        text = (
            "try { install() } catch (t: Throwable) {"
            " if (t is OutOfMemoryError) throw t"
            " return }"
        )
        self.assertEqual(runtime_invariants.check_installer_oom_boundary(path, text), [])

    def test_preference_bootstrap_throwable_without_runtime_fatality_fails(self) -> None:
        text = "try { prefs.getAll(); } catch (Throwable t) { recordFailure(\"x\", t); }"
        self.assertTrue(
            runtime_invariants.check_installer_oom_boundary(PREFERENCE_BOOTSTRAP_PATH, text)
        )

    def test_preference_bootstrap_runtime_fatality_passes(self) -> None:
        text = (
            "try { prefs.getAll(); } catch (Throwable t) {"
            " RuntimeFatality.throwIfFatal(t);"
            " recordFailure(\"x\", t);"
            " return;"
            " }"
        )
        self.assertEqual(
            runtime_invariants.check_installer_oom_boundary(PREFERENCE_BOOTSTRAP_PATH, text),
            [],
        )


if __name__ == "__main__":
    unittest.main()
