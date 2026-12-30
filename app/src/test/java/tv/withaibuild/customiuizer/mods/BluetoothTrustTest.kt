package tv.withaibuild.customiuizer.mods

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import com.android.systemui.Dependency
import com.android.systemui.keyguard.KeyguardViewMediator
import com.android.systemui.statusbar.policy.BluetoothController
import com.android.systemui.statusbar.policy.BluetoothControllerImpl
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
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
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBluetoothDevice
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface as Hooks
import tv.withaibuild.customiuizer.utils.PrefMap
import tv.withaibuild.customiuizer.tasker.Constants
import tv.withaibuild.customiuizer.tasker.UnlockReceiver
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, shadows = [BluetoothTrustTest.CountedDevice::class])
class BluetoothTrustTest {
    @Implements(BluetoothDevice::class)
    class CountedDevice : ShadowBluetoothDevice() {
        var bonds = 0
        @Implementation override fun getBondState(): Int {
            bonds++
            return super.getBondState()
        }
    }

    class Peer(@JvmField val mDevice: BluetoothDevice) {
        var connected = false
        var checks = 0
        fun isConnected(): Boolean {
            checks++
            return connected
        }
    }

    private data class Subscription(val filter: IntentFilter, val permission: String?, val flags: Int)
    private val app = RuntimeEnvironment.getApplication()
    private val adapter = app.getSystemService(BluetoothManager::class.java).adapter
    private val registrations = mutableMapOf<BroadcastReceiver, Subscription>()
    private val sent = mutableListOf<Intent>()
    private val context = object : ContextWrapper(app) {
        override fun getApplicationContext(): Context = this
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter, flags: Int) =
            registerReceiver(receiver, filter, null, null, flags)
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter,
            permission: String?, scheduler: Handler?, flags: Int): Intent? {
            registrations[requireNotNull(receiver)] = Subscription(filter, permission, flags)
            return null
        }
        override fun unregisterReceiver(receiver: BroadcastReceiver) {
            registrations.remove(receiver)
        }
        override fun sendBroadcast(intent: Intent) { sent.add(intent) }
    }

    private val controller = BluetoothControllerImpl(context)
    private val key = "system_noscreenlock_bt"
    private val prefs = PrefMap<String, Any>()
    private val previous = MainModule.mPrefs
    private val loader = javaClass.classLoader!!
    private val host = SystemLockScreenMoreHooks
    private val lookup = host.javaClass.getDeclaredMethod("isTrustedBt", Context::class.java, ClassLoader::class.java).apply {
        isAccessible = true
    }
    private fun trusted() = lookup.invoke(host, app, loader) as Boolean
    private val connection = GlobalActions.ACTION_PREFIX + "UnlockBTConnection"
    private val force = GlobalActions.ACTION_PREFIX + "UnlockSetForced"
    private val fetch = GlobalActions.ACTION_PREFIX + "FetchCachedDevices"

    @Before fun install() {
        MainModule.mPrefs = prefs
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        shadowOf(adapter).setEnabled(true)
        Dependency.setMock(BluetoothController::class.java, controller)
        Hooks.reset()
        XposedHelpers.moduleInst = Hooks.create()
        val ready = Proxy.newProxyInstance(loader, arrayOf(PackageReadyParam::class.java)) { _, m, _ ->
            if (m.name == "getClassLoader") loader else null
        } as PackageReadyParam
        host.NoScreenLockHook(ready)
    }

    @After fun clear() {
        for (name in listOf("smartLockReceiver", "smartLockAutomation", "fetchCachedDevicesReceiver")) {
            ModuleHelper.unregisterModuleReceiver("systemui." + name)
        }
        Dependency.clear()
        Hooks.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = previous
        assertTrue(registrations.isEmpty())
    }

    @Test fun noBluetoothSelectionNeedsNeitherTheSystemCacheNorARefreshBroadcast() {
        assertFalse(trusted())
        assertEquals(0, controller.reads)
        invokeRecordedRomHook(controller, "updateConnected", emptyList())
        assertTrue(sent.isEmpty())
    }

    @Test fun onlySelectedAddressesRequirePairingAndALiveConnection() {
        val other = Peer(adapter.getRemoteDevice("AA:BB:CC:DD:EE:01")).apply { connected = true }
        val chosen = Peer(adapter.getRemoteDevice("AA:BB:CC:DD:EE:02"))
        val first = Shadow.extract<CountedDevice>(other.mDevice)
        val second = Shadow.extract<CountedDevice>(chosen.mDevice)
        first.setBondState(BluetoothDevice.BOND_BONDED)
        controller.cached = listOf(other, chosen)
        prefs[key] = setOf("aa:bb:cc:dd:ee:02|Name|Suffix")
        assertFalse(trusted())
        assertEquals(0, chosen.checks)
        second.setBondState(BluetoothDevice.BOND_BONDED)
        assertFalse(trusted())
        chosen.connected = true
        assertTrue(trusted())
        assertEquals(0, first.bonds)
        assertEquals(0, other.checks)
        assertEquals(3, second.bonds)
        assertEquals(2, chosen.checks)
    }

    @Test fun lookupErrorsDoNotGrantTrustOrSwallowWrappedFatalFailures() {
        prefs[key] = setOf("AA:BB:CC:DD:EE:02|Audio")
        controller.cached = null
        assertFalse(trusted())
        controller.failure = SecurityException("unavailable")
        assertFalse(trusted())
        val fatal = OutOfMemoryError("fixture")
        controller.failure = InvocationTargetException(fatal)
        val failure = assertThrows(InvocationTargetException::class.java) { trusted() }
        assertSame(fatal, failure.cause)
    }

    private fun subscription(action: String) = registrations.values.single { it.filter.hasAction(action) }

    @Test fun registrationRequiresSuccessfulSetupAndSeparatesLocalEventsFromAutomation() {
        val mediator = KeyguardViewMediator().apply { mContext = context }
        val failure = IllegalStateException("setup")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            invokeRecordedRomHook(mediator, "setupLocked", emptyList()) { throw failure }
        })
        assertTrue(registrations.isEmpty())
        repeat(2) { invokeRecordedRomHook(mediator, "setupLocked", emptyList()) }
        val local = subscription(connection)
        assertEquals(Context.RECEIVER_NOT_EXPORTED, local.flags)
        assertNull(local.permission)
        assertTrue(local.filter.hasAction(WifiManager.NETWORK_STATE_CHANGED_ACTION))
        val automation = subscription(force)
        assertEquals(Context.RECEIVER_EXPORTED, automation.flags)
        assertEquals(GlobalActions.MODULE_PERMISSION, automation.permission)
        assertEquals(1, automation.filter.countActions())
        assertEquals(2, registrations.size)
    }

    @Test fun connectionUpdatesStayInSystemUiAndPreserveHostFailures() {
        prefs["system_noscreenlock"] = "3"
        prefs[key] = setOf("AA:BB:CC:DD:EE:02|Audio")
        val failure = IllegalStateException("controller")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            invokeRecordedRomHook(controller, "updateConnected", emptyList()) { throw failure }
        })
        assertTrue(sent.isEmpty())
        invokeRecordedRomHook(controller, "updateConnected", emptyList())
        assertEquals(connection, sent.single().action)
        assertEquals("com.android.systemui", sent.single().getPackage())
        prefs["system_noscreenlock"] = "1"
        invokeRecordedRomHook(controller, "updateConnected", emptyList())
        assertEquals(1, sent.size)
    }

    @Test fun cacheRequestsUseTheLiveControllerAndReplyEvenForAnEmptyCache() {
        val hook = Hooks.recordedHooks.single { it.executable is java.lang.reflect.Constructor<*> &&
            it.executable.declaringClass == controller.javaClass }
        fun construct(owner: BluetoothControllerImpl, failure: Throwable? = null) {
            val chain = FakeChain(hook.executable, owner, listOf(context), null, failure)
            try { hook.hook.intercept(chain) } finally { assertEquals(1, chain.proceedCount) }
        }
        val failure = IllegalStateException("constructor")
        assertSame(failure, assertThrows(IllegalStateException::class.java) { construct(controller, failure) })
        assertTrue(registrations.isEmpty())
        construct(controller)
        val old = registrations.keys.single()
        val replacement = BluetoothControllerImpl(context).apply { cached = null }
        construct(replacement)
        assertEquals(GlobalActions.MODULE_PERMISSION, subscription(fetch).permission)
        old.onReceive(context, Intent(fetch))
        assertTrue(sent.isEmpty())
        val receiver = registrations.keys.single()
        receiver.onReceive(context, Intent(fetch))
        assertEquals(0, controller.reads)
        assertEquals(1, replacement.reads)
        val reply = sent.single()
        assertEquals("tv.withaibuild.customiuizer.r13", reply.getPackage())
        assertEquals(GlobalActions.EVENT_PREFIX + "CACHEDDEVICESUPDATE", reply.action)
        val devices = XposedHelpers.callMethod(reply, "getParcelableArrayListExtra", "device_list", BluetoothDevice::class.java)
        assertEquals(emptyList<BluetoothDevice>(), devices)
    }

    @Test fun automationForwardsOnlyTheSavedOptionToSystemUi() {
        val action = Constants.ACTION_FIRE_SETTING
        val option = "system_noscreenlock_force"
        val receiver = UnlockReceiver()
        fun forward(actionName: String, value: Int?) {
            val data = Bundle()
            if (value != null) data.putInt(option, value)
            data.putString("unrelated", "not forwarded")
            receiver.onReceive(context, Intent(actionName).putExtra(Constants.EXTRA_BUNDLE, data))
        }
        forward("unrelated", 0)
        forward(action, null)
        forward(action, -2)
        forward(action, 2)
        assertTrue(sent.isEmpty())
        for (value in -1..1) {
            forward(action, value)
            val intent = sent.single()
            assertEquals(force, intent.action)
            assertEquals("com.android.systemui", intent.getPackage())
            assertEquals(value, intent.getIntExtra(option, Int.MIN_VALUE))
            assertFalse(intent.hasExtra("unrelated"))
            sent.clear()
        }
    }
}
