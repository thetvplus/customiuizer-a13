package tv.withaibuild.customiuizer

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.app.Application
import android.graphics.Insets
import android.view.View
import android.view.WindowInsets
import android.content.pm.PackageManager.PERMISSION_GRANTED
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.preference.Preference
import androidx.preference.PreferenceManager
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tv.withaibuild.customiuizer.settings.searchIndex
import tv.withaibuild.customiuizer.subs.CategorySelector
import tv.withaibuild.customiuizer.subs.System_AutoBrightness
import tv.withaibuild.customiuizer.subs.System_ScreenshotConfig
import tv.withaibuild.customiuizer.subs.System_NoScreenLock
import tv.withaibuild.customiuizer.subs.WiFiList
import tv.withaibuild.customiuizer.utils.AppHelper
import tv.withaibuild.customiuizer.utils.Helpers
import tv.withaibuild.customiuizer.utils.matching
import tv.withaibuild.customiuizer.utils.searchTerms

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w411dp-h891dp")
class SettingsNavigationTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test @Config(qualifiers = "ar-ldrtl-w411dp-h891dp")
    fun arabicSearchOpensDuoWithoutOverwritingTheCustomBatteryStyle() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            assertEquals(android.view.View.LAYOUT_DIRECTION_RTL, activity.resources.configuration.layoutDirection)
            val key = "pref_key_system_statusbar_duo"
            val custom = "pref_key_system_statusbar_batterystyle"
            val prefs = AppHelper.getSharedPrefs(activity)
            prefs.edit().putBoolean(custom, true).putBoolean(key, false).apply()
            compose.onNodeWithTag("search.expand").performClick()
            compose.onNodeWithTag("home.search").performTextInput("ثلاثة في واحد")
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Duo").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Duo").performClick()
            compose.onNodeWithTag(custom).assertIsOn()
            compose.onNodeWithTag(key).performClick()
            compose.onNodeWithTag("${key}_percent").assertIsOn()
            compose.onNodeWithTag(key).performClick()
            compose.onNodeWithTag(custom).assertIsEnabled().assertIsOn()
            assertTrue(prefs.getBoolean(custom, false))
        }
    }

    @Test fun donationCodeOpensLocallyAndCanBeDismissed() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            compose.onNodeWithTag("menu.expand").performClick()
            compose.onNodeWithText(activity.getString(R.string.app_about)).performClick()
            compose.onNodeWithText(activity.getString(R.string.about_version, BuildConfig.VERSION_NAME)).assertExists()
            compose.onNodeWithTag("pref_key_miuizer_locale").assertDoesNotExist()
            compose.onNodeWithTag("about_releases").assertDoesNotExist()
            compose.onNodeWithTag("about_donate").performScrollTo().performClick()
            val label = activity.getString(R.string.about_donate_title)
            compose.onNodeWithContentDescription(label).assertIsDisplayed()
            compose.onNodeWithText(activity.getString(android.R.string.ok)).performClick()
            compose.onNodeWithContentDescription(label).assertDoesNotExist()
            compose.onNodeWithTag("about_support").assertExists()
        }
    }

    @Test fun searchOpensTheExactRowAndReturnsToTheDirectory() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            compose.onNodeWithTag("search.expand").performClick()
            compose.onNodeWithTag("home.search").performTextInput("screen rotations")
            val title = activity.getString(R.string.system_allrotations_title)
            compose.waitUntil(5_000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(title).performClick()
            compose.onNodeWithTag("pref_key_system_allrotations2").assertIsDisplayed()
            compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithTag("pref_key_system").assertIsDisplayed()
        }
    }

    @Test fun backClosesSearchWithoutLeavingTheHomeScreen() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            compose.onNodeWithTag("search.expand").performClick()
            compose.onNodeWithTag("home.search").assertIsDisplayed()
            compose.runOnIdle { controller.get().onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithTag("search.expand").assertIsDisplayed()
            compose.onNodeWithTag("home.search").assertDoesNotExist()
        }
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun volumeSearchFindsBothStylesAndChangingStyleKeepsTheOtherOptions() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val key = "pref_key_system_volume_ios"
            val style = key + "_style"
            val prefs = AppHelper.getSharedPrefs(activity)
            val index = searchIndex(activity::getString)
            for (term in listOf("iOS 12", "iOS18", "Central HUD", "Side bar")) {
                assertTrue(term, index.matching(searchTerms(term)).any { it.key == style })
            }
            compose.onNodeWithTag("search.expand").performClick()
            compose.onNodeWithTag("home.search").performTextInput("iOS12")
            val title = activity.getString(R.string.ios_volume_style_title)
            compose.waitUntil(5_000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(title).performClick()
            compose.onNodeWithTag(style).assertIsDisplayed().assertIsNotEnabled()
            compose.onNodeWithTag(key).performClick()
            val compact = compose.onNodeWithTag(key + "_compact")
            val offset = compose.onNodeWithTag(key + "_classic_offset")
            compact.performClick()
            offset.assertDoesNotExist()
            compose.onNodeWithTag(style).performClick()
            compose.onNodeWithText(activity.getString(R.string.ios_volume_classic)).performClick()
            compact.assertDoesNotExist()
            offset.assertIsEnabled()
            assertEquals("2", prefs.getString(style, ""))
            compose.onNodeWithTag(style).performClick()
            compose.onNodeWithText(activity.getString(R.string.ios_volume_side)).performClick()
            offset.assertDoesNotExist()
            compact.assertIsOn()
        }
    }

    @Test fun screenshotControlsFollowTheSelectedFormatAndFolder() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            compose.runOnIdle {
                val home = activity.supportFragmentManager.findFragmentById(R.id.fragment_container) as MainFragment
                home.openSubFragment(System_ScreenshotConfig(), null, Helpers.SettingsType.Preference,
                    Helpers.ActionBarType.HomeUp, R.string.system_screenshot_title, R.xml.prefs_system_screenshot)
            }
            val quality = compose.onNodeWithTag("pref_key_system_screenshot_quality")
            val format = compose.onNodeWithTag("pref_key_system_screenshot_format")
            val directory = compose.onNodeWithTag("pref_key_system_screenshot_mypath")
            quality.assertIsNotEnabled()
            compose.onNodeWithTag("pref_key_system_screenshot").performClick()
            quality.assertIsEnabled()
            format.performClick()
            compose.onNodeWithText("PNG").performClick()
            quality.assertIsNotEnabled()
            format.performClick()
            compose.onNodeWithText("WEBP").performClick()
            quality.assertIsEnabled()
            directory.assertIsNotEnabled()
            compose.onNodeWithTag("pref_key_system_screenshot_path").performClick()
            compose.onNode(hasText(activity.getString(R.string.array_path)) and isSelectable()).performClick()
            directory.assertIsEnabled()
        }
    }

    @Test fun brightnessEditorRespectsDependenciesAndCommitsOnlyValidValues() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val prefs = AppHelper.getSharedPrefs(activity)
            val previous = AppHelper.appPrefs
            val key = "pref_key_system_autobrightness_min"
            AppHelper.appPrefs = prefs
            try {
                compose.runOnIdle {
                    val home = activity.supportFragmentManager.findFragmentById(R.id.fragment_container) as MainFragment
                    home.openSubFragment(System_AutoBrightness(), null, Helpers.SettingsType.Preference,
                        Helpers.ActionBarType.HomeUp, R.string.system_autobrightness_title, R.xml.prefs_system_autobrightness)
                }
                compose.onNodeWithTag(key).assertIsNotEnabled()
                compose.onNodeWithTag("pref_key_system_autobrightness").performClick()
                compose.onNodeWithTag("pref_key_system_autobrightness_limitmin").performClick()
                compose.onNodeWithTag(key).assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
                val input = compose.onNodeWithTag("setting.input")
                val ok = compose.onNodeWithText(activity.getString(android.R.string.ok))
                input.performTextReplacement("99")
                ok.performClick()
                input.assertIsDisplayed()
                assertEquals(25, prefs.getInt(key, 25))
                input.performTextReplacement("82")
                ok.performClick()
                input.assertDoesNotExist()
                assertEquals(82, prefs.getInt(key, -1))
                assertEquals(83, prefs.getInt("pref_key_system_autobrightness_max", -1))
            } finally {
                AppHelper.appPrefs = previous
            }
        }
    }

    @Test fun trustedWifiOpensAfterLocationPermissionIsGranted() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val prefs = AppHelper.getSharedPrefs(activity)
            val key = "pref_key_system_noscreenlock"
            prefs.edit().putBoolean("${key}_act", true).putString(key, "3").apply()
            val application = shadowOf(activity.application)
            application.denyPermissions(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)
            compose.runOnIdle {
                val home = activity.supportFragmentManager.findFragmentById(R.id.fragment_container) as MainFragment
                home.openSubFragment(System_NoScreenLock(), null, Helpers.SettingsType.Preference,
                    Helpers.ActionBarType.HomeUp, "Trust", R.xml.prefs_system_noscreenlock)
            }
            compose.onNodeWithTag("settings.list").performScrollToNode(hasTestTag("${key}_wifi"))
            compose.onNodeWithTag("${key}_wifi").assertIsEnabled().performClick()
            compose.runOnIdle {
                val request = requireNotNull(shadowOf(activity).lastRequestedPermission)
                assertEquals(setOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION), request.requestedPermissions.toSet())
                application.grantPermissions(*request.requestedPermissions)
                activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions,
                    intArrayOf(PERMISSION_GRANTED, PERMISSION_GRANTED))
            }
            compose.runOnIdle {
                assertTrue(activity.supportFragmentManager.findFragmentById(R.id.fragment_container) is WiFiList)
            }
        }
    }

    @Test fun onlyHomeOffersTheRestartMenu() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val menu = compose.onNodeWithTag("menu.expand")
            menu.performClick()
            val restart = compose.onNodeWithText(activity.getString(R.string.restart_components))
            restart.performClick()
            for (label in listOf(R.string.restart_launcher, R.string.restart_systemui, R.string.restart_securitycenter, R.string.soft_reboot)) {
                compose.onNodeWithText(activity.getString(label)).assertIsDisplayed()
            }
            restart.performClick()
            compose.onNodeWithText(activity.getString(R.string.app_about)).performClick()
            menu.assertDoesNotExist()
            compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithTag("pref_key_launcher").performClick()
            menu.assertDoesNotExist()
            compose.onNodeWithTag("pref_key_launcher_cat_gestures").performClick()
            menu.assertDoesNotExist()
        }
    }

    @Test fun hostFitsBarsAndCutoutOnceAcrossPagesAndRotation() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val host = activity.findViewById<View>(R.id.fragment_container)
            fun dispatch(bars: Insets, cutout: Insets, expected: Insets) {
                val insets = WindowInsets.Builder()
                    .setInsets(WindowInsets.Type.systemBars(), bars)
                    .setInsets(WindowInsets.Type.displayCutout(), cutout)
                    .build()
                host.dispatchApplyWindowInsets(insets)
                assertEquals(expected, Insets.of(host.paddingLeft, host.paddingTop, host.paddingRight, host.paddingBottom))
            }
            val portrait = Insets.of(0, 78, 0, 30)
            compose.runOnIdle {
                dispatch(Insets.of(0, 62, 0, 30), Insets.of(0, 78, 0, 0), portrait)
                dispatch(portrait, Insets.NONE, portrait)
            }
            compose.onNodeWithTag("pref_key_system").performClick()
            compose.onNodeWithTag("menu.expand").assertDoesNotExist()
            compose.runOnIdle {
                dispatch(Insets.of(0, 0, 40, 0), Insets.of(84, 0, 0, 0), Insets.of(84, 0, 40, 0))
                dispatch(Insets.NONE, Insets.NONE, Insets.NONE)
            }
        }
    }

    @Test fun homeLanguageChoiceWaitsForConfirmationAndCancelPreservesTheSetting() {
        val localeKey = "pref_key_miuizer_locale"
        val prefs = AppHelper.getSharedPrefs(org.robolectric.RuntimeEnvironment.getApplication())
        prefs.edit().putString(localeKey, "en").apply()
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            compose.onNodeWithText(activity.getString(R.string.settings)).assertIsDisplayed()
            compose.onNodeWithTag(localeKey).performClick()
            compose.onNodeWithText("繁體中文（台灣）").performClick()
            compose.onNodeWithText("Save and exit").assertIsDisplayed()
            compose.onNodeWithText(activity.getString(android.R.string.cancel)).performClick()
            assertEquals("en", prefs.getString(localeKey, null))
            assertFalse(activity.isFinishing)
        }
    }

    @Test fun clockFormatRetainsTwoLinesAndClearsTheStoredOverride() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val fm = activity.supportFragmentManager
            val page = tv.withaibuild.customiuizer.subs.System()
            val args = android.os.Bundle().apply {
                putBoolean("isStandalone", true)
                putString("sub", "pref_key_system_statusbar_clocktweak_cat")
            }
            (fm.findFragmentById(R.id.fragment_container) as MainFragment).openSubFragment(page, args,
                Helpers.SettingsType.Preference, Helpers.ActionBarType.HomeUp, "Clock", R.xml.prefs_system_statusbar_clock)
            fm.executePendingTransactions()
            val key = "pref_key_system_statusbar_clock_customformat"
            val pref = requireNotNull(page.findPreference<androidx.preference.EditTextPreference>(key))
            val prefs = AppHelper.getSharedPrefs(activity)
            pref.callChangeListener("HH:mm\nEEE\nignored")
            assertEquals("HH:mm\nEEE", prefs.getString(key, null))
            pref.callChangeListener("")
            assertFalse(prefs.contains(key))
        }
    }

    @Test fun localizedOptionLabelsLeadToTheSettingAndKeepItsAliases() {
        val activity = org.robolectric.RuntimeEnvironment.getApplication()
        fun check(locale: String, target: String, vararg terms: String) {
            val config = android.content.res.Configuration(activity.resources.configuration)
            config.setLocale(java.util.Locale.forLanguageTag(locale))
            val index = searchIndex(activity.createConfigurationContext(config)::getString)
            for (query in terms) assertEquals(query, target, index.matching(searchTerms(query)).single().key)
        }
        check("zh-CN", "pref_key_system_volume_ios_style", "中央音量框", "侧边音量条")
        check("zh-CN", "pref_key_launcher_mods", "启动器", "POCO")
        check("zh-CN", "pref_key_system_recents_ios18_deck_size_auto", "Deck 自动")
        check("ar", "pref_key_system_volume_ios_style", "لوحة الصَّوت في الوسط", "iOS ١٢", "iOS۱۸")
    }

    @Test fun everySearchTargetIsPresentInTheDestinationScreen() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val index = searchIndex(activity::getString)
            assertEquals(4, index.matching(searchTerms(Helpers.NEW_MODS_SEARCH_QUERY)).size)
            val duo = index.matching(searchTerms("Duo headset Bluetooth"))
            assertEquals(listOf("pref_key_system_statusbar_duo_btbattery"), duo.map { it.key })
            val keyboards = index.matching(searchTerms("Gboard")).map { it.key }
            assertTrue("pref_key_controls_hide_ime_dismiss_button" in keyboards)
            assertFalse("pref_key_controls_nonavbar" in keyboards)
            val destinations = index.groupBy { mod ->
                val page = requireNotNull(SettingsPages.category(mod.category))
                when {
                    mod.pageResId != 0 -> mod.pageResId
                    page.directory != 0 && mod.sub == null -> page.directory
                    else -> page.xml
                }
            }
            val manager = PreferenceManager(activity).apply { sharedPreferencesName = AppHelper.prefsName }
            for ((xml, entries) in destinations) {
                val screen = manager.inflateFromResource(activity, xml, null)
                for (row in entries) {
                    assertNotNull(row.key, screen.findPreference<Preference>(row.key))
                    assertTrue(row.key, row.title.isNotBlank() && row.breadcrumbs.isNotBlank())
                    if (row.pageResId == 0 && row.sub != null) {
                        val group = requireNotNull(screen.findPreference<androidx.preference.PreferenceGroup>(row.sub))
                        assertNotNull(row.key, group.findPreference<Preference>(row.key))
                    }
                }
            }
        }
    }

    @Test fun homeAndCategoryClicksCreateComposePagesAndBackRestoresHome() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val fm = activity.supportFragmentManager
            fun current(): PreferenceFragmentBase {
                fm.executePendingTransactions()
                val fragment = fm.findFragmentById(R.id.fragment_container) as PreferenceFragmentBase
                assertTrue(fragment.requireView() is ComposeView)
                return fragment
            }
            val home = current() as MainFragment
            home.findPreference<Preference>("pref_key_system")!!.performClick()
            val directory = current() as CategorySelector
            directory.findPreference<Preference>("pref_key_system_cat_screen")!!.performClick()
            val page = current()
            assertNotNull(page.findPreference<Preference>("pref_key_system_allrotations2"))
            assertNull(page.findPreference<Preference>("pref_key_system_cat_statusbar"))
            fm.popBackStackImmediate()
            fm.popBackStackImmediate()
            assertSame(home, current())
        }
    }
}
