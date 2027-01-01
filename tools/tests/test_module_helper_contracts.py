"""Source contracts for host failure boundaries that must also hold after Kotlin migrations."""

from collections import Counter
from pathlib import Path
import re
import unittest
from xml.etree import ElementTree as ET


ROOT = Path(__file__).resolve().parents[2]
SOURCE = (ROOT / "app/src/main/java/tv/withaibuild/customiuizer/mods/utils/ModuleHelper.kt").read_text(encoding="utf-8")
FUNCTION = re.compile(r"^ {4,8}(?:(?:private|internal) )?fun (?:<T> )?(\w+)\(", re.MULTILINE)
CATCH = re.compile(r"^( *)} catch \((?P<var>\w+): (?P<type>\w+)\) \{(?P<body>.*?)(?=^\1})", re.MULTILINE | re.DOTALL)
ENTRIES = list(FUNCTION.finditer(SOURCE))
BODIES = [
    (match[1], SOURCE[match.start():ENTRIES[i + 1].start() if i + 1 < len(ENTRIES) else None])
    for i, match in enumerate(ENTRIES)
]


def body(name):
    result, = [text for method, text in BODIES if method == name]
    return result


class ModuleHelperContracts(unittest.TestCase):
    def ordered(self, text, *fragments):
        start = 0
        for fragment in fragments:
            start = text.index(fragment, start) + len(fragment)

    def test_every_catch_propagates_fatal_causes_before_side_effects(self):
        self.assertNotIn("fun throwIfFatal", SOURCE)
        self.assertNotIn("throwIfOutOfMemory", SOURCE)
        counts = Counter()
        for name, text in BODIES:
            for match in CATCH.finditer(text):
                with self.subTest(name=name, exception=match["type"]):
                    counts[name] += 1
                    self.assertEqual(match["body"].strip().splitlines()[0], f"throwIfFatal({match['var']})")
                    self.assertEqual(match["body"].count("throwIfFatal("), 1)
                    self.assertNotRegex(match["body"], r"\.cause\b|is \w+Error|\.getCause\(")
        self.assertEqual(sum(counts.values()), len(re.findall(r"\bcatch\s*\(", SOURCE)))
        self.assertEqual(counts, Counter(
            hookMethod=1, hookExact=1, hookAll=1,
            getStaticObjectFieldSilently=1, getObjectFieldSilently=1, findContext=1,
            getNextMIUIAlarmTime=1, openAppInfo=2, getActionImage=1, getActionName=1,
            notifyObserver=1, handlePreferenceChanged=1, guarded=4, register=1, tryRelease=2,
        ))

    def test_overloads_share_failure_and_recording_paths(self):
        for helper, entries in (
            ("hookExact", {"findAndHookMethod": 2, "findAndHookMethodWithId": 2,
                           "findAndHookMethodSilently": 2, "findAndHookConstructor": 1}),
            ("hookAll", {"hookAllMethods": 2, "hookAllConstructors": 2, "hookAllMethodsSilently": 2}),
        ):
            methods = [(n, t) for n, t in BODIES if n in entries]
            self.assertEqual(Counter(n for n, _ in methods), entries)
            for name, text in methods:
                self.assertIn(f"{helper}(", text)
                self.assertEqual("silent = true" in text, name.endswith("Silently"))
            self.ordered(body(helper), "HookInstaller.isRecording()", "resolveClass(", "recordCount(",
                         "throwIfFatal(t)", "recordHookFailure(", "if (!silent) log(")
        self.ordered(body("hookExact"), "if (recording)", "args.lastIndex",
                     "XposedHelpers.findClass(type, target.classLoader)", "recordCount(")
        for reason in ("MEMBER_NOT_FOUND", "CLASS_NOT_FOUND", "HOOK_FAILED"):
            self.assertIn(f"HookFailureReason.{reason}", body("recordHookFailure"))

    def test_reflection_fallbacks_do_not_log_or_reset_caches(self):
        self.assertIn('NOT_EXIST_SYMBOL = "ObjectFieldNotExist"', SOURCE)
        for method in ("getStaticObjectField", "getObjectField"):
            text = body(method + "Silently")
            self.ordered(text, f"XposedHelpers.{method}(", "throwIfFatal(t)", "NOT_EXIST_SYMBOL")
            self.assertNotIn("log(", text)
        text = body("findContext")
        self.ordered(text, "lpparam?.classLoader ?: MainModule::class.java.classLoader", "activityThread = it",
                     "application.invoke(null)", "?: methods.thread.invoke(null)", "systemContext.invoke(it)")
        self.assertRegex(CATCH.search(text)["body"].strip(), r"^throwIfFatal\(t\)\s+(?:return )?null$")

    def test_preference_and_guarded_callbacks_isolate_ordinary_failures(self):
        self.ordered(body("handlePreferenceChanged"), "in prefObservers", "notifyObserver(",
                     "in keyedPrefObservers.values", "notifyObserver(", "in ownedPrefObservers",
                     "callback.onChange(owner, key)", "observer?.onChange(key)", "if (cleared) dropOwnedObserver(")
        for name, text in BODIES:
            if name not in ("notifyObserver", "handlePreferenceChanged", "guarded"):
                continue
            failure = CATCH.search(text)
            if failure is None:
                self.assertIn("callbackLogger", text)
                continue
            catch = failure["body"]
            self.assertNotRegex(catch, r"\bthrow\b|\.remove\(")
            self.assertIn("logGuardedFailure(" if "failureLogger:" in text else "log(t)", catch)
            if "block.call()" in text:
                self.assertTrue(catch.strip().endswith("fallback"))

    def test_receiver_registration_rolls_back_before_publishing(self):
        self.ordered(body("register"), "context.registerReceiver(", "RegistrationState.ACTIVE", "return true",
                     "throwIfFatal(t)", "release()", "log(key, t)", "return false")
        self.ordered(body("registerModuleReceiver"), "synchronized(moduleReceivers)", "drainStale(staleModuleReceivers",
                     "entry.register(", "moduleReceivers.put(", "moduleReceivers[key] === entry", "entry.release()")
        self.ordered(body("registerOwnedReceiver"), "synchronized(bucket)", "drainStale(staleOwnedReceivers",
                     "entry.register(", "bucket.removeOwner(owner)", "ownedReceivers[key] !== bucket", "bucket.entries.add(entry)")
        self.assertIn("existing !== owner", body("removeOwner"))

    def test_unregister_failures_are_bounded_and_retried_separately(self):
        self.assertRegex(SOURCE, r"@Synchronized\s+fun release\(")
        self.assertRegex(SOURCE, r"@Synchronized\s+fun tryRelease\(")
        self.ordered(body("tryRelease"), "context.unregisterReceiver(", "IllegalArgumentException", "throwIfFatal(t)",
                     "catch (t: Throwable)", "RegistrationState.STALE", "return false", "RegistrationState.RELEASED", "return true")
        self.assertNotIn("log(", body("tryRelease"))
        self.ordered(body("release"), "tryRelease()", "staleModuleReceivers else staleOwnedReceivers", "addToStale(")
        self.ordered(body("addToStale"), "entry.key", "synchronized(queue)", "map[entry.key] !== queue", "queue.add(entry)")
        self.ordered(body("drainStale"), "synchronized(queue)", "tryRelease()", "map.remove(key, queue)", "queue.size < MAX_STALE_RECEIVERS")

    def test_app_info_uses_host_package_and_user(self):
        text = body("openAppInfo")
        self.ordered(text, "miui.intent.action.APP_MANAGER_APPLICATION_DETAIL", "com.miui.securitycenter",
                     '"package_name", pkg', "miui.intent.extra.USER_ID", "context.startActivity(intent)",
                     "throwIfFatal(t)", "Settings.ACTION_APPLICATION_DETAILS_SETTINGS", '"package:$pkg"',
                     "if (user == 0)", "startActivityAsUser", "UserHandle::class.java, user", "throwIfFatal(t)", "log(t)")
        self.assertNotIn("log(", CATCH.search(text)["body"])

    def test_action_names_icons_and_resource_configuration(self):
        self.ordered(body("getModuleContext"), "createPackageContext(HookUtils.modulePkg", "createDeviceProtectedStorageContext()",
                     "modulePackageContext = it", "createConfigurationContext(config)")
        self.assertIn("context.resources.configuration", body("getModuleRes"))
        for method in ("getActionName", "getActionImage"):
            text = body(method)
            self.ordered(text, '_action", 1', "8 ->", '_app"', "20 ->", '_activity"')
            self.assertRegex(CATCH.search(text)["body"].strip(), r"^throwIfFatal\(t\)\s+(?:return )?null$")
        text = body("getActionName")
        self.ordered(text, "GlobalActions.getActionResId(action)", "9 ->", "_shortcut_name", "10 ->", "_toggle",
                     "20 ->", "name.isNullOrEmpty()", "HookUtils.getAppName(module, pref, true)")
        self.assertIn('GlobalActions.toggleName(getModuleRes(context), prefs.getInt("${key}_toggle", 0))', text)

    def test_saved_toggle_ids_still_select_the_same_settings(self):
        arrays = ET.parse(ROOT / "app/src/main/res/values/arrays.xml")
        values = arrays.findall("./integer-array[@name='global_toggles_val']/item")
        labels = arrays.findall("./string-array[@name='global_toggles']/item")
        choices = [(int(value.text), label.text) for value, label in zip(values, labels, strict=True)]
        self.assertCountEqual(choices, [
            (1, "@string/array_global_toggle_wifi"),
            (2, "@string/array_global_toggle_bt"),
            (3, "@string/system_secureqs_location_title"),
            (4, "@string/array_global_toggle_nfc"),
            (5, "@string/array_global_toggle_sound"),
            (6, "@string/array_global_toggle_brightness"),
            (7, "@string/array_global_toggle_rotation"),
            (8, "@string/array_global_toggle_torch"),
            (9, "@string/array_global_toggle_mobiledata"),
            (10, "@string/system_statusbaricons_hotspot_title"),
        ])
