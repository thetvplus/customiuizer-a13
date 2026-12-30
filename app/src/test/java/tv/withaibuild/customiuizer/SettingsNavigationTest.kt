package tv.withaibuild.customiuizer

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import androidx.core.net.toUri
import android.graphics.Insets
import android.location.LocationManager
import android.net.wifi.SupplicantState
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Bundle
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
import org.robolectric.shadow.api.Shadow
import tv.withaibuild.customiuizer.prefs.ListPreferenceEx
import tv.withaibuild.customiuizer.settings.searchIndex
import tv.withaibuild.customiuizer.subs.ActivitySelector
import tv.withaibuild.customiuizer.subs.AppSelector
import tv.withaibuild.customiuizer.subs.CategorySelector
import tv.withaibuild.customiuizer.subs.MultiAction
import tv.withaibuild.customiuizer.subs.ShortcutSelectionResult
import tv.withaibuild.customiuizer.utils.AppData
import tv.withaibuild.customiuizer.subs.System_AutoBrightness
import tv.withaibuild.customiuizer.subs.System_ScreenshotConfig
import tv.withaibuild.customiuizer.subs.System_NoScreenLock
import tv.withaibuild.customiuizer.subs.WiFiList
import tv.withaibuild.customiuizer.utils.AppHelper
import tv.withaibuild.customiuizer.utils.AppLocaleController
import tv.withaibuild.customiuizer.utils.BackupFormatV2
import tv.withaibuild.customiuizer.utils.Helpers
import tv.withaibuild.customiuizer.utils.VpnAutoSwitchSettings
import tv.withaibuild.customiuizer.utils.matching
import tv.withaibuild.customiuizer.utils.searchTerms
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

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

    @Test fun vpnConfigurationShowsTheTriggerLimitInEveryAppLanguage() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        for (tag in AppLocaleController.buildLocaleDisplayData(app).second) {
            if (tag == "auto") continue
            val config = android.content.res.Configuration(app.resources.configuration)
            config.setLocale(java.util.Locale.forLanguageTag(tag))
            val localized = app.createConfigurationContext(config)
            val limit = VpnAutoSwitchSettings.MAX_APPS
            val message = localized.getString(R.string.system_vpnauto_configure, limit)
            val number = String.format(localized.resources.configuration.locales[0], "%d", limit)
            assertTrue("$tag - $message", message.contains(number))
        }
    }

    @Test @Config(qualifiers = "ar-ldrtl-w411dp-h891dp")
    fun arabicVpnSearchAllowsManualWifiEntryWithoutLocation() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val key = VpnAutoSwitchSettings.STORAGE
            shadowOf(activity.application).denyPermissions(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)
            assertEquals(View.LAYOUT_DIRECTION_RTL, activity.resources.configuration.layoutDirection)
            compose.onNodeWithTag("search.expand").performClick()
            compose.onNodeWithTag("home.search").performTextInput("VPN BSSID")
            val title = activity.getString(R.string.system_vpnauto_add_wifi)
            compose.waitUntil(5_000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(title).performClick()
            compose.onNodeWithTag(key + "add").assertIsDisplayed().performClick()
            compose.onNodeWithTag("vpn.ssid").performTextInput("منزل 5G")
            compose.onNodeWithTag("vpn.bssid").performTextInput("AA:BB:CC:DD:EE:FF")
            compose.onNodeWithTag("vpn.bssid").performImeAction()
            compose.runOnIdle {
                val saved = AppHelper.getSharedPrefs(activity).getStringSet(key + "exclude_networks", null)
                assertEquals(setOf("aa:bb:cc:dd:ee:ff|منزل 5G"), saved)
                assertNull(shadowOf(activity).lastRequestedPermission)
            }
        }
    }

    @Test fun vpnNetworkTypesAreEditableWithoutRequestingLocation() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val prefs = AppHelper.getSharedPrefs(activity)
            val key = "pref_key_system_vpnauto_"
            shadowOf(activity.application).denyPermissions(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)
            fun click(tag: String) {
                compose.onNodeWithTag("settings.list").performScrollToNode(hasTestTag(tag))
                compose.onNodeWithTag(tag).performClick()
            }
            compose.onNodeWithTag("pref_key_system").performClick()
            click("pref_key_system_cat_other")
            click(key + "cat")
            click(key + "network_mode")
            compose.onNodeWithText(activity.getString(R.string.system_vpnauto_network_include)).performClick()
            click(key + "exclude_mobile")
            click(key + "exclude_wifi")
            compose.onNodeWithTag("settings.list").performScrollToNode(hasTestTag(key + "add"))
            compose.onNodeWithTag(key + "add").assertIsNotEnabled()
            click(key + "exclude_wifi")
            compose.runOnIdle {
                assertEquals("include", prefs.getString(key + "network_mode", null))
                assertTrue(prefs.getBoolean(key + "exclude_mobile", false))
                assertFalse(prefs.getBoolean(key + "exclude_wifi", true))
                assertNull(shadowOf(activity).lastRequestedPermission)
            }
            compose.onNodeWithTag("settings.list").performScrollToNode(hasTestTag(key + "current"))
            compose.onNodeWithTag(key + "current")
                .assertTextContains(activity.getString(R.string.system_vpnauto_current_summary))
                .performClick()
            compose.runOnIdle {
                val request = requireNotNull(shadowOf(activity).lastRequestedPermission)
                assertEquals(setOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION), request.requestedPermissions.toSet())
            }
        }
    }

    @Test fun vpnProfileRefreshDropsStaleChoicesButKeepsTheSavedTarget() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val prefs = AppHelper.getSharedPrefs(activity)
            val key = VpnAutoSwitchSettings.STORAGE
            prefs.edit().putBoolean(key + "enabled", true).putString(key + "kind", "system")
                .putString(key + "profile", "saved-id").apply()
            fun profiles(keys: ArrayList<String>, names: ArrayList<String>) = Bundle().apply {
                putString("status", "READY")
                putSerializable("keys", keys)
                putSerializable("names", names)
            }
            val available = profiles(arrayListOf("saved-id", "other-id"), arrayListOf("Saved profile", "Other profile"))
            var reply: Bundle? = available
            var delayReply = false
            var staleDisabled = false
            var pending: BroadcastReceiver.PendingResult? = null
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (!intent.getBooleanExtra("profiles", false)) return
                    if (staleDisabled) {
                        staleDisabled = false
                        setResult(-1, null, Bundle().apply { putString("status", "DISABLED") })
                        return
                    }
                    reply?.let { setResult(-1, null, it) }
                    if (delayReply) pending = goAsync()
                }
            }
            val app = activity.application
            app.registerReceiver(receiver, IntentFilter(VpnAutoSwitchSettings.OPTIONS), Context.RECEIVER_NOT_EXPORTED)
            try {
                compose.runOnIdle {
                    val home = activity.supportFragmentManager.findFragmentById(R.id.fragment_container) as MainFragment
                    val page = SettingsPages.details.single { it.entry == key + "cat" }
                    home.openSubFragment(page.create(), null, Helpers.SettingsType.Preference,
                        Helpers.ActionBarType.HomeUp, R.string.system_vpnauto_title, page.xml)
                }
                val profile = compose.onNodeWithTag(key + "profile")
                val status = compose.onNodeWithTag(key + "status")
                profile.assertIsEnabled().assertTextContains("Saved profile")
                reply = Bundle().apply { putString("status", "CONFIGURE") }
                status.performClick()
                status.assertTextContains(activity.getString(R.string.system_vpnauto_configure, VpnAutoSwitchSettings.MAX_APPS))
                reply = null
                status.performClick()
                profile.assertIsNotEnabled().assertTextContains(activity.getString(R.string.system_vpnauto_unavailable))
                compose.onNodeWithText("Saved profile").assertDoesNotExist()
                compose.onNodeWithText("saved-id").assertDoesNotExist()
                reply = Bundle().apply { putString("status", "UNAVAILABLE") }
                status.performClick()
                profile.assertIsNotEnabled().assertTextContains(activity.getString(R.string.system_vpnauto_unavailable))
                reply = profiles(arrayListOf("saved-id"), arrayListOf())
                status.performClick()
                profile.assertIsNotEnabled()
                val excess = (0..VpnAutoSwitchSettings.MAX_PROFILES).mapTo(ArrayList()) { "profile-$it" }
                reply = profiles(excess, excess)
                status.performClick()
                profile.assertIsNotEnabled()
                reply = profiles(arrayListOf(), arrayListOf())
                status.performClick()
                profile.assertIsNotEnabled().assertTextContains(activity.getString(R.string.system_vpnauto_no_profiles))
                reply = available
                status.performClick()
                profile.assertIsEnabled().assertTextContains("Saved profile")
                delayReply = true
                status.performClick()
                profile.assertIsNotEnabled().assertTextContains(activity.getString(R.string.system_vpnauto_loading))
                shadowOf(app.mainLooper).idleFor(java.time.Duration.ofSeconds(5))
                profile.assertIsNotEnabled().assertTextContains(activity.getString(R.string.system_vpnauto_unavailable))
                requireNotNull(pending).finish()
                delayReply = false
                profile.assertIsNotEnabled()
                status.performClick()
                profile.assertIsEnabled().assertTextContains("Saved profile")
                val enabled = compose.onNodeWithTag(key + "enabled")
                enabled.performClick()
                profile.assertIsNotEnabled()
                staleDisabled = true
                enabled.performClick()
                compose.waitForIdle()
                shadowOf(app.mainLooper).idleFor(java.time.Duration.ofSeconds(1))
                profile.assertIsEnabled().assertTextContains("Saved profile")
                assertEquals("saved-id", prefs.getString(key + "profile", null))
                assertNull(shadowOf(activity).lastRequestedPermission)
            } finally {
                app.unregisterReceiver(receiver)
            }
        }
    }

    @Test fun vpnProfileSearchKeepsTheChosenSourceUntilTheUserSwitches() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val prefs = AppHelper.getSharedPrefs(activity)
            val key = VpnAutoSwitchSettings.STORAGE
            prefs.edit().putString(key + "kind", "app").putString(key + "client", "com.vpn").apply()
            val title = activity.getString(R.string.system_vpnauto_profile)
            compose.onNodeWithTag("search.expand").performClick()
            compose.onNodeWithTag("home.search").performTextInput("VPN profile")
            compose.waitUntil(5_000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(title).performClick()
            compose.onNodeWithTag(key + "profile").assertDoesNotExist()
            compose.onNodeWithTag(key + "client").assertIsDisplayed()
            assertEquals("app", prefs.getString(key + "kind", null))
            compose.onNodeWithTag(key + "kind").assertIsDisplayed().performClick()
            compose.onNodeWithText(title).performClick()
            compose.onNodeWithTag(key + "profile").assertIsDisplayed().assertIsNotEnabled()
            compose.onNodeWithTag(key + "client").assertDoesNotExist()
            controller.recreate()
            compose.onNodeWithTag(key + "profile").assertIsDisplayed().assertIsNotEnabled()
            assertEquals("system", prefs.getString(key + "kind", null))
            assertEquals("com.vpn", prefs.getString(key + "client", null))
            compose.runOnIdle { controller.get().onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithTag("pref_key_system").assertIsDisplayed()
        }
    }

    @Test fun vpnWifiSearchPreservesDraftAndOnlySavesOnConfirmation() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val prefs = AppHelper.getSharedPrefs(activity)
            val key = "pref_key_system_vpnauto_exclude_networks"
            shadowOf(activity.application).denyPermissions(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)
            compose.onNodeWithTag("search.expand").performClick()
            compose.onNodeWithTag("home.search").performTextInput("VPN BSSID")
            val title = activity.getString(R.string.system_vpnauto_add_wifi)
            compose.waitUntil(5_000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(title).performClick()
            compose.onNodeWithTag("pref_key_system_vpnauto_add").assertIsDisplayed().performClick()
            compose.onNodeWithTag("vpn.ssid").performTextInput("Home|Router")
            compose.onNodeWithTag("vpn.bssid").performTextInput("02:00:00:00:00:00")
            compose.onNodeWithText(activity.getString(android.R.string.ok)).assertIsNotEnabled()
            compose.runOnIdle {
                assertTrue(prefs.getStringSet(key, emptySet()).isNullOrEmpty())
                assertNull(shadowOf(activity).lastRequestedPermission)
            }
            controller.recreate()
            compose.onNodeWithTag("vpn.ssid").assertTextContains("Home|Router")
            compose.onNodeWithTag("vpn.bssid").performTextReplacement("AA:BB:CC:DD:EE:FF")
            compose.onNodeWithTag("vpn.bssid").performImeAction()
            compose.runOnIdle { assertEquals(setOf("aa:bb:cc:dd:ee:ff|Home|Router"), prefs.getStringSet(key, null)) }
            compose.onNodeWithTag("settings.list").performScrollToNode(hasText("Home|Router"))
            compose.onNodeWithText("Home|Router").performClick()
            compose.onNodeWithTag("vpn.bssid").performTextClearance()
            compose.onNodeWithText(activity.getString(android.R.string.ok)).performClick()
            compose.runOnIdle { assertEquals(setOf("|Home|Router"), prefs.getStringSet(key, null)) }
            compose.onNodeWithText("Home|Router").performClick()
            compose.onNodeWithText(activity.getString(R.string.system_vpnauto_delete)).performClick()
            compose.runOnIdle {
                assertTrue(prefs.getStringSet(key, emptySet()).isNullOrEmpty())
                controller.get().onBackPressedDispatcher.onBackPressed()
            }
            compose.onNodeWithTag("pref_key_system").assertIsDisplayed()
        }
    }

    private fun setConnectedWifi(activity: Activity, address: String, name: String = "HomeMesh") {
        val app = activity.application
        shadowOf(app.getSystemService(LocationManager::class.java)).setLocationEnabled(false)
        val manager = app.getSystemService(WifiManager::class.java)
        @Suppress("DEPRECATION")
        manager.setWifiEnabled(true)
        val info = WifiInfo.Builder().setSsid(name.toByteArray()).setBssid(address).build()
        shadowOf(info).setSupplicantState(SupplicantState.COMPLETED)
        shadowOf(manager).setConnectionInfo(info)
    }

    private fun openVpn(activity: MainActivity) {
        val key = VpnAutoSwitchSettings.STORAGE
        compose.runOnIdle {
            val home = activity.supportFragmentManager.findFragmentById(R.id.fragment_container) as MainFragment
            val page = SettingsPages.details.single { it.entry == key + "cat" }
            home.openSubFragment(page.create(), null, Helpers.SettingsType.Preference,
                Helpers.ActionBarType.HomeUp, R.string.system_vpnauto_title, page.xml)
        }
        compose.onNodeWithTag("settings.list").performScrollToNode(hasTestTag(key + "current"))
    }

    private fun awaitWifiEditor() = compose.waitUntil(5_000) {
        compose.onAllNodesWithTag("vpn.ssid").fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    @Config(shadows = [ObservedWifiManager::class])
    fun delayedCurrentWifiCannotReplaceAManualVpnDraft() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val app = activity.application
            val key = VpnAutoSwitchSettings.STORAGE
            shadowOf(app).grantPermissions(ACCESS_FINE_LOCATION)
            setConnectedWifi(activity, "aa:bb:cc:dd:ee:ff")
            val service = Shadow.extract<ObservedWifiManager>(app.getSystemService(WifiManager::class.java))
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            val finished = CountDownLatch(1)
            service.onConnection = {
                entered.countDown()
                if (!service.onMain) release.await(5, TimeUnit.SECONDS)
                finished.countDown()
            }
            openVpn(activity)
            try {
                compose.onNodeWithTag(key + "current").performClick()
                assertTrue(entered.await(3, TimeUnit.SECONDS))
                assertFalse(service.onMain)
                compose.onNodeWithTag(key + "current").performClick()
                compose.onNodeWithTag("settings.list").performScrollToNode(hasTestTag(key + "add"))
                compose.onNodeWithTag(key + "add").performClick()
                compose.onNodeWithTag("vpn.ssid").performTextInput("Office")
            } finally {
                release.countDown()
            }
            assertTrue(finished.await(3, TimeUnit.SECONDS))
            compose.onNodeWithTag("vpn.ssid").assertTextContains("Office")
            compose.onNodeWithText(activity.getString(android.R.string.ok)).performClick()
            compose.runOnIdle {
                assertEquals(setOf("|Office"), AppHelper.getSharedPrefs(app).getStringSet(key + "exclude_networks", null))
                assertEquals(1, service.connections)
                assertEquals(0, service.results)
                assertEquals(0, service.scans)
            }
        }
    }

    @Test
    @Config(shadows = [ObservedWifiManager::class])
    fun currentWifiFallsBackToManualInputAfterRevocationDuringLookup() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val app = activity.application
            val key = VpnAutoSwitchSettings.STORAGE
            shadowOf(app).grantPermissions(ACCESS_FINE_LOCATION)
            setConnectedWifi(activity, "aa:bb:cc:dd:ee:ff")
            val service = Shadow.extract<ObservedWifiManager>(app.getSystemService(WifiManager::class.java))
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            service.onConnection = {
                entered.countDown()
                if (!service.onMain) release.await(5, TimeUnit.SECONDS)
            }
            openVpn(activity)
            try {
                compose.onNodeWithTag(key + "current").performClick()
                assertTrue(entered.await(3, TimeUnit.SECONDS))
                assertFalse(service.onMain)
                shadowOf(app).denyPermissions(ACCESS_FINE_LOCATION)
            } finally {
                release.countDown()
            }
            awaitWifiEditor()
            compose.onNodeWithText(activity.getString(android.R.string.ok)).assertIsNotEnabled()
            compose.onNodeWithTag("vpn.ssid").performTextInput("Cafe")
            compose.onNodeWithTag("vpn.bssid").performImeAction()
            compose.runOnIdle {
                assertEquals(setOf("|Cafe"), AppHelper.getSharedPrefs(app).getStringSet(key + "exclude_networks", null))
                assertNull(shadowOf(activity).lastRequestedPermission)
            }
        }
    }

    @Test
    @Config(shadows = [ObservedWifiManager::class])
    fun leavingVpnSettingsCancelsTheLookupAndServiceFailureAllowsManualInput() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val app = activity.application
            val key = VpnAutoSwitchSettings.STORAGE
            shadowOf(app).grantPermissions(ACCESS_FINE_LOCATION)
            setConnectedWifi(activity, "aa:bb:cc:dd:ee:ff")
            val service = Shadow.extract<ObservedWifiManager>(app.getSystemService(WifiManager::class.java))
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            service.onConnection = {
                entered.countDown()
                if (!service.onMain) release.await(5, TimeUnit.SECONDS)
            }
            openVpn(activity)
            try {
                compose.onNodeWithTag(key + "current").performClick()
                assertTrue(entered.await(3, TimeUnit.SECONDS))
                assertFalse(service.onMain)
                controller.pause()
                service.onConnection = { throw IllegalStateException("Wi-Fi unavailable") }
            } finally {
                release.countDown()
            }
            controller.resume().visible()
            compose.onNodeWithTag(key + "current").performClick()
            awaitWifiEditor()
            compose.onNodeWithText(activity.getString(android.R.string.ok)).assertIsNotEnabled()
            assertEquals(2, service.connections)
            assertFalse(AppHelper.getSharedPrefs(app).contains(key + "exclude_networks"))
        }
    }

    @Test fun addCurrentWifiWithLocationOffDefaultsToTheWholeMesh() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val prefs = AppHelper.getSharedPrefs(activity)
            val key = "pref_key_system_vpnauto_"
            shadowOf(activity.application).grantPermissions(ACCESS_FINE_LOCATION)
            setConnectedWifi(activity, "aa:bb:cc:dd:ee:ff")
            openVpn(activity)
            compose.onNodeWithTag(key + "current").performClick()
            awaitWifiEditor()
            compose.onNodeWithTag("vpn.ssid").assertTextContains("HomeMesh")
            compose.onNodeWithText(activity.getString(android.R.string.ok)).performClick()
            compose.runOnIdle {
                assertEquals(setOf("|HomeMesh"), prefs.getStringSet(key + "exclude_networks", null))
                assertFalse(activity.getSystemService(LocationManager::class.java).isLocationEnabled)
                setConnectedWifi(activity, "02:00:00:00:00:00", WifiManager.UNKNOWN_SSID)
            }
            compose.onNodeWithTag(key + "current").performClick()
            awaitWifiEditor()
            compose.onNodeWithText(activity.getString(android.R.string.ok)).assertIsNotEnabled()
            compose.onNodeWithTag("vpn.ssid").performTextInput("Office")
            compose.onNodeWithText(activity.getString(android.R.string.ok)).performClick()
            compose.runOnIdle {
                assertEquals(setOf("|HomeMesh", "|Office"), prefs.getStringSet(key + "exclude_networks", null))
                assertFalse(activity.getSystemService(LocationManager::class.java).isLocationEnabled)
            }
        }
    }

    @Test fun trustedWifiOpensAfterLocationPermissionIsGranted() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val prefs = AppHelper.getSharedPrefs(activity)
            val key = "pref_key_system_noscreenlock"
            setConnectedWifi(activity, "aa:bb:cc:dd:ee:ff")
            prefs.edit().putBoolean(key + "_act", true).putString(key, "3").apply()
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
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("network.available:aa:bb:cc:dd:ee:ff").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("network.available:aa:bb:cc:dd:ee:ff").assertIsDisplayed()
            compose.onNodeWithTag("network.refresh").performClick()
            compose.onNodeWithTag("network.loading").assertDoesNotExist()
            setConnectedWifi(activity, "02:00:00:00:00:00")
            compose.onNodeWithTag("network.refresh").performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("network.available:aa:bb:cc:dd:ee:ff").fetchSemanticsNodes().isEmpty()
            }
            compose.onNodeWithTag("network.available:aa:bb:cc:dd:ee:ff").assertDoesNotExist()
            compose.onNodeWithTag("network.available:02:00:00:00:00:00").assertDoesNotExist()
        }
    }

    @Test fun resetCancellationPreservesDataAndDocumentRestoreReconcilesAllThreeComponents() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val prefs = AppHelper.getSharedPrefs(activity)
            val before = prefs.all
            val menu = compose.onNodeWithTag("menu.expand")
            menu.performClick()
            compose.onNodeWithText(activity.getString(R.string.reset_settings)).performClick()
            compose.onNodeWithText(activity.getString(R.string.reset_settings_confirm)).assertIsDisplayed()
            compose.onNodeWithText(activity.getString(android.R.string.cancel)).performClick()
            assertEquals(before, prefs.all)
            menu.performClick()
            compose.onNodeWithText(activity.getString(R.string.backup_restore)).performClick()
            compose.onNodeWithText(activity.getString(R.string.backup_restore_choose)).assertIsDisplayed()
            compose.onNodeWithText(activity.getString(R.string.do_restore)).performClick()
            val intent = shadowOf(activity).nextStartedActivityForResult.intent
            assertEquals("android.intent.action.OPEN_DOCUMENT", intent.action)
            assertEquals(before, prefs.all)
            val backup = BackupFormatV2.encode(mapOf(
                "pref_key_miuizer_launchericon" to false,
                "pref_key_system_credentials" to true,
                "pref_key_system_orientationlock" to true,
                AppLocaleController.LOCALE_PREF_KEY to "ar",
            ))
            val file = activity.cacheDir.resolve("test.cui2").also { it.writeBytes(backup) }
            shadowOf(activity).receiveResult(intent, Activity.RESULT_OK, Intent().setData(file.toUri()))
            val done = activity.getString(R.string.restore_ok)
            compose.waitUntil(5_000) { compose.onAllNodesWithText(done).fetchSemanticsNodes().isNotEmpty() }
            assertEquals("ar", AppLocaleController.getUserLocale(prefs))
            assertEquals("", prefs.getString(AppLocaleController.APPLIED_LOCALE_PREF_KEY, null))
            fun state(name: String) = activity.packageManager.getComponentEnabledSetting(
                ComponentName(activity, "tv.withaibuild.customiuizer.$name"))
            assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state("GateWayLauncher"))
            assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, state("CredentialsLauncher"))
            assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, state("qs.AutoRotateService"))
            controller.recreate()
            val home = controller.get().supportFragmentManager.findFragmentById(R.id.fragment_container) as MainFragment
            assertEquals("ar", home.findPreference<ListPreferenceEx>(AppLocaleController.LOCALE_PREF_KEY)?.value)
            compose.onNodeWithText(done).assertIsDisplayed()
        }
    }

    @Test fun confirmedResetRestoresTheLauncherAndStagesTheSystemLanguage() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val prefs = AppHelper.getSharedPrefs(activity)
            prefs.edit().putString(AppLocaleController.LOCALE_PREF_KEY, "ar")
                .putString(AppLocaleController.APPLIED_LOCALE_PREF_KEY, "ar")
                .putBoolean("pref_key_miuizer_launchericon", false).apply()
            val alias = ComponentName(activity, "tv.withaibuild.customiuizer.GateWayLauncher")
            activity.packageManager.setComponentEnabledSetting(alias, PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP)
            compose.onNodeWithTag("menu.expand").performClick()
            compose.onNodeWithText(activity.getString(R.string.reset_settings)).performClick()
            compose.onNodeWithText(activity.getString(android.R.string.ok)).performClick()
            val done = activity.getString(R.string.reset_settings_done)
            compose.waitUntil(5_000) { compose.onAllNodesWithText(done).fetchSemanticsNodes().isNotEmpty() }
            assertEquals("auto", AppLocaleController.getUserLocale(prefs))
            assertEquals("", prefs.getString(AppLocaleController.APPLIED_LOCALE_PREF_KEY, null))
            assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, activity.packageManager.getComponentEnabledSetting(alias))
        }
    }

    @Test fun toggleEditorRestoresHotspotDraftAndKeepsLocationUntilConfirmation() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val prefs = AppHelper.getSharedPrefs(activity)
            val previous = AppHelper.appPrefs
            val key = "pref_key_system_lockscreenshortcuts_right"
            val hotspot = activity.getString(R.string.system_statusbaricons_hotspot_title)
            AppHelper.appPrefs = prefs
            try {
                fun current() = controller.get().supportFragmentManager.findFragmentById(R.id.fragment_container)
                prefs.edit().putInt("${key}_action", 10).putInt("${key}_toggle", 3).apply()
                compose.runOnIdle {
                    val args = Bundle().apply { putString("key", key) }
                    (current() as MainFragment).openSubFragment(MultiAction(), args, Helpers.SettingsType.Edit,
                        Helpers.ActionBarType.Edit, R.string.launcher_gestures_action)
                }
                compose.onNodeWithText(activity.getString(R.string.system_secureqs_location_title)).performClick()
                compose.onNodeWithText(hotspot).performScrollTo().performClick()
                compose.waitForIdle()
                controller.recreate()
                compose.onNodeWithText(hotspot).assertIsDisplayed()
                assertEquals(3, prefs.getInt("${key}_toggle", -1))
                compose.runOnIdle { (current() as MultiAction).confirmEdit() }
                assertEquals(10, prefs.getInt("${key}_toggle", -1))
                assertEquals(hotspot, AppHelper.getActionNameLocal(controller.get(), key)?.second)
            } finally {
                AppHelper.appPrefs = previous
            }
        }
    }

    @Test fun activityPickerSurvivesRecreationAndOnlySavesTheFinalSelection() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val prefs = AppHelper.getSharedPrefs(activity)
            val key = "pref_key_test_action_picker"
            val previous = AppHelper.appPrefs
            AppHelper.appPrefs = prefs
            try {
                fun current() = controller.get().supportFragmentManager.findFragmentById(R.id.fragment_container)
                prefs.edit().putInt("${key}_action", 20).apply()
                val args = Bundle().apply { putString("key", key) }
                compose.runOnIdle {
                    (current() as MainFragment).openSubFragment(MultiAction(), args, Helpers.SettingsType.Edit,
                        Helpers.ActionBarType.Edit, R.string.select_activity)
                }
                val label = activity.getString(R.string.launcher_gestures_activity)
                compose.onAllNodesWithText(label).onLast().performClick()
                val app = activity.packageName
                compose.waitUntil(5_000) { compose.onAllNodesWithText(app).fetchSemanticsNodes().isNotEmpty() }
                compose.onNode(hasText(app) and hasText(activity.getString(R.string.secondary_user))).performClick()
                compose.runOnIdle { assertTrue(current() is ActivitySelector) }
                controller.recreate()
                val picked = AppData("Activity", app, "ExampleActivity", true, false, 999)
                compose.runOnIdle { (current() as ActivitySelector).returnSelection(picked) }
                compose.runOnIdle {
                    assertTrue(current() is MultiAction)
                    assertFalse(prefs.contains("${key}_activity"))
                    (current() as MultiAction).confirmEdit()
                }
                assertEquals(picked.iconKey, prefs.getString("${key}_activity", null))
                assertEquals(999, prefs.getInt("${key}_activity_user", -1))
            } finally {
                AppHelper.appPrefs = previous
            }
        }
    }

    @Test fun cancellingTheAppPickerPreservesTheDraftAndIgnoresLateResults() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val prefs = AppHelper.getSharedPrefs(activity)
            val key = "pref_key_test_app_picker"
            val previous = AppHelper.appPrefs
            AppHelper.appPrefs = prefs
            try {
                val fm = activity.supportFragmentManager
                fun current() = fm.findFragmentById(R.id.fragment_container)
                prefs.edit().putInt("${key}_action", 8).apply()
                val draft = MultiAction()
                val args = Bundle().apply { putString("key", key) }
                val picked = AppData("App", "com.example.app", "Main", true, false, 10)
                val shortcut = ShortcutSelectionResult("com.example.app|Entry", "Shortcut", "intent:#Intent;end")
                compose.runOnIdle {
                    (current() as MainFragment).openSubFragment(draft, args, Helpers.SettingsType.Edit,
                        Helpers.ActionBarType.Edit, R.string.select_app)
                }
                compose.runOnIdle {
                    draft.onAppSelected(0, picked)
                    draft.onShortcutSelected(shortcut, null)
                    draft.onShortcutSelected(ShortcutSelectionResult("other|Broken"), null)
                }
                compose.onAllNodesWithText(activity.getString(R.string.launcher_gestures_launch)).onLast().performClick()
                val picker = compose.runOnIdle { current() as AppSelector }
                compose.runOnIdle { fm.popBackStackImmediate() }
                compose.runOnIdle {
                    picker.returnSelection(picked.copy(user = 0))
                    assertSame(draft, current())
                    assertFalse(prefs.contains("${key}_app"))
                    draft.confirmEdit()
                }
                assertEquals(picked.iconKey, prefs.getString("${key}_app", null))
                assertEquals(10, prefs.getInt("${key}_app_user", -1))
                assertEquals(shortcut.component, prefs.getString("${key}_shortcut", null))
                assertEquals(shortcut.name, prefs.getString("${key}_shortcut_name", null))
                assertEquals(shortcut.intentUri, prefs.getString("${key}_shortcut_intent", null))
            } finally {
                AppHelper.appPrefs = previous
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
        check("zh-CN", "pref_key_system_vpnauto_network_mode", "仅限所选网络", "排除所选网络")
        check("zh-CN", "pref_key_system_vpnauto_add", "VPN BSSID")
        check("zh-CN", "pref_key_launcher_mods", "启动器", "POCO")
        check("zh-CN", "pref_key_system_recents_ios18_deck_size_auto", "Deck 自动")
        check("ar", "pref_key_system_volume_ios_style", "لوحة الصَّوت في الوسط", "iOS ١٢", "iOS۱۸")
    }

    @Test fun everySearchTargetIsPresentInTheDestinationScreen() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val index = searchIndex(activity::getString)
            val newItems = index.matching(searchTerms(Helpers.NEW_MODS_SEARCH_QUERY))
            assertEquals(5, newItems.size)
            assertTrue(newItems.any { it.key == "pref_key_system_vpnauto_cat" })
            val duo = index.matching(searchTerms("Duo headset Bluetooth"))
            assertEquals(listOf("pref_key_system_statusbar_duo_btbattery"), duo.map { it.key })
            val keyboards = index.matching(searchTerms("Gboard")).map { it.key }
            assertTrue("pref_key_controls_hide_ime_dismiss_button" in keyboards)
            assertTrue("pref_key_controls_imebackalticon" in keyboards)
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
