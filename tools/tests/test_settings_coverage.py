import shutil
import tempfile
import unittest
from pathlib import Path
import xml.etree.ElementTree as ET

from tools import check_settings_coverage as coverage
from tools.generate_settings import generate, search_rows


class SettingsCoverageTest(unittest.TestCase):
    def fixture(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        root = Path(temp.name)
        code = "app/src/main/java/tv/withaibuild/customiuizer"
        for relative in ("app/src/main/res/xml", "app/src/main/res/values", f"{code}/subs"):
            shutil.copytree(coverage.ROOT / relative, root / relative)
        shutil.copy(coverage.ROOT / code / "SettingsPages.kt", root / code)
        (root / "tools").mkdir()
        shutil.copy(coverage.ROOT / "tools/settings_value_contract.json", root / "tools")
        return root

    def test_current_pages_are_complete_and_keep_saved_values(self):
        errors, counts = coverage.audit()
        self.assertEqual([], errors)
        self.assertEqual(33, counts["pages"])
        self.assertEqual(24, counts["detail_routes"])
        index = generate(coverage.ROOT)
        self.assertEqual(counts["searchable_entries"], index.count("add(ModData("))
        self.assertIn('ModData("pref_key_launcher_mods"', index)
        self.assertIn('ModData("pref_key_system_vpnauto_network_mode"', index)
        self.assertNotIn('ModData("pref_key_system_vpnauto_exclude_networks"', index)
        self.assertIn('"pref_key_system_vpnauto_exclude_networks" -> value is Set<*>', index)

    def test_headings_do_not_cross_group_boundaries_or_expose_hidden_descendants(self):
        group = ET.fromstring('''<PreferenceScreen xmlns:android="http://schemas.android.com/apk/res/android"
            xmlns:app="http://schemas.android.com/apk/res-auto">
            <PreferenceCategory android:title="@string/unrelated" app:isPreferenceVisible="false">
                <Preference android:key="hidden" android:title="@string/hidden" />
            </PreferenceCategory>
            <PreferenceCategory android:title="@string/old_heading" />
            <Preference android:key="before" android:title="@string/before" />
            <PreferenceCategory android:title="@string/one" app:searchKeywords="@string/alias">
                <PreferenceCategory android:title="@string/heading" />
                <Preference android:key="first" android:title="@string/first" />
            </PreferenceCategory>
            <Preference android:key="second" android:title="@string/second" />
        </PreferenceScreen>''')
        self.assertEqual([("before", "R.string.before", ("R.string.old_heading",), ()),
                          ("first", "R.string.first", ("R.string.one", "R.string.heading"), ("@string/alias",)),
                          ("second", "R.string.second", (), ())], list(search_rows(group)))

    def test_same_preference_cannot_be_restored_as_two_storage_types(self):
        root = self.fixture()
        xml = root / "app/src/main/res/xml/prefs_conflict.xml"
        xml.write_text('<PreferenceScreen xmlns:android="http://schemas.android.com/apk/res/android">'
                       '<SeekBarPreference android:key="pref_key_miuizer_locale" />'
                       '</PreferenceScreen>', encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "pref_key_miuizer_locale"):
            generate(root)

    def test_unrouted_page_fails(self):
        root = self.fixture()
        (root / "app/src/main/res/xml/prefs_orphan.xml").write_text("<PreferenceScreen />", encoding="utf-8")
        self.assertTrue(any("unreachable" in error for error in coverage.audit(root)[0]))

    def test_hidden_groups_never_expose_retired_search_entries(self):
        tree = ET.fromstring('<PreferenceScreen xmlns:android="http://schemas.android.com/apk/res/android" xmlns:app="http://schemas.android.com/apk/res-auto"><PreferenceCategory app:isPreferenceVisible="false"><Preference android:key="hidden" /></PreferenceCategory><Preference android:key="visible" /></PreferenceScreen>')
        self.assertEqual({"visible"}, coverage.visible_keys(tree))

    def test_launcher_selector_saved_default_is_also_protected(self):
        root = self.fixture()
        path = root / "app/src/main/res/xml/prefs_launcher_cat.xml"
        tree = ET.parse(path)
        node = next(n for n in tree.iter() if n.get(coverage.A + "key") == "pref_key_launcher_mods")
        node.set(coverage.A + "defaultValue", "2")
        tree.write(path, encoding="utf-8")
        self.assertTrue(any("prefs_launcher_cat: saved preference contract changed" in error for error in coverage.audit(root)[0]))

    def test_changed_default_and_removed_key_fail_compatibility(self):
        root = self.fixture()
        path = root / "app/src/main/res/xml/prefs_launcher.xml"
        tree = ET.parse(path)
        node = next(n for n in tree.iter() if n.get(coverage.A + "key") == "pref_key_launcher_iconscale")
        node.set(coverage.A + "defaultValue", "100")
        tree.write(path, encoding="utf-8")
        self.assertTrue(any("saved preference contract changed" in error for error in coverage.audit(root)[0]))
        node.attrib.pop(coverage.A + "key")
        tree.write(path, encoding="utf-8")
        self.assertTrue(any("saved preference contract changed" in error for error in coverage.audit(root)[0]))

    def test_missing_dependency_and_duplicate_key_fail(self):
        root = self.fixture()
        path = root / "app/src/main/res/xml/prefs_launcher.xml"
        tree = ET.parse(path)
        node = next(n for n in tree.iter() if n.get(coverage.A + "key") == "pref_key_launcher_iconscale")
        node.set(coverage.A + "dependency", "missing_dependency")
        node.set(coverage.A + "key", "pref_key_launcher_hidetitles")
        tree.write(path, encoding="utf-8")
        errors = coverage.audit(root)[0]
        self.assertTrue(any("depends on missing" in error for error in errors))
        self.assertTrue(any("duplicate preference key" in error for error in errors))

    def test_missing_search_destination_and_category_entry_fail(self):
        root = self.fixture()
        path = root / "app/src/main/java/tv/withaibuild/customiuizer/SettingsPages.kt"
        source = path.read_text(encoding="utf-8")
        source = source.replace("Page(R.xml.prefs_system_statusbar_clock,", "Page(R.xml.prefs_missing,")
        source = source.replace('"pref_key_system_visualizer_cat"', '"missing_entry"')
        path.write_text(source, encoding="utf-8")
        errors = coverage.audit(root)[0]
        self.assertTrue(any("unreachable" in error for error in errors))
        self.assertTrue(any("missing_entry is missing" in error for error in errors))

    def test_presentation_changes_do_not_change_stored_value_contract(self):
        root = ET.fromstring('<PreferenceScreen xmlns:android="http://schemas.android.com/apk/res/android"><CheckBox android:key="k" android:title="old" android:defaultValue="false" /></PreferenceScreen>')
        old = coverage.value_contract(root)
        root[0].set(coverage.A + "title", "new")
        root[0].set(coverage.A + "order", "20")
        self.assertEqual(old, coverage.value_contract(root))


if __name__ == "__main__":
    unittest.main()
