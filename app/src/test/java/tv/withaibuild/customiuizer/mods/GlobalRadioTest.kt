package tv.withaibuild.customiuizer.mods

import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowBluetoothAdapter
import org.robolectric.shadows.ShadowNfcAdapter
import org.robolectric.shadows.ShadowSubscriptionManager
import org.robolectric.shadows.ShadowTelephonyManager
import org.robolectric.shadows.ShadowToast
import org.robolectric.shadows.ShadowWifiManager
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.utils.modulePackageContext
import tv.withaibuild.customiuizer.utils.AppHelper
import tv.withaibuild.customiuizer.utils.FakeXposedInterface as Hooks
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.Constructor
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, shadows = [GlobalRadioTest.Wifi::class,
    GlobalRadioTest.Bluetooth::class, GlobalRadioTest.Nfc::class, GlobalRadioTest.Data::class])
class GlobalRadioTest {
    private val app = RuntimeEnvironment.getApplication()
    private val previous = AppHelper.appPrefs
    private val prefs = PrefMap<String, Any>()
    private val key = "system_lockscreenshortcuts_right"

    companion object {
        private lateinit var mainThread: Thread
        private val boundSubscriptions = ConcurrentLinkedQueue<Int>()
        private val dataReasons = ConcurrentLinkedQueue<Int>()
        private val calls = ConcurrentLinkedQueue<String>()
        private val mainCalls = ConcurrentLinkedQueue<String>()
        private var enabled = false
        private var transitioning = false
        private var accepted = false
        private var denied = false
        private var onRead: (() -> Unit)? = null

        private fun record(name: String, enable: Boolean? = null): Boolean {
            val call = "$name:${enable ?: "read"}"
            calls.add(call)
            if (Thread.currentThread() === mainThread) mainCalls.add(call)
            if (denied) throw SecurityException("service unavailable")
            if (enable == null) onRead?.invoke()
            return if (enable == null) enabled else accepted
        }
    }

    @Implements(WifiManager::class)
    class Wifi : ShadowWifiManager() {
        @Implementation override fun getWifiState() = when {
            record("WiFi") -> WifiManager.WIFI_STATE_ENABLED
            transitioning -> WifiManager.WIFI_STATE_DISABLING
            else -> WifiManager.WIFI_STATE_DISABLED
        }
        @Implementation override fun setWifiEnabled(value: Boolean) = record("WiFi", value)
    }

    @Implements(BluetoothAdapter::class)
    class Bluetooth : ShadowBluetoothAdapter() {
        @Implementation override fun getState() = when {
            record("Bluetooth") -> BluetoothAdapter.STATE_ON
            transitioning -> BluetoothAdapter.STATE_TURNING_ON
            else -> BluetoothAdapter.STATE_OFF
        }
        @Implementation override fun enable() = record("Bluetooth", true)
        @Implementation override fun disable() = record("Bluetooth", false)
    }

    @Implements(NfcAdapter::class)
    class Nfc : ShadowNfcAdapter() {
        @Implementation fun getAdapterState() = when {
            record("NFC") -> NfcAdapter.STATE_ON
            transitioning -> NfcAdapter.STATE_TURNING_OFF
            else -> NfcAdapter.STATE_OFF
        }
        @Implementation override fun enable() = record("NFC", true)
        @Implementation override fun disable() = record("NFC", false)
    }

    @Implements(TelephonyManager::class)
    class Data : ShadowTelephonyManager() {
        @RealObject private lateinit var manager: TelephonyManager

        @Implementation override fun createForSubscriptionId(id: Int): TelephonyManager {
            boundSubscriptions.add(id)
            return manager
        }

        @Implementation override fun isDataEnabledForReason(reason: Int): Boolean {
            dataReasons.add(reason)
            return record("MobileData")
        }

        @Implementation override fun setDataEnabledForReason(reason: Int, value: Boolean) {
            dataReasons.add(reason)
            record("MobileData", value)
        }
    }

    @Before fun install() {
        Hooks.reset()
        XposedHelpers.moduleInst = Hooks.create()
        MainModule.mPrefs = prefs
        AppHelper.appPrefs = AppHelper.getSharedPrefs(app)
        modulePackageContext = app
        mainThread = Thread.currentThread()
        enabled = false
        transitioning = false
        accepted = false
        denied = false
        onRead = null
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_NFC, true)
        ShadowNfcAdapter.setNfcHardwareExists(true)
        requireNotNull(NfcAdapter.getDefaultAdapter(app))
        calls.clear()
        mainCalls.clear()
        boundSubscriptions.clear()
        dataReasons.clear()
        ShadowSubscriptionManager.setDefaultDataSubscriptionId(9)
        shadowOf(app).grantPermissions(GlobalActions.STATUS_BAR_PERMISSION)
        val loader = javaClass.classLoader!!
        val type = SystemServerStartingParam::class.java
        val param = Proxy.newProxyInstance(loader, arrayOf(type)) { _, method, _ ->
            if (method.name == "getClassLoader") loader else null
        } as SystemServerStartingParam
        GlobalActions.setupGlobalActions(param)
        construct()
    }

    @After fun clear() {
        ModuleHelper.unregisterModuleReceiver("system.globalActions")
        ModuleHelper.unregisterModuleReceiver("system.previewActivity")
        Hooks.reset()
        XposedHelpers.moduleInst = null
        modulePackageContext = null
        MainModule.mPrefs = PrefMap()
        AppHelper.appPrefs = previous
        onRead = null
    }

    private fun construct(failure: Throwable? = null) {
        val hook = Hooks.recordedHooks.single {
            it.executable is Constructor<*> && it.executable.declaringClass.simpleName == "AccessibilityManagerService" &&
                it.executable.parameterTypes.contentEquals(arrayOf(Context::class.java))
        }
        val chain = FakeChain(hook.executable, null, listOf(app), null, failure)
        try { hook.hook.intercept(chain) } finally { assertEquals(1, chain.proceedCount) }
    }

    private fun intent(name: String) = Intent(GlobalActions.ACTION_PREFIX + "Toggle" + name)
    private fun registration(action: String) = shadowOf(app).registeredReceivers.single {
        it.intentFilter.hasAction(action)
    }

    private fun await(condition: () -> Boolean) {
        val stop = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!condition() && System.nanoTime() < stop) {
            shadowOf(app.mainLooper).idle()
            TimeUnit.MILLISECONDS.sleep(1)
        }
        assertTrue("calls=$calls, last toast=${ShadowToast.getTextOfLatestToast()}", condition())
    }

    private fun send(name: String): String? {
        ShadowToast.reset()
        val results = mutableListOf<Int>()
        app.sendOrderedBroadcast(intent(name), null, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { results.add(resultCode) }
        }, null, 42, null, null)
        await { results.isNotEmpty() }
        assertEquals(listOf(42), results)
        return ShadowToast.getTextOfLatestToast()
    }

    @Test fun settingsAndLockScreenUseEveryChoiceFromTheEditor() {
        val values = app.resources.getIntArray(R.array.global_toggles_val)
        val labels = app.resources.getStringArray(R.array.global_toggles)
        for ((index, id) in values.withIndex()) {
            prefs[key + "_action"] = 10
            prefs[key + "_toggle"] = id
            AppHelper.appPrefs!!.edit().putInt("pref_key_${key}_action", 10)
                .putInt("pref_key_${key}_toggle", id).apply()
            assertEquals("settings $id", labels[index], AppHelper.getActionNameLocal(app, key)?.second)
            assertEquals("lock screen $id", labels[index], ModuleHelper.getActionName(app, key))
        }
        assertEquals(app.getString(R.string.system_secureqs_location_title), labels[values.indexOf(3)])
        for (invalid in listOf(0, -1, Int.MAX_VALUE)) {
            assertNull(GlobalActions.toggleName(app.resources, invalid))
            assertFalse(GlobalActions.toggleThis(app, invalid))
        }
    }

    @Test fun acceptedRadioRequestsReadAndWriteOnceOffMainInBothDirections() {
        accepted = true
        val messages = mapOf(
            "WiFi" to (R.string.toggle_wifi_on to R.string.toggle_wifi_off),
            "Bluetooth" to (R.string.toggle_bt_on to R.string.toggle_bt_off),
            "NFC" to (R.string.toggle_nfc_on to R.string.toggle_nfc_off),
            "MobileData" to (R.string.toggle_mobiledata_on to R.string.toggle_mobiledata_off)
        )
        for ((name, labels) in messages) for (state in listOf(false, true)) {
            enabled = state
            calls.clear()
            val label = send(name)
            assertEquals(name, listOf("$name:read", "$name:${!state}"), calls.toList())
            assertEquals(name, app.getString(if (state) labels.second else labels.first), label)
            assertTrue("main thread $mainCalls", mainCalls.isEmpty())
        }
    }

    @Test fun serviceRefusalAndPermissionLossFinishTheBroadcastAndAllowRetry() {
        val unavailable = app.getString(R.string.toggle_unavailable)
        for (name in listOf("WiFi", "Bluetooth", "NFC")) {
            calls.clear()
            assertEquals(unavailable, send(name))
            assertEquals(listOf("$name:read", "$name:true"), calls.toList())
        }
        denied = true
        for (name in listOf("WiFi", "Bluetooth", "NFC", "MobileData")) {
            calls.clear()
            assertEquals(unavailable, send(name))
            assertEquals(listOf("$name:read"), calls.toList())
        }
        denied = false
        accepted = true
        assertEquals(app.getString(R.string.toggle_wifi_on), send("WiFi"))
    }

    @Test fun mobileDataUsesOnlyTheDefaultDataSubscriptionAndTheUserSwitch() {
        ShadowSubscriptionManager.setDefaultSubscriptionId(3)
        assertEquals(app.getString(R.string.toggle_mobiledata_on), send("MobileData"))
        assertEquals(listOf(9), boundSubscriptions.toList())
        assertEquals(List(2) { TelephonyManager.DATA_ENABLED_REASON_USER }, dataReasons.toList())
    }

    @Test fun noFallbackToAnotherSimWhenTheDefaultIsMissingOrChangesDuringARead() {
        for (id in listOf(SubscriptionManager.INVALID_SUBSCRIPTION_ID, SubscriptionManager.DEFAULT_SUBSCRIPTION_ID)) {
            ShadowSubscriptionManager.setDefaultDataSubscriptionId(id)
            assertEquals(app.getString(R.string.toggle_unavailable), send("MobileData"))
            assertTrue(calls.isEmpty())
            assertTrue(boundSubscriptions.isEmpty())
        }
        ShadowSubscriptionManager.setDefaultDataSubscriptionId(7)
        onRead = { ShadowSubscriptionManager.setDefaultDataSubscriptionId(8) }
        assertEquals(app.getString(R.string.toggle_unavailable), send("MobileData"))
        assertEquals(listOf("MobileData:read"), calls.toList())
        assertEquals(listOf(7), boundSubscriptions.toList())
    }

    @Test fun failureDuringTheWriteDoesNotClaimTheChangeOrRetry() {
        accepted = true
        onRead = { denied = true }
        for (name in listOf("WiFi", "Bluetooth", "NFC", "MobileData")) {
            calls.clear()
            denied = false
            assertEquals(app.getString(R.string.toggle_unavailable), send(name))
            assertEquals(listOf("$name:read", "$name:true"), calls.toList())
        }
    }

    @Test fun missingAdapterDoesNotTriggerAnEnableRequest() {
        ShadowNfcAdapter.setNfcHardwareExists(false)
        assertEquals(app.getString(R.string.toggle_unavailable), send("NFC"))
        assertTrue(calls.isEmpty())
    }

    @Test fun ordinaryGestureCoalescesWhileTheWifiReadIsBlocked() {
        accepted = true
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        onRead = {
            started.countDown()
            check(release.await(5, TimeUnit.SECONDS))
        }
        try {
            prefs[key + "_action"] = 10
            prefs[key + "_toggle"] = 1
            assertTrue(GlobalActions.handleAction(app, key))
            await { started.count == 0L }
            assertTrue(GlobalActions.handleAction(app, key))
            shadowOf(app.mainLooper).idle()
            assertEquals(listOf("WiFi:read"), calls.toList())
        } finally {
            release.countDown()
        }
        await { ShadowToast.getTextOfLatestToast() != null }
        assertEquals(app.getString(R.string.toggle_wifi_on), ShadowToast.getTextOfLatestToast())
        assertEquals(app.getString(R.string.toggle_bt_on), send("Bluetooth"))
        assertEquals(listOf("WiFi:read", "WiFi:true", "Bluetooth:read", "Bluetooth:true"), calls.toList())
        assertTrue(mainCalls.isEmpty())
    }

    @Test fun replacementCancelsTheReadAndOtherWorkAlreadyInTheQueue() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        accepted = true
        onRead = {
            started.countDown()
            check(release.await(5, TimeUnit.SECONDS))
        }
        try {
            app.sendBroadcast(intent("Bluetooth"))
            await { started.count == 0L }
            app.sendBroadcast(intent("WiFi"))
            shadowOf(app.mainLooper).idle()
            construct()
        } finally {
            release.countDown()
        }
        assertEquals(app.getString(R.string.toggle_nfc_on), send("NFC"))
        assertEquals(listOf("Bluetooth:read", "NFC:read", "NFC:true"), calls.toList())
        assertEquals(1, ShadowToast.shownToastCount())
    }

    @Test fun transitionsAreNotTreatedAsOff() {
        transitioning = true
        for (name in listOf("WiFi", "Bluetooth", "NFC")) {
            calls.clear()
            assertEquals(app.getString(R.string.toggle_unavailable), send(name))
            assertEquals(listOf("$name:read"), calls.toList())
        }
    }

    @Test fun onlyTheLiveReceiverCanDispatchAndPreviewKeepsItsOwnPermission() {
        val action = intent("WiFi")
        val first = registration(action.action!!)
        assertEquals(GlobalActions.STATUS_BAR_PERMISSION, first.broadcastPermission)
        val preview = registration(GlobalActions.PREVIEW_ACTIVITY)
        assertEquals(GlobalActions.MODULE_PERMISSION, preview.broadcastPermission)
        assertFalse(preview.intentFilter.hasAction(action.action))
        val failure = IllegalStateException("constructor")
        assertSame(failure, assertThrows(IllegalStateException::class.java) { construct(failure) })
        assertSame(first, registration(action.action!!))
        construct()
        assertNotSame(first, registration(action.action!!))
        first.broadcastReceiver.onReceive(app, action)
        preview.broadcastReceiver.onReceive(app, action)
        registration(GlobalActions.PREVIEW_ACTIVITY).broadcastReceiver.onReceive(app, action)
        send("NFC")
        assertTrue(calls.none { it.startsWith("WiFi") })
    }
}
