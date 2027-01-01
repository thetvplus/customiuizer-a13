package tv.withaibuild.customiuizer.mods

import android.app.Activity
import android.app.Application
import android.os.HandlerThread
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.android.systemui.statusbar.phone.StatusBarIconControllerImpl
import com.android.systemui.statusbar.phone.StatusBarIconHolder
import com.android.systemui.statusbar.policy.NetworkSpeedController
import com.android.systemui.statusbar.policy.NetworkSpeedState
import com.android.systemui.statusbar.views.NetworkSpeedView
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.DeviceInfoMonitor
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface as Hooks
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class StatusBarReadingSlotsTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val worker = HandlerThread("reading slots")
    private val prefs = PrefMap<String, Any>()
    private val controller = StatusBarIconControllerImpl()
    private val loader = javaClass.classLoader!!
    private val ready = Proxy.newProxyInstance(loader, arrayOf(PackageReadyParam::class.java)) { _, method, _ ->
        if (method.name == "getClassLoader") loader else null
    } as PackageReadyParam

    @Before fun setup() {
        Hooks.reset()
        XposedHelpers.moduleInst = Hooks.create()
        worker.start()
        shadowOf(worker.looper).pause()
        MainModule.mPrefs = prefs
        for (name in listOf("batterytempandcurrent", "showdevicetemperature")) {
            prefs["system_statusbar_" + name] = true
            prefs["system_statusbar_" + name + "_atright"] = true
        }
        prefs["system_statusbar_batterytempandcurrent_fixedcontent_width"] = 42
        SystemUIStatusBarHooks.newStyle = false
    }

    @After fun release() {
        XposedHelpers.callMethod(DeviceInfoMonitor, "stopLocked")
        worker.quit()
        worker.join(3000)
        MainModule.mPrefs = PrefMap()
        XposedHelpers.moduleInst = null
        Hooks.reset()
    }

    private fun install() = SystemUIStatusBarHooks.MonitorDeviceInfoHook(ready)

    private fun construct(target: StatusBarIconControllerImpl = controller, failure: Throwable? = null) {
        val owner = NetworkSpeedController(app, worker.looper, target)
        val hooks = Hooks.recordedHooks.filter { it.executable.declaringClass == NetworkSpeedController::class.java }
        hooks.forEach {
            it.hook.intercept(FakeChain(it.executable, owner, listOf(app, worker.looper, target), null, failure))
        }
    }

    private fun slot(view: NetworkSpeedView) = invokeRecordedRomHook(view, "getSlot", emptyList())
    private fun apply(view: NetworkSpeedView, state: NetworkSpeedState) {
        invokeRecordedRomHook(view, "applyNetworkSpeedState", listOf(state))
    }

    @Test fun onlyEmptySlotsGetNativeHoldersAndTheOriginalSpeedIsUntouched() {
        val speed = NetworkSpeedState().apply { visible = true }
        controller.setNetworkSpeedIcon("network_speed", speed)
        val other = StatusBarIconHolder()
        controller.holders["device_temp"] = other
        controller.names.add("device_temp")
        install()
        repeat(2) { construct() }
        assertEquals(listOf("network_speed", "battery_info"), controller.added)
        assertSame(speed, controller.holders.getValue("network_speed").state)
        assertTrue(speed.visible)
        assertSame(other, controller.holders["device_temp"])
        assertNull(other.state)
        val battery = controller.holders.getValue("battery_info")
        assertEquals(3, battery.mType)
        assertFalse(requireNotNull(battery.state).visible)
        assertEquals(1, Hooks.recordedHooks.count { it.executable.declaringClass == NetworkSpeedController::class.java })
    }

    @Test fun failedViewBindingLeavesAHiddenNativeViewInTheCorrectGroupPosition() {
        install()
        val row = android.widget.FrameLayout(app)
        controller.onAdd = { _, state ->
            val view = NetworkSpeedView(app)
            row.addView(view, android.widget.FrameLayout.LayoutParams(-2, -1))
            apply(view, state)
        }
        construct()
        assertEquals(2, row.childCount)
        for (index in 0 until row.childCount) {
            val view = row.getChildAt(index) as NetworkSpeedView
            assertFalse(view.mVisibleByController)
            assertEquals("network_speed", slot(view))
        }
        assertTrue(controller.holders.values.all { it.mType == 3 })
    }

    @Test fun managedReadingsKeepHostBlockingAndFollowTheirOwnAttachment() {
        install()
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val group = LinearLayout(activity.get())
            activity.get().setContentView(group)
            val views = mutableMapOf<String, NetworkSpeedView>()
            controller.onAdd = { name, state ->
                val view = NetworkSpeedView(app)
                view.tag = "host"
                view.setSingleLine(true)
                view.setBlocked(name == "battery_info")
                group.addView(view, LinearLayout.LayoutParams(-2, 25))
                views[name] = view
                apply(view, state)
            }
            construct()
            val battery = views.getValue("battery_info")
            val temp = views.getValue("device_temp")
            assertEquals("battery_info", slot(battery))
            assertEquals("device_temp", slot(temp))
            assertEquals("host", battery.tag)
            assertEquals(2, battery.maxLines)
            assertEquals((42 * app.resources.displayMetrics.density).toInt(), battery.layoutParams.width)
            assertFalse(battery.mVisibleByController)
            assertTrue(battery.blocked)
            val state = requireNotNull(controller.holders.getValue("battery_info").state)
            repeat(2) { apply(battery, state) }
            val before = battery.textUpdates
            SystemUIStatusBarHooks.updateDeviceInfoIcon(91, true, "35°\n2 W")
            assertEquals(before + 1, battery.textUpdates)
            assertEquals("35°\n2 W", battery.text.toString())
            assertTrue(battery.mVisibleByController)
            assertTrue(battery.blocked)
            assertFalse(temp.mVisibleByController)
            battery.setBlocked(false)
            SystemUIStatusBarHooks.updateDeviceInfoIcon(91, false, "")
            assertFalse(battery.mVisibleByController)
            assertFalse(battery.blocked)
            invokeRecordedRomHook(battery, "onDensityOrFontScaleChanged", emptyList()) {
                battery.setSingleLine(true)
                null
            }
            assertEquals(2, battery.maxLines)
            assertFalse(battery.mVisibleByController)
            group.removeView(battery)
            val detached = battery.textUpdates
            SystemUIStatusBarHooks.updateDeviceInfoIcon(91, true, "detached")
            assertEquals(detached, battery.textUpdates)
            group.addView(battery)
            SystemUIStatusBarHooks.updateDeviceInfoIcon(91, true, "attached")
            assertEquals("attached", battery.text.toString())
            val replacement = NetworkSpeedState().apply { visible = true; text = "12 KB/s" }
            apply(battery, replacement)
            assertEquals("network_speed", slot(battery))
            SystemUIStatusBarHooks.updateDeviceInfoIcon(91, true, "unrelated")
            assertEquals("12 KB/s", battery.text.toString())
            group.removeAllViews()
        } finally {
            activity.pause().stop().destroy()
        }
    }

    @Test fun failedRegistrationCannotInsertPlaceholders() {
        for (method in listOf("getSlot", "applyNetworkSpeedState")) {
            Hooks.reset()
            Hooks.failHook(method)
            install()
            construct()
            assertTrue(controller.added.isEmpty())
        }
    }

    @Test fun failedConstructorAndDualRowsNeverWriteSlots() {
        install()
        val failure = IllegalStateException("host")
        assertSame(failure, assertThrows(IllegalStateException::class.java) { construct(failure = failure) })
        assertTrue(controller.added.isEmpty())
        Hooks.reset()
        prefs["system_statusbar_dualrows"] = true
        install()
        construct()
        assertTrue(controller.added.isEmpty())
        assertTrue(Hooks.recordedHooks.none { it.executable.name == "applyNetworkSpeedState" })
    }

    class SplitReading(context: android.content.Context) : LinearLayout(context) {
        @JvmField val mNetworkSpeedNumberText = TextView(context)
        @JvmField val mNetworkSpeedUnitText = TextView(context)
        var controllerVisible = false
        fun setNetworkSpeed(number: String, unit: String) {
            mNetworkSpeedNumberText.text = number
            mNetworkSpeedUnitText.text = unit
        }
        fun setVisibilityByController(visible: Boolean) { controllerVisible = visible }
    }

    @Test fun hyperOsReadingUsesTheWholeMeterAndRestoresTheHostLayoutOnRelease() {
        val context = app.createConfigurationContext(android.content.res.Configuration().apply { densityDpi = 320 })
        val view = SplitReading(context)
        val number = view.mNetworkSpeedNumberText
        val unit = view.mNetworkSpeedUnitText
        val initial = LinearLayout.LayoutParams(-2, 0, 1f).apply { topMargin = 4 }
        view.layoutParams = LinearLayout.LayoutParams(-2, 55)
        view.orientation = LinearLayout.VERTICAL
        view.setPaddingRelative(7, 0, 3, 0)
        number.setSingleLine(true)
        number.setPaddingRelative(5, 2, 3, 1)
        view.addView(number, initial)
        view.addView(unit, LinearLayout.LayoutParams(-2, 0, 1f))
        val key = "system_statusbar_batterytempandcurrent"
        prefs[key + "_content"] = "3"
        val reading = StatusBarReadingView(view, key, true)
        reading.bind()
        assertEquals(0, view.paddingStart)
        assertEquals(8, number.paddingStart)
        assertEquals(84, view.layoutParams.width)
        assertEquals(1, number.maxLines)
        assertEquals(View.GONE, unit.visibility)
        assertEquals(-1, number.layoutParams.height)
        assertEquals(0, (number.layoutParams as LinearLayout.LayoutParams).topMargin)
        reading.display(true, "33°\n42 mA")
        assertEquals("33°\n42 mA", number.text.toString())
        assertEquals(2, number.maxLines)
        assertTrue(view.controllerVisible)
        reading.display(false, "")
        assertFalse(view.controllerVisible)
        reading.release()
        assertEquals(1, number.maxLines)
        assertEquals(View.VISIBLE, unit.visibility)
        assertEquals(7, view.paddingStart)
        assertEquals(3, view.paddingEnd)
        assertEquals(5, number.paddingStart)
        assertSame(initial, number.layoutParams)
        assertEquals(-2, view.layoutParams.width)
    }

    @Test fun backgroundConstructionDefersRegistrationAndDropsItWhenTheSamplerStops() {
        install()
        val old = StatusBarIconControllerImpl()
        val ui = shadowOf(app.mainLooper)
        fun offMain(target: StatusBarIconControllerImpl) {
            val task = java.util.concurrent.FutureTask { construct(target) }
            Thread(task).start()
            task.get(5, java.util.concurrent.TimeUnit.SECONDS)
        }
        offMain(old)
        assertTrue(old.added.isEmpty())
        XposedHelpers.callMethod(DeviceInfoMonitor, "stopLocked")
        offMain(controller)
        assertTrue(controller.added.isEmpty())
        val preference = "system_statusbar_batterytempandcurrent_incharge"
        prefs[preference] = true
        ModuleHelper.handlePreferenceChanged(preference)
        ui.idle()
        assertTrue(old.added.isEmpty())
        assertEquals(listOf("battery_info", "device_temp"), controller.added)
    }
}
