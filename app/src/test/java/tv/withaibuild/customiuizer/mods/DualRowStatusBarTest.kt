package tv.withaibuild.customiuizer.mods

import android.app.Activity
import android.app.Application
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.android.systemui.Dependency
import com.android.systemui.plugins.DarkIconDispatcher
import com.android.systemui.statusbar.phone.MiuiCollapsedStatusBarFragment
import com.android.systemui.statusbar.phone.MiuiPhoneStatusBarView
import com.android.systemui.statusbar.phone.MiuiStatusBatteryContainer
import com.android.systemui.statusbar.policy.FakeStatusBarViewControllerImpl
import com.android.systemui.statusbar.views.NetworkSpeedView
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface as Hooks
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "xhdpi")
class DualRowStatusBarTest {
    private val prefs = PrefMap<String, Any>()
    private val context = RuntimeEnvironment.getApplication()
    private val bar = MiuiPhoneStatusBarView(context)
    private var failNextAdd = false
    private val contents = object : LinearLayout(context) {
        override fun onViewAdded(child: View) {
            super.onViewAdded(child)
            if (failNextAdd) {
                failNextAdd = false
                error("rejected row")
            }
        }
    }
    private val left = LinearLayout(context).apply { id = 11 }
    private val right = FrameLayout(context).apply { id = 12 }
    private val gap = View(context)
    private val clock = TextView(context)
    private val drip = FrameLayout(context).apply { id = 13 }
    private val full = FrameLayout(context).apply { id = 14 }
    private val system = MiuiStatusBatteryContainer(context).apply { id = 15 }
    private val status = LinearLayout(context)
    private val battery = View(context)
    private val privacy = View(context)
    private val meter = bar.mDripNetworkSpeedView
    private val View.lp get() = layoutParams as LinearLayout.LayoutParams
    private fun ViewGroup.children() = List(childCount, ::getChildAt)

    @Before fun prepare() {
        Hooks.reset()
        XposedHelpers.moduleInst = Hooks.create()
        MainModule.mPrefs = prefs
        bar.addView(contents)
        contents.addView(left, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        contents.addView(gap, 0, MATCH_PARENT)
        contents.addView(right, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        left.addView(clock, 40, MATCH_PARENT)
        left.addView(meter, 25, MATCH_PARENT)
        left.addView(drip, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        right.addView(full)
        right.addView(system)
        right.addView(privacy, FrameLayout.LayoutParams(30, MATCH_PARENT).apply { marginStart = 10 })
        system.addView(status, 90, MATCH_PARENT)
        system.addView(battery, 35, MATCH_PARENT)
        system.mStatusIcon = status
        bar.mStatusBarLeftContainer = left
        bar.mSystemIconArea = right
        bar.mCutoutSpace = gap
        bar.mClock = clock
        bar.mDripStatusBarNotificationIconArea = drip
        bar.mFullscreenStatusBarNotificationIconArea = full
        bar.mStatusBatteryContainer = system
        bar.mStatusBarStatusIcons = status
        bar.mBattery = battery
    }

    @After fun release() {
        Dependency.clear()
        XposedHelpers.setStaticIntField(SystemUIStatusBarHooks::class.java, "statusbarTextIconLayoutResId", 0)
        Hooks.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
    }

    private fun install() {
        val ready = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(PackageReadyParam::class.java)) { _, method, _ ->
            when (method.name) {
                "getClassLoader" -> javaClass.classLoader
                "getPackageName", "getProcessName" -> "com.android.systemui"
                else -> null
            }
        } as PackageReadyParam
        if (prefs.getBoolean("system_statusbar_batterytempandcurrent")) {
            SystemUIStatusBarHooks.MonitorDeviceInfoHook(ready)
        }
        if (prefs.getBoolean("system_statusbar_clocktweak")) {
            SystemStatusBarClockAndMoreHooks.StatusBarClockTweakHook(ready)
        }
        SystemUIStatusBarHooks.DualRowStatusbarHook(ready)
    }

    private fun call(name: String, owner: Any = bar, vararg args: Any?, error: Throwable? = null): FakeChain {
        val record = checkNotNull(Hooks.findHook(owner.javaClass.name, name))
        return FakeChain(record.executable, owner, args.asList(), null, error).also {
            record.hook.intercept(it)
            assertEquals(1, it.proceedCount)
        }
    }

    private fun measure() {
        contents.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY))
        contents.layout(0, 0, 1000, 100)
    }

    private fun assertOriginal() {
        assertEquals(listOf(left, gap, right), contents.children())
        assertSame(left, bar.mStatusBarLeftContainer)
        assertSame(right, bar.mSystemIconArea)
        assertEquals(11, left.id)
        assertEquals(listOf(clock, meter, drip), left.children())
        assertEquals(listOf(full, system, privacy), right.children())
        assertEquals(listOf(status, battery), system.children())
        assertEquals(1f, drip.lp.weight)
    }

    @Test fun inheritedClockSpansBothRowsAndNotificationParentsSurviveRebinding() {
        prefs["system_statusbar_dualrows_clock_span2rows"] = true
        install()
        call("onFinishInflate")
        val first = contents.children()
        call("onFinishInflate")
        assertEquals(first, contents.children())
        assertEquals(listOf(bar.mStatusBarLeftContainer, gap, bar.mSystemIconArea), first)
        assertSame(first.first(), bar.findViewById<View>(11))
        assertSame(first.last(), bar.findViewById<View>(12))
        assertSame(first.first(), clock.parent)
        assertSame(drip.parent, full.parent)
        assertSame(drip, bar.findViewById<View>(13))
        assertSame(full, bar.findViewById<View>(14))
        assertNotSame(left.layoutParams, (drip.parent as View).layoutParams)
        assertNotSame(drip.layoutParams, full.layoutParams)
        measure()
        assertEquals(100, clock.height)
        assertEquals(50, left.height)
        assertEquals(50, drip.height)
        assertEquals(360, drip.width)
        assertEquals(drip.width, full.width)
    }

    @Test fun onlySystemIconsFollowTheNativeAnimationAndMirrorSize() {
        install()
        call("onFinishInflate")
        val live = bar.findViewById<ViewGroup>(15)
        assertNotSame(system, live)
        assertNull(system.parent)
        assertSame(live, status.parent.parent)
        assertSame(live, battery.parent.parent)
        assertNotSame((status.parent as View).layoutParams, (battery.parent as View).layoutParams)
        assertSame(bar.mSystemIconArea, privacy.parent)
        assertEquals(10, privacy.lp.marginStart)
        assertNull(Hooks.findHook(MiuiCollapsedStatusBarFragment::class.java.name, "hideSystemIconArea"))
        assertNull(Hooks.findHook(MiuiCollapsedStatusBarFragment::class.java.name, "showSystemIconArea"))
        measure()
        assertEquals(90, live.width)
        assertEquals(100, live.height)
        assertEquals(50, battery.height)
        live.visibility = View.INVISIBLE
        assertEquals(View.VISIBLE, privacy.visibility)
        assertEquals(View.VISIBLE, bar.mStatusBarLeftContainer!!.visibility)
        val mirror = FakeStatusBarViewControllerImpl()
        fun redirect(view: View?) = call("setStatusBarStatusIcons", mirror, view).proceedArgs?.single()
        assertSame(live, redirect(system))
        assertNull(redirect(MiuiStatusBatteryContainer(context)))
        assertNull(redirect(null))
    }

    @Test fun initialRatioAndDensityAreAppliedOnceAndHostCutoutChangesKeepMargins() {
        prefs["system_statusbar_dualrows_left_ratio"] = 7
        prefs["system_statusbar_dualrows_firstrow_horizmargin"] = true
        prefs["system_statusbar_dualrows_firstrow_horizmargin_left"] = 6
        prefs["system_statusbar_dualrows_firstrow_horizmargin_right"] = 3
        prefs["system_statusbar_netspeed_atsecondrow"] = true
        install()
        call("onFinishInflate")
        assertSame(left, clock.parent)
        assertSame(battery.parent, meter.parent)
        val a = contents.getChildAt(0)
        val b = contents.getChildAt(2)
        val original = a.lp
        measure()
        assertEquals(700, a.width)
        assertEquals(300, b.width)
        assertEquals(12, left.lp.marginStart)
        assertEquals(6, (status.parent as View).lp.marginEnd)
        original.marginStart = 2
        bar.mCurrentStatusBarType = 1
        call("updateCutoutLocation", bar, null)
        assertEquals(1f, a.lp.weight)
        assertEquals(1f, b.lp.weight)
        prefs["system_statusbar_dualrows_left_ratio"] = -1
        bar.mCurrentStatusBarType = 0
        repeat(2) { call("updateCutoutLocation", bar, null) }
        assertSame(original, a.lp)
        assertEquals(2, a.lp.marginStart)
        assertEquals(3f, a.lp.weight)
        assertEquals(7f, b.lp.weight)
    }

    @Test fun missingOrMismatchedNodesAndHostFailuresDoNotMutateTheTree() {
        install()
        val failure = IllegalStateException("host")
        assertSame(failure, assertThrows(IllegalStateException::class.java) { call("onFinishInflate", error = failure) })
        assertOriginal()
        bar.mBattery = null
        call("onFinishInflate")
        assertOriginal()
        bar.mBattery = clock
        call("onFinishInflate")
        assertOriginal()
        bar.mBattery = battery
        bar.mDripStatusBarNotificationIconArea = full
        call("onFinishInflate")
        assertOriginal()
    }

    @Test fun failedReplacementRestoresOriginalParametersAndAllowsRetry() {
        prefs["system_statusbar_dualrows_clock_span2rows"] = true
        prefs["system_statusbar_netspeed_atsecondrow"] = true
        install()
        val params = listOf(left, right, clock, meter, battery, status, privacy, drip, full).associateWith { it.layoutParams }
        failNextAdd = true
        call("onFinishInflate")
        assertOriginal()
        params.forEach { (view, lp) -> assertSame(lp, view.layoutParams) }
        call("onFinishInflate")
        assertSame(bar.mStatusBarLeftContainer, clock.parent)
    }

    @Test fun phoneClockStyleUsesTheSameInheritedViewAndRespectsAttachFailure() {
        prefs["system_statusbar_dualrows_clock_span2rows"] = true
        prefs["system_statusbar_clocktweak"] = true
        prefs["system_statusbar_clock_bold"] = true
        prefs["system_statusbar_clock_fixedcontent_width"] = 42
        XposedHelpers.setAdditionalInstanceField(clock, "clockName", "clock")
        install()
        call("onFinishInflate")
        val failure = IllegalStateException("attach")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            call("onAttachedToWindow", error = failure)
        })
        assertEquals(40, clock.lp.width)
        assertNotSame(Typeface.DEFAULT_BOLD, clock.typeface)
        repeat(2) { call("onAttachedToWindow") }
        assertSame(bar.mStatusBarLeftContainer, clock.parent)
        assertEquals(84, clock.lp.width)
        assertSame(Typeface.DEFAULT_BOLD, clock.typeface)
    }

    @Test fun initialCutoutAndUnchangedUpdatesDoNotTriggerRedundantLayout() {
        prefs["system_statusbar_dualrows_left_ratio"] = 6
        bar.mCurrentStatusBarType = 1
        install()
        call("onFinishInflate")
        measure()
        val start = contents.getChildAt(0)
        val end = contents.getChildAt(2)
        assertEquals(500, start.width)
        assertEquals(500, end.width)
        assertFalse(start.isLayoutRequested)
        call("updateCutoutLocation", bar, null)
        assertFalse(start.isLayoutRequested)
        assertFalse(end.isLayoutRequested)
        bar.mCurrentStatusBarType = 0
        val failure = IllegalArgumentException("cutout")
        assertSame(failure, assertThrows(IllegalArgumentException::class.java) {
            call("updateCutoutLocation", bar, null, error = failure)
        })
        assertEquals(1f, start.lp.weight)
        call("updateCutoutLocation", bar, null)
        measure()
        assertEquals(600, start.width)
        assertEquals(400, end.width)
    }

    private fun configureReadings(right: Boolean): DarkIconDispatcher {
        prefs["system_statusbar_dualrows"] = true
        prefs["system_statusbar_batterytempandcurrent"] = true
        prefs["system_statusbar_batterytempandcurrent_atright"] = right
        prefs["system_statusbar_batterytempandcurrent_fixedcontent_width"] = 42
        prefs["system_statusbar_showdevicetemperature"] = true
        prefs["system_statusbar_showdevicetemperature_atright"] = right
        XposedHelpers.setStaticIntField(SystemUIStatusBarHooks::class.java, "statusbarTextIconLayoutResId",
            R.layout.statusbar_text_icon)
        return DarkIconDispatcher().also { Dependency.setMock(DarkIconDispatcher::class.java, it) }
    }

    @Test fun directReadingsFollowAttachmentAndReleaseTheOriginalDispatcher() {
        val dispatcher = configureReadings(right = true)
        install()
        call("onFinishInflate")
        val row = battery.parent as ViewGroup
        assertEquals(3, row.childCount)
        val temp = row.getChildAt(0) as NetworkSpeedView
        val current = row.getChildAt(1) as NetworkSpeedView
        assertNotSame(temp.layoutParams, current.layoutParams)
        assertTrue(dispatcher.active.isEmpty())
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val root = FrameLayout(activity.get())
            activity.get().setContentView(root)
            root.addView(bar)
            assertEquals(listOf(temp, current), dispatcher.active)
            assertTrue(temp.blocked)
            SystemUIStatusBarHooks.updateDeviceInfoIcon(92, true, "35°")
            assertEquals("35°", temp.text.toString())
            assertFalse(temp.blocked)
            assertTrue(current.blocked)
            Dependency.clear()
            root.removeView(bar)
            assertEquals(listOf(temp, current), dispatcher.removed)
            assertTrue(dispatcher.active.isEmpty())
            SystemUIStatusBarHooks.updateDeviceInfoIcon(92, true, "36°")
            assertEquals("35°", temp.text.toString())
            root.addView(bar)
            assertEquals(listOf(temp, current), dispatcher.active)
            root.removeView(bar)
            assertEquals(4, dispatcher.removed.size)
        } finally {
            activity.pause().stop().destroy()
        }
    }

    @Test fun leftReadingsKeepAnchorGeometryAndFollowOnlyTheirOwningFragment() {
        configureReadings(right = false)
        install()
        call("onFinishInflate")
        val fragment = MiuiCollapsedStatusBarFragment().apply {
            mStatusBar = bar
            mDripNetworkSpeedSplitter = meter
        }
        val original = meter.layoutParams
        repeat(2) { call("initMiuiViewsOnViewCreated", fragment, bar) }
        val readings = left.children().filterIsInstance<NetworkSpeedView>().filterNot { it === meter }
        assertEquals(2, readings.size)
        assertEquals(25, meter.lp.width)
        assertSame(original, meter.layoutParams)
        assertNotSame(original, readings.first().layoutParams)
        assertNotSame(readings.first().layoutParams, readings.last().layoutParams)
        assertTrue(readings.last().lp.width > 25)
        call("hideSystemIconArea", fragment, true)
        assertTrue(readings.none { it.mVisibleByController })
        call("showSystemIconArea", MiuiCollapsedStatusBarFragment(), true)
        assertTrue(readings.none { it.mVisibleByController })
        call("showSystemIconArea", fragment, true)
        assertTrue(readings.all { it.mVisibleByController })
    }

    @Test fun installationFailureLeavesNoPendingCallbacks() {
        Hooks.failHook("onFinishInflate")
        install()
        assertTrue(Hooks.recordedHooks.isEmpty())
    }
}
