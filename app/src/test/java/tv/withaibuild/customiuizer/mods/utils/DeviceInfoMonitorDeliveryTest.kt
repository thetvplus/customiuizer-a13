package tv.withaibuild.customiuizer.mods.utils

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.view.View
import android.widget.LinearLayout
import com.android.keyguard.charge.ChargeUtils
import com.android.keyguard.charge.MiuiBatteryStatus
import com.android.systemui.Dependency
import com.android.systemui.plugins.DarkIconDispatcher
import com.android.systemui.statusbar.policy.NetworkSpeedController
import com.android.systemui.statusbar.views.NetworkSpeedView
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.lang.reflect.Proxy
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.mods.FakeChain
import tv.withaibuild.customiuizer.mods.SystemUIStatusBarHooks
import tv.withaibuild.customiuizer.utils.FakeSharedPreferences
import tv.withaibuild.customiuizer.utils.FakeXposedInterface as Hooks
import tv.withaibuild.customiuizer.utils.PrefMap
import tv.withaibuild.customiuizer.utils.PreferenceBootstrap

@RunWith(RobolectricTestRunner::class)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(sdk = [33], application = Application::class)
class DeviceInfoMonitorDeliveryTest {
    private val monitor = DeviceInfoMonitor
    private val type = monitor.javaClass
    private val worker = HandlerThread("SystemUI test")
    private val prefs = PrefMap<String, Any>()
    private val chargeOnly = "system_statusbar_batterytempandcurrent_incharge"
    private val receivers = mutableSetOf<BroadcastReceiver>()
    private var refuseRegistration = false
    private val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        override fun getApplicationContext() = this
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter, flags: Int): Intent? {
            receivers.add(requireNotNull(receiver))
            if (refuseRegistration) throw SecurityException("denied")
            return null
        }
        override fun unregisterReceiver(receiver: BroadcastReceiver?) {
            check(receivers.remove(receiver))
        }
    }
    private fun field(name: String): Any? = XposedHelpers.getStaticObjectField(type, name)
    private val ui get() = field("mainHandler") as Handler
    private val sampling get() = field("backgroundHandler") as Handler
    private val read get() = XposedHelpers.getStaticIntField(type, "MONITOR_MESSAGE")
    private val update get() = XposedHelpers.getStaticIntField(type, "UPDATE_MESSAGE")

    @Before fun prepare() {
        Hooks.reset()
        XposedHelpers.moduleInst = Hooks.create()
        MainModule.mPrefs = prefs
        prefs[chargeOnly] = true
        worker.start()
        shadowOf(worker.looper).pause()
    }

    @After fun release() {
        XposedHelpers.callMethod(monitor, "stopLocked")
        worker.quit()
        worker.join(3000)
        Dependency.clear()
        XposedHelpers.setStaticIntField(SystemUIStatusBarHooks::class.java, "statusbarTextIconLayoutResId", 0)
        ChargeUtils.sBatteryStatus = null
        MainModule.mPrefs = PrefMap()
        Hooks.reset()
        XposedHelpers.moduleInst = null
        assertTrue(receivers.isEmpty())
    }

    private fun install(loader: ClassLoader = javaClass.classLoader!!, temperature: Boolean = true) {
        val ready = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(PackageReadyParam::class.java)) { _, method, _ ->
            if (method.name == "getClassLoader") loader else null
        } as PackageReadyParam
        monitor.hook(ready, showBatteryDetail = true, showDeviceTemp = temperature)
    }

    private fun construct(looper: Looper? = worker.looper, error: Throwable? = null) {
        val hook = Hooks.recordedHooks.single { it.executable.declaringClass == NetworkSpeedController::class.java }
        val owner = NetworkSpeedController(context, worker.looper, null)
        hook.hook.intercept(FakeChain(hook.executable, owner, listOf(context, looper, null), null, error))
    }

    private fun screen(action: String) = receivers.single().onReceive(context, Intent(action))
    private fun sendReading(text: String, snapshot: Any? = field("snapshot")) {
        XposedHelpers.callMethod(monitor, "publish", XposedHelpers.getStaticIntField(type, "generation"), snapshot, 92, text)
    }

    @Test fun remoteChangesRefreshBatteryAndTemperatureWithoutRecreatingTheController() {
        val remote = FakeSharedPreferences().apply { put("pref_key_$chargeOnly", true) }
        val bootstrap = PreferenceBootstrap({ remote }, "remote", prefs)
        assertEquals(PreferenceBootstrap.State.LOADED, bootstrap.start())
        install()
        construct()
        sampling.removeMessages(read)
        sendReading("25℃")
        remote.put("pref_key_unrelated", true)
        assertFalse(sampling.hasMessages(read))
        assertEquals(true to "25℃", monitor.currentReading(92))

        remote.put("pref_key_system_statusbar_showdevicetemperature_hideunit", true)
        assertTrue(sampling.hasMessages(read))
        assertTrue((field("snapshot") as DeviceInfoMonitor.Snapshot).deviceTempHideUnit)
        assertEquals(false to "", monitor.currentReading(92))
        sampling.removeMessages(read)
        remote.put("pref_key_$chargeOnly", false)
        assertTrue(sampling.hasMessages(read))
        assertFalse((field("snapshot") as DeviceInfoMonitor.Snapshot).batteryInCharge)
    }

    @Test fun missingOrThrowingChargeStatusDoesNotStrandTheSampler() {
        install()
        construct()
        val looper = shadowOf(worker.looper)
        fun tick() {
            assertTrue(sampling.hasMessages(read))
            looper.runOneTask()
            assertTrue(sampling.hasMessages(read))
        }
        tick()
        assertFalse(monitor.currentReading(91).first)
        val status = MiuiBatteryStatus().apply { failure = IllegalStateException("not ready") }
        ChargeUtils.sBatteryStatus = status
        tick()
        assertFalse(monitor.currentReading(91).first)
        status.failure = null
        tick()
        assertEquals(2, status.checks)
        prefs[chargeOnly] = false
        ModuleHelper.handlePreferenceChanged(chargeOnly)
        tick()
        assertEquals(2, status.checks)
    }

    @Test fun rejectedControllerDoesNotStartSamplingOrReplaceWorkingHandlers() {
        install()
        construct(null)
        assertTrue(receivers.isEmpty())
        construct(context.mainLooper)
        assertTrue(receivers.isEmpty())
        construct()
        val handler = sampling
        val receiver = receivers.single()
        val error = IllegalStateException("constructor failed")
        assertSame(error, assertThrows(IllegalStateException::class.java) { construct(error = error) })
        assertSame(handler, sampling)
        assertSame(receiver, receivers.single())
        construct()
        assertSame(handler, sampling)
        assertSame(receiver, receivers.single())
    }

    @Test fun unsuccessfulScreenRegistrationLeavesNoWakeups() {
        install()
        refuseRegistration = true
        construct()
        assertTrue(receivers.isEmpty())
        assertNull(field("backgroundHandler"))
        ModuleHelper.handlePreferenceChanged(null)
        assertNull(field("backgroundHandler"))
        refuseRegistration = false
        construct()
        assertTrue(sampling.hasMessages(read))
        assertEquals(1, receivers.size)
    }

    @Test fun screenOffDropsThePendingFrameButWakePublishesAnIdenticalSample() {
        install()
        construct()
        val old = field("snapshot")
        sendReading("25")
        assertTrue(ui.hasMessages(update))
        screen(Intent.ACTION_SCREEN_OFF)
        assertFalse(sampling.hasMessages(read))
        assertFalse(ui.hasMessages(update))
        screen(Intent.ACTION_SCREEN_ON)
        assertTrue(sampling.hasMessages(read))
        sendReading("25")
        assertTrue(ui.hasMessages(update))
        shadowOf(context.mainLooper).idle()
        sendReading("25")
        assertFalse(ui.hasMessages(update))
        sendReading("stale", old)
        assertFalse(ui.hasMessages(update))
        assertEquals(true to "25", monitor.currentReading(92))
    }

    @Test fun unchangedPreferencesLeaveTheCadenceAloneAndNewOnesCancelQueuedText() {
        install()
        construct()
        sampling.removeMessages(read)
        val original = field("snapshot")
        sendReading("30")
        ModuleHelper.handlePreferenceChanged(null)
        assertSame(original, field("snapshot"))
        assertFalse(sampling.hasMessages(read))
        assertTrue(ui.hasMessages(update))
        prefs[chargeOnly] = false
        ModuleHelper.handlePreferenceChanged(chargeOnly)
        assertTrue(sampling.hasMessages(read))
        assertFalse(ui.hasMessages(update))
        sendReading("old", original)
        assertFalse(ui.hasMessages(update))
        sendReading("30")
        assertTrue(ui.hasMessages(update))
    }

    @Test fun noChargeClassAndLatePreferencesDoNotAbortTheController() {
        install(withoutChargeApi())
        construct()
        shadowOf(worker.looper).runOneTask()
        assertFalse(monitor.currentReading(91).first)
        assertTrue(sampling.hasMessages(read))
        prefs[chargeOnly] = false
        ModuleHelper.handlePreferenceChanged(chargeOnly)
        assertFalse((field("snapshot") as DeviceInfoMonitor.Snapshot).batteryInCharge)
        assertTrue(sampling.hasMessages(read))
    }

    @Test fun replacementIgnoresOldReceiverAndHandlerEvenWhenTheScreenIsOn() {
        val nextWorker = HandlerThread("Replacement").apply { start() }
        try {
            shadowOf(nextWorker.looper).pause()
            install()
            construct()
            val oldReceiver = receivers.single()
            val previous = sampling
            sendReading("old")
            construct(nextWorker.looper)
            assertNotSame(previous, sampling)
            assertFalse(previous.hasMessages(read))
            assertFalse(ui.hasMessages(update))
            assertNotSame(oldReceiver, receivers.single())
            oldReceiver.onReceive(context, Intent(Intent.ACTION_SCREEN_OFF))
            previous.dispatchMessage(previous.obtainMessage(read))
            assertTrue(sampling.hasMessages(read))
            assertFalse(previous.hasMessages(read))
            assertEquals(false to "", monitor.currentReading(92))
        } finally {
            nextWorker.quit()
            nextWorker.join(3000)
        }
    }

    @Test fun attachedReadingGetsLatestFrameAfterWakeAndReattachment() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val host = activity.get()
            val root = LinearLayout(host)
            host.setContentView(root)
            val row = LinearLayout(host).apply { addView(View(host)) }
            prefs["system_statusbar_showdevicetemperature"] = true
            prefs["system_statusbar_showdevicetemperature_atright"] = true
            Dependency.setMock(DarkIconDispatcher::class.java, DarkIconDispatcher())
            XposedHelpers.setStaticIntField(SystemUIStatusBarHooks::class.java,
                "statusbarTextIconLayoutResId", R.layout.statusbar_text_icon)
            install()
            construct()
            SystemUIStatusBarHooks.addDeviceInfoIcons(row, javaClass.classLoader!!)
            root.addView(row)
            val reading = row.getChildAt(0) as NetworkSpeedView
            assertTrue(reading.blocked)
            sendReading("25")
            screen(Intent.ACTION_SCREEN_OFF)
            shadowOf(context.mainLooper).idle()
            assertTrue(reading.blocked)
            screen(Intent.ACTION_SCREEN_ON)
            sendReading("25")
            shadowOf(context.mainLooper).idle()
            assertFalse(reading.blocked)
            assertEquals("25", reading.text.toString())
            root.removeView(row)
            sendReading("26")
            shadowOf(context.mainLooper).idle()
            assertEquals("25", reading.text.toString())
            root.addView(row)
            assertEquals("26", reading.text.toString())
            sendReading("")
            shadowOf(context.mainLooper).idle()
            assertTrue(reading.blocked)
            assertEquals(false to "", monitor.currentReading(92))
            root.removeView(row)
        } finally {
            activity.pause().stop().destroy()
        }
    }

    private fun withoutChargeApi() = object : ClassLoader(javaClass.classLoader) {
        override fun loadClass(name: String): Class<*> {
            if (name == ChargeUtils::class.java.name) throw ClassNotFoundException(name)
            return super.loadClass(name)
        }
    }

    @Test fun batteryOnlyWithNoChargeApiWaitsForApplicablePreferenceChange() {
        install(withoutChargeApi(), temperature = false)
        construct()
        shadowOf(worker.looper).runOneTask()
        assertFalse(monitor.currentReading(91).first)
        assertFalse(sampling.hasMessages(read))
        prefs["pref_key_system_statusbar_showdevicetemperature_hideunit"] = true
        ModuleHelper.handlePreferenceChanged("pref_key_system_statusbar_showdevicetemperature_hideunit")
        assertFalse(sampling.hasMessages(read))
        prefs[chargeOnly] = false
        ModuleHelper.handlePreferenceChanged("pref_key_$chargeOnly")
        assertTrue(sampling.hasMessages(read))
    }

    @Test fun failedRegistrationOnReplacementPreservesTheOriginalSession() {
        install()
        construct()
        val original = sampling
        val receiver = receivers.single()
        val next = HandlerThread("Rejected").apply { start() }
        try {
            refuseRegistration = true
            construct(next.looper)
            assertSame(receiver, receivers.single())
            assertSame(original, sampling)
            assertTrue(sampling.hasMessages(read))
        } finally {
            next.quit()
            next.join(3000)
        }
    }

    @Test fun screenOffHoldsChangedPreferencesUntilWakeAndIgnoresDuplicateWakeups() {
        install()
        construct()
        screen(Intent.ACTION_SCREEN_OFF)
        prefs[chargeOnly] = false
        ModuleHelper.handlePreferenceChanged(chargeOnly)
        assertFalse(sampling.hasMessages(read))
        assertFalse((field("snapshot") as DeviceInfoMonitor.Snapshot).batteryInCharge)
        screen(Intent.ACTION_SCREEN_ON)
        assertTrue(sampling.hasMessages(read))
        sampling.removeMessages(read)
        screen(Intent.ACTION_SCREEN_ON)
        assertFalse(sampling.hasMessages(read))
    }

    @Test fun installingWhileAsleepDefersSamplingUntilTheFirstWake() {
        val power = shadowOf(context.getSystemService(Context.POWER_SERVICE) as PowerManager)
        power.turnScreenOn(false)
        try {
            install()
            construct()
            assertFalse(sampling.hasMessages(read))
            assertFalse(ui.hasMessages(update))
            power.turnScreenOn(true)
            screen(Intent.ACTION_SCREEN_ON)
            assertTrue(sampling.hasMessages(read))
        } finally {
            power.turnScreenOn(true)
        }
    }

    @Test fun stoppedWorkerReleasesTheScreenReceiverAndIgnoresLaterChanges() {
        install()
        construct()
        screen(Intent.ACTION_SCREEN_OFF)
        worker.quit()
        worker.join(3000)
        assertFalse(worker.isAlive)
        screen(Intent.ACTION_SCREEN_ON)
        assertNull(field("backgroundHandler"))
        assertNull(field("mainHandler"))
        assertTrue(receivers.isEmpty())
        ModuleHelper.handlePreferenceChanged(null)
        assertNull(field("snapshot"))
    }

    @Test fun fatalErrorsFromTheHostChargingCheckPropagateThroughReflection() {
        install()
        construct()
        val fatal = OutOfMemoryError("test")
        ChargeUtils.sBatteryStatus = MiuiBatteryStatus().apply { failure = fatal }
        val handler = sampling
        handler.removeMessages(read)
        assertSame(fatal, assertThrows(OutOfMemoryError::class.java) {
            handler.dispatchMessage(handler.obtainMessage(read))
        })
    }
}
