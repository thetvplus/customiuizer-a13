package tv.withaibuild.customiuizer

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.BLUETOOTH_CONNECT
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_DENIED
import android.location.LocationManager
import android.net.wifi.ScanResult
import android.net.wifi.SupplicantState
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.SystemClock
import androidx.arch.core.executor.ArchTaskExecutor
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
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBluetoothAdapter
import org.robolectric.shadows.ShadowBluetoothDevice
import tv.withaibuild.customiuizer.mods.GlobalActions
import tv.withaibuild.customiuizer.settings.networkSelectionRows
import tv.withaibuild.customiuizer.subs.BTList
import tv.withaibuild.customiuizer.subs.System_NoScreenLock
import tv.withaibuild.customiuizer.subs.WiFiList
import tv.withaibuild.customiuizer.utils.AppHelper
import tv.withaibuild.customiuizer.utils.Helpers
import tv.withaibuild.customiuizer.utils.PrefPair
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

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
            val title = activity.getString(if (key == wifi) R.string.system_noscreenlock_wifi_title else R.string.system_noscreenlock_bt_title)
            compose.onNodeWithTag("search.expand").performClick()
            compose.onNodeWithTag("home.search").performTextInput(if (key == wifi) "Trusted Wi-Fi" else "Trusted Bluetooth")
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
            fun update() = sendDevices(app, device)
            open(activity, bluetooth, setOf(other))
            update()
            awaitRow(first)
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

    @Implements(BluetoothAdapter::class)
    class ObservedAdapter : ShadowBluetoothAdapter() {
        @Volatile var onMain = false
        @Volatile var reads = 0
        @Implementation override fun getBondedDevices(): Set<BluetoothDevice> {
            if (ArchTaskExecutor.getInstance().isMainThread) onMain = true
            reads++
            return super.getBondedDevices().orEmpty()
        }
    }

    @Implements(BluetoothDevice::class)
    class ObservedDevice : ShadowBluetoothDevice() {
        @Volatile var onMain = false
        @Volatile var names = 0
        val entered = CountDownLatch(1)
        val finished = CountDownLatch(1)
        var hold: CountDownLatch? = null
        @Implementation override fun getName(): String? {
            names++
            entered.countDown()
            if (ArchTaskExecutor.getInstance().isMainThread) onMain = true
            else hold?.await(5, TimeUnit.SECONDS)
            return super.getName().also { finished.countDown() }
        }
    }

    private fun awaitRow(address: String) = compose.waitUntil(5_000) {
        compose.onAllNodesWithTag("network.available:$address").fetchSemanticsNodes().isNotEmpty()
    }

    private fun sendDevices(app: Application, vararg devices: BluetoothDevice) {
        val response = Intent(GlobalActions.EVENT_PREFIX + "CACHEDDEVICESUPDATE")
        response.putExtra("device_list", arrayListOf(*devices))
        app.sendBroadcast(response)
        compose.waitForIdle()
    }

    @Test
    @Config(shadows = [ObservedAdapter::class, ObservedDevice::class])
    fun pairedDevicesAreSelectableBeforeSystemUiRespondsAndSurviveEmptyReplies() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val app = activity.application
            shadowOf(app).grantPermissions(BLUETOOTH_CONNECT, GlobalActions.STATUS_BAR_PERMISSION)
            val adapter = app.getSystemService(BluetoothManager::class.java).adapter
            val radio = Shadow.extract<ObservedAdapter>(adapter)
            radio.setEnabled(true)
            val paired = adapter.getRemoteDevice(first)
            val name = Shadow.extract<ObservedDevice>(paired).apply { setName("Paired headphones") }
            radio.setBondedDevices(setOf(paired))
            val before = requests(app)
            open(activity, bluetooth, emptySet(), search = true)
            awaitRow(first)
            compose.onNodeWithText("Paired headphones").assertIsDisplayed()
            assertEquals(before + 1, requests(app))
            assertFalse(radio.onMain)
            assertFalse(name.onMain)
            val reads = radio.reads
            compose.onNodeWithTag("network.available:$first").performClick()
            compose.onNodeWithTag("network.selected:$first").assertIsDisplayed()
            compose.onNodeWithTag("network.selected:$first").performClick()
            assertEquals(reads, radio.reads)
            val names = name.names
            sendDevices(app, paired, paired, adapter.getRemoteDevice(second))
            awaitRow(second)
            assertEquals(names + 1, name.names)
            compose.onAllNodesWithTag("network.available:$first").assertCountEquals(1)
            sendDevices(app)
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("network.available:$second").fetchSemanticsNodes().isEmpty()
            }
            compose.onNodeWithTag("network.available:$first").assertIsDisplayed()
            assertFalse(radio.onMain)
            assertFalse(name.onMain)
            assertEquals(before + 1, requests(app))
        }
    }

    @Test
    @Config(shadows = [ObservedDevice::class])
    fun aBondChangeDuringCacheReadKeepsTheReplyAndPausedReadsCannotRepopulateRows() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val app = activity.application
            shadowOf(app).grantPermissions(BLUETOOTH_CONNECT, GlobalActions.STATUS_BAR_PERMISSION)
            val adapter = app.getSystemService(BluetoothManager::class.java).adapter
            shadowOf(adapter).setEnabled(true)
            val cached = adapter.getRemoteDevice(first)
            val paired = adapter.getRemoteDevice(second)
            val release = CountDownLatch(1)
            val pending = Shadow.extract<ObservedDevice>(cached).apply { hold = release }
            open(activity, bluetooth, emptySet())
            try {
                sendDevices(app, cached)
                assertTrue(pending.entered.await(3, TimeUnit.SECONDS))
                assertFalse(pending.onMain)
                shadowOf(adapter).setBondedDevices(setOf(paired))
                app.sendBroadcast(Intent(BluetoothDevice.ACTION_BOND_STATE_CHANGED))
                compose.waitForIdle()
            } finally {
                release.countDown()
            }
            awaitRow(first)
            awaitRow(second)
            val old = adapter.getRemoteDevice("AA:BB:CC:DD:EE:03")
            val finish = CountDownLatch(1)
            val late = Shadow.extract<ObservedDevice>(old).apply { hold = finish }
            try {
                sendDevices(app, old)
                assertTrue(late.entered.await(3, TimeUnit.SECONDS))
                controller.pause()
            } finally {
                finish.countDown()
            }
            assertTrue(late.finished.await(3, TimeUnit.SECONDS))
            controller.resume().visible()
            awaitRow(second)
            compose.onNodeWithTag("network.available:" + old.address).assertDoesNotExist()
        }
    }

    @Test
    @Config(shadows = [ObservedDevice::class])
    fun permissionRevokedDuringNameReadKeepsOnlySavedRows() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val app = activity.application
            shadowOf(app).grantPermissions(BLUETOOTH_CONNECT, GlobalActions.STATUS_BAR_PERMISSION)
            val adapter = app.getSystemService(BluetoothManager::class.java).adapter
            shadowOf(adapter).setEnabled(true)
            val device = adapter.getRemoteDevice(first)
            val release = CountDownLatch(1)
            val pending = Shadow.extract<ObservedDevice>(device).apply { hold = release }
            open(activity, bluetooth, setOf(other))
            try {
                sendDevices(app, device)
                assertTrue(pending.entered.await(3, TimeUnit.SECONDS))
                shadowOf(app).denyPermissions(BLUETOOTH_CONNECT)
            } finally {
                release.countDown()
            }
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(app.getString(R.string.permission_bluetooth)).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("network.available:$first").assertDoesNotExist()
            compose.onNodeWithTag("network.loading").assertDoesNotExist()
            compose.onNodeWithTag("network.selected:$second").performClick()
            compose.runOnIdle { assertFalse(AppHelper.getSharedPrefs(activity).contains(bluetooth)) }
        }
    }
}
