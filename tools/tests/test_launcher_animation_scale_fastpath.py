"""Keep animator timing local to the launcher. Behavior is covered on the JVM."""
import unittest
from pathlib import Path

MAIN = Path(__file__).resolve().parents[2] / "app/src/main/java/tv/withaibuild/customiuizer"


class LauncherAnimationScaleFastpathTest(unittest.TestCase):
    def test_no_binder_or_settings_lookup_for_animation_scale(self):
        launcher = (MAIN / "mods/LauncherAnimationHooks.kt").read_text(encoding="utf-8")
        helpers = (MAIN / "utils/HookUtils.kt").read_text(encoding="utf-8")
        self.assertIn("ValueAnimator.getDurationScale()", launcher)
        for lookup in ("ServiceManager", "IWindowManager", "Settings.Global", "getAnimationScale("):
            with self.subTest(lookup=lookup):
                self.assertNotIn(lookup, launcher)
                self.assertNotIn(lookup, helpers)
