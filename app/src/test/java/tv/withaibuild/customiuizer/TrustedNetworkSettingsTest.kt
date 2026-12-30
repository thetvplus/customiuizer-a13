package tv.withaibuild.customiuizer

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.BLUETOOTH_CONNECT
import android.app.Application
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_DENIED
import android.location.LocationManager
import android.net.wifi.ScanResult
import android.net.wifi.SupplicantState
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.withaibuild.customiuizer.mods.GlobalActions
import tv.withaibuild.customiuizer.settings.networkSelectionRows
import tv.withaibuild.customiuizer.subs.BTList
import tv.withaibuild.customiuizer.subs.System_NoScreenLock
import tv.withaibuild.customiuizer.subs.WiFiList
import tv.withaibuild.customiuizer.utils.AppHelper
import tv.withaibuild.customiuizer.utils.Helpers
import tv.withaibuild.customiuizer.utils.PrefPair

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w411dp-h891dp")
class TrustedNetworkSettingsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val previous = AppHelper.appPrefs

    @Before fun setUp() {
        AppHelper.appPrefs = AppHelper.getSharedPrefs(RuntimeEnvironment.getApplication())
    }

    @After fun tearDown() {
        AppHelper.appPrefs = previous
    }

    private val mode = "pref_key_system_noscreenlock"
    private val wifi = mode + "_wifi"
    private val bluetooth = mode + "_bt"
    private val first = "AA:BB:CC:DD:EE:FF"
    private val second = "AA:BB:CC:DD:EE:01"
    private val other = "$second|Home"
    private val saved = linkedSetOf("$first|Work|Mesh", first.lowercase() + "|Old", "$first|Renamed", other)

    private fun savedDevice() = compose.onNode(
        hasTestTag("network.selected:$first") or hasTestTag("network.selected:" + first.lowercase())
    )

    private fun open(activity: MainActivity, key: String, entries: Set<String> = saved, search: Boolean = false) {
        AppHelper.getSharedPrefs(activity).edit().putBoolean(mode + "_act", true)
            .putString(mode, "3").putStringSet(key, entries).apply()
        if (search) {
            val title = activity.getString(R.string.system_noscreenlock_wifi_title)
            compose.onNodeWithTag("search.expand").performClick()
            compose.onNodeWithTag("home.search").performTextInput("Trusted Wi-Fi")
            compose.waitUntil(5_000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(title).performClick()
        } else {
            compose.runOnIdle {
                val home = activity.supportFragmentManager.findFragmentById(R.id.fragment_container) as MainFragment
                home.openSubFragment(System_NoScreenLock(), null, Helpers.SettingsType.Preference,
                    Helpers.ActionBarType.HomeUp, "Trust", R.xml.prefs_system_noscreenlock)
            }
        }
        compose.onNodeWithTag("settings.list").performScrollToNode(hasTestTag(key))
        compose.onNodeWithTag(key).assertIsEnabled().performClick()
        compose.runOnIdle { activity.supportFragmentManager.executePendingTransactions() }
    }

    private fun connect(app: Application, address: String = first) {
        shadowOf(app.getSystemService(LocationManager::class.java)).setLocationEnabled(false)
        val manager = app.getSystemService(WifiManager::class.java)
        @Suppress("DEPRECATION")
        manager.setWifiEnabled(true)
        val info = WifiInfo.Builder().setSsid("HomeMesh".toByteArray()).setBssid(address).build()
        shadowOf(info).setSupplicantState(SupplicantState.COMPLETED)
        shadowOf(manager).setConnectionInfo(info)
    }

    private fun requests(app: Application) = shadowOf(app).broadcastIntents.count {
        it.action == GlobalActions.ACTION_PREFIX + "FetchCachedDevices"
    }

    @Test fun savedAndDetectedRowsUseTheSameAddressAsTheTrustCheck() {
        val rows = networkSelectionRows(saved, listOf(first.lowercase(), second, second.lowercase()),
            { it }, { "Live" }, { it == first.lowercase() })
        assertEquals(listOf(first, second), rows.map { it.id })
        assertEquals("Work|Mesh", rows.first().name)
        assertTrue(rows.first().current)
        assertTrue(rows.all { it.selected })
        val devices = networkSelectionRows(emptySet(), listOf(first, first.lowercase()),
            { it }, { "Headphones" }, { false })
        assertEquals(first, devices.single().id)
    }

    @Test fun removingOneAddressRevokesAllAliasesWithoutTouchingOtherDevices() {
        val pairs = saved.toMutableSet()
        AppHelper.removeStringPair(pairs, first.lowercase())
        assertFalse(PrefPair.containsFirst(pairs, first))
        assertEquals(setOf(other), pairs)
    }

    @Test fun savedWifiIsRemovableFromSearchWithoutLocationEvenAfterRecreation() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val prefs = AppHelper.getSharedPrefs(activity)
            val app = activity.application
            connect(app)
            shadowOf(app).denyPermissions(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)
            open(activity, wifi, search = true)
            assertNull(shadowOf(activity).lastRequestedPermission)
            assertTrue(activity.supportFragmentManager.findFragmentById(R.id.fragment_container) is WiFiList)
            compose.onNodeWithText(activity.getString(R.string.permission_wifi)).assertIsDisplayed()
            compose.onNodeWithTag("network.refresh").assertDoesNotExist()
            compose.onNodeWithTag("network.loading").assertDoesNotExist()
            compose.onNodeWithTag("network.available:" + first.lowercase()).assertDoesNotExist()
            controller.recreate()
            compose.onNodeWithText(controller.get().getString(R.string.permission_wifi)).performClick()
            val settings = shadowOf(controller.get()).nextStartedActivity
            assertEquals("android.settings.APPLICATION_DETAILS_SETTINGS", settings.action)
            assertEquals("package:" + app.packageName, settings.getData().toString())
            savedDevice().performClick()
            compose.runOnIdle { assertEquals(setOf(other), prefs.getStringSet(wifi, null)) }
            compose.onNodeWithTag("network.selected:$second").performClick()
            compose.runOnIdle {
                assertFalse(prefs.contains(wifi))
                controller.get().onBackPressedDispatcher.onBackPressed()
            }
            compose.onNodeWithTag(wifi).assertIsDisplayed()
            assertNull(shadowOf(controller.get()).lastRequestedPermission)
        }
    }

    @Test fun savedBluetoothRowsDoNotStartDiscoveryOrNeedNearbyDevices() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val app = activity.application
            val prefs = AppHelper.getSharedPrefs(activity)
            shadowOf(app).denyPermissions(BLUETOOTH_CONNECT)
            val before = requests(app)
            open(activity, bluetooth)
            assertNull(shadowOf(activity).lastRequestedPermission)
            assertTrue(activity.supportFragmentManager.findFragmentById(R.id.fragment_container) is BTList)
            compose.onNodeWithText(activity.getString(R.string.permission_bluetooth)).assertIsDisplayed()
            compose.onNodeWithTag("network.loading").assertDoesNotExist()
            savedDevice().performClick()
            compose.runOnIdle { assertEquals(setOf(other), prefs.getStringSet(bluetooth, null)) }
            compose.onNodeWithTag("network.selected:$second").performClick()
            compose.runOnIdle { assertFalse(prefs.contains(bluetooth)) }
            assertEquals(before, requests(app))
        }
    }

    @Test fun nearbyDevicesGrantContinuesAfterRotation() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val app = activity.application
            shadowOf(app).denyPermissions(BLUETOOTH_CONNECT)
            open(activity, bluetooth, emptySet())
            val request = requireNotNull(shadowOf(activity).lastRequestedPermission)
            assertArrayEquals(arrayOf(BLUETOOTH_CONNECT), request.requestedPermissions)
            controller.recreate()
            val restored = controller.get()
            shadowOf(app).grantPermissions(BLUETOOTH_CONNECT)
            assertTrue(restored.activityResultRegistry.dispatchResult(request.requestCode, true))
            restored.supportFragmentManager.executePendingTransactions()
            assertTrue(restored.supportFragmentManager.findFragmentById(R.id.fragment_container) is BTList)
        }
    }

    @Test fun denialWithoutSavedDevicesStaysOnTheParentUntilAccessIsGranted() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val app = activity.application
            shadowOf(app).denyPermissions(BLUETOOTH_CONNECT)
            open(activity, bluetooth, emptySet())
            val request = requireNotNull(shadowOf(activity).lastRequestedPermission)
            assertArrayEquals(arrayOf(BLUETOOTH_CONNECT), request.requestedPermissions)
            compose.runOnIdle {
                activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions,
                    intArrayOf(PERMISSION_DENIED))
            }
            compose.waitForIdle()
            assertTrue(activity.supportFragmentManager.findFragmentById(R.id.fragment_container) is System_NoScreenLock)
            controller.pause()
            shadowOf(app).grantPermissions(BLUETOOTH_CONNECT)
            controller.resume().visible()
            compose.onNodeWithTag(bluetooth).performClick()
            compose.runOnIdle { activity.supportFragmentManager.executePendingTransactions() }
            assertSame(request, shadowOf(activity).lastRequestedPermission)
            assertTrue(activity.supportFragmentManager.findFragmentById(R.id.fragment_container) is BTList)
        }
    }

    @Test fun staleScanRowsCannotAddDevicesOnceAccessIsRevoked() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val app = activity.application
            val prefs = AppHelper.getSharedPrefs(activity)
            shadowOf(app).grantPermissions(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)
            connect(app, "02:00:00:00:00:00")
            shadowOf(app.getSystemService(LocationManager::class.java)).setLocationEnabled(true)
            val wifiService = shadowOf(app.getSystemService(WifiManager::class.java))
            fun result(address: String) = ScanResult().apply {
                BSSID = address
                timestamp = SystemClock.elapsedRealtime() * 1000
            }
            wifiService.setScanResults(listOf(result(first), result(first.lowercase()),
                result("02:00:00:00:00:00"), result("00:00:00:00:00:00")))
            open(activity, wifi, setOf(other))
            compose.onNodeWithTag("network.available:$first").assertIsDisplayed()
            compose.onNodeWithTag("network.available:" + first.lowercase()).assertDoesNotExist()
            compose.onNodeWithTag("network.available:02:00:00:00:00:00").assertDoesNotExist()
            compose.onNodeWithTag("network.available:00:00:00:00:00:00").assertDoesNotExist()
            shadowOf(app).denyPermissions(ACCESS_FINE_LOCATION)
            compose.onNodeWithTag("network.available:$first").performClick()
            compose.onNodeWithTag("network.available:$first").assertDoesNotExist()
            compose.onNodeWithTag("network.refresh").assertDoesNotExist()
            compose.onNodeWithTag("network.selected:$second").assertIsDisplayed()
            assertEquals(setOf(other), prefs.getStringSet(wifi, null))
        }
    }

    @Test fun permissionRevocationDropsCachedNamesAndIgnoresLateBluetoothResults() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val app = activity.application
            shadowOf(app).grantPermissions(BLUETOOTH_CONNECT, GlobalActions.STATUS_BAR_PERMISSION)
            val adapter = app.getSystemService(BluetoothManager::class.java).adapter
            shadowOf(adapter).setEnabled(true)
            val device = adapter.getRemoteDevice(first)
            fun update() {
                val response = Intent(GlobalActions.EVENT_PREFIX + "CACHEDDEVICESUPDATE")
                response.putExtra("device_list", arrayListOf(device))
                app.sendBroadcast(response)
                compose.waitForIdle()
            }
            open(activity, bluetooth, setOf(other))
            update()
            compose.onNodeWithTag("network.available:$first").assertIsDisplayed()
            shadowOf(app).denyPermissions(BLUETOOTH_CONNECT)
            compose.onNodeWithTag("network.available:$first").performClick()
            compose.onNodeWithTag("network.available:$first").assertDoesNotExist()
            update()
            compose.onNodeWithTag("network.available:$first").assertDoesNotExist()
            controller.pause()
            shadowOf(app).grantPermissions(BLUETOOTH_CONNECT)
            controller.resume().visible()
            compose.onNodeWithTag("network.available:$first").assertDoesNotExist()
            compose.onNodeWithTag("network.selected:$second").assertIsDisplayed()
            assertEquals(setOf(other), AppHelper.getSharedPrefs(app).getStringSet(bluetooth, null))
        }
    }

    @Test fun returningFromSettingsRechecksPermissionAndUsesTheLatestSavedSet() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val app = activity.application
            val prefs = AppHelper.getSharedPrefs(activity)
            connect(app)
            shadowOf(app).grantPermissions(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)
            open(activity, wifi)
            savedDevice().assertIsDisplayed()
            compose.onNodeWithTag("network.available:" + first.lowercase()).assertDoesNotExist()
            controller.pause()
            prefs.edit().putStringSet(wifi, setOf(other)).apply()
            controller.resume().visible()
            compose.onNodeWithTag("network.available:" + first.lowercase()).assertIsDisplayed()
            controller.pause()
            shadowOf(app).denyPermissions(ACCESS_FINE_LOCATION)
            controller.resume().visible()
            compose.onNodeWithTag("network.available:" + first.lowercase()).assertDoesNotExist()
            compose.onNodeWithTag("network.refresh").assertDoesNotExist()
            compose.onNodeWithTag("network.selected:$second").assertIsDisplayed()
            assertEquals(setOf(other), prefs.getStringSet(wifi, null))
        }
    }

    @Test fun revokingBluetoothPermissionCancelsWaitingAndDoesNotPollWhilePaused() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val app = activity.application
            shadowOf(app).grantPermissions(BLUETOOTH_CONNECT)
            shadowOf(app.getSystemService(BluetoothManager::class.java).adapter).setEnabled(true)
            val before = requests(app)
            open(activity, bluetooth, setOf(other))
            assertEquals(before + 1, requests(app))
            controller.pause()
            shadowOf(app).denyPermissions(BLUETOOTH_CONNECT)
            controller.resume().visible()
            compose.onNodeWithText(activity.getString(R.string.permission_bluetooth)).assertIsDisplayed()
            compose.onNodeWithTag("network.loading").assertDoesNotExist()
            compose.onNodeWithTag("network.selected:$second").assertIsDisplayed()
            assertEquals(before + 1, requests(app))
        }
    }
}
