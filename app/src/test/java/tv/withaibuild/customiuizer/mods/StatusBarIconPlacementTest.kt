package tv.withaibuild.customiuizer.mods

import android.app.Application
import android.view.View
import android.widget.FrameLayout
import com.android.systemui.Dependency
import com.android.systemui.statusbar.phone.MiuiCollapsedStatusBarFragment
import com.android.systemui.statusbar.phone.MiuiDripLeftStatusBarIconControllerImpl as Left
import com.android.systemui.statusbar.phone.MiuiEndIconManager
import com.android.systemui.statusbar.phone.MiuiIconManagerUtils
import com.android.systemui.statusbar.phone.MiuiPhoneStatusBarView
import com.android.systemui.statusbar.phone.StatusBarIconController.IconManager
import com.android.systemui.statusbar.phone.StatusBarIconControllerImpl as Right
import com.android.systemui.statusbar.phone.StatusBarIconList
import com.android.systemui.statusbar.phone.StatusBarSignalPolicy
import com.android.systemui.statusbar.views.MiuiStatusIconContainer
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface as Hooks
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class StatusBarIconPlacementTest {
    private val loader = javaClass.classLoader!!
    private val prefs = PrefMap<String, Any>()
    private val left = Left()
    private val right = Right()
    private val native = arrayOf("alarm_clock", "vpn", "no_sim", "mobile", "demo_mobile", "airplane", "hotspot",
        "slave_wifi", "wifi", "demo_wifi")
    private val drip = arrayOf("zen", "volume", "alarm_clock", "nfc", "headset")
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun prepare() {
        Hooks.reset()
        XposedHelpers.moduleInst = Hooks.create()
        MainModule.mPrefs = prefs
        Dependency.setMock(Left::class.java, left)
    }

    @After fun release() {
        Dependency.clear()
        Hooks.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
    }

    private fun install(vararg keys: String, hasLeft: Boolean = true, dual: Boolean = false) {
        val host = if (hasLeft) loader else object : ClassLoader(loader) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> {
                if (name == Left::class.java.name || name == MiuiEndIconManager::class.java.name) {
                    throw ClassNotFoundException(name)
                }
                return super.loadClass(name, resolve)
            }
        }
        val ready = Proxy.newProxyInstance(loader, arrayOf(PackageReadyParam::class.java)) { _, method, _ ->
            when (method.name) {
                "getClassLoader" -> host
                "getPackageName", "getProcessName" -> "com.android.systemui"
                else -> null
            }
        } as PackageReadyParam
        for (key in keys) prefs["system_statusbar$key"] = true
        StatusBarIconPlacement.install(host, prefs)
        if (dual) SystemUIStatusBarHooks.DualRowSignalHook(ready)
    }

    private fun invoke(type: Class<*>, name: String, owner: Any, vararg args: Any?, failure: Throwable? = null): FakeChain {
        val record = Hooks.findHook(type.name, name) ?: error("Missing ${type.name}.$name")
        return FakeChain(record.executable, owner, args.asList(), null, failure).also { record.hook.intercept(it) }
    }

    private fun slots(owner: StatusBarIconList, input: Array<String>): List<*> {
        val type = StatusBarIconList::class.java
        val before = input.clone()
        val chain = invoke(type, type.name, owner, input)
        assertEquals(1, chain.proceedCount)
        assertArrayEquals(before, input)
        return ((chain.proceedArgs?.get(0) ?: input) as Array<*>).toList()
    }

    private fun blocks(manager: IconManager, original: List<String>): List<*> {
        val before = original.toList()
        val chain = invoke(IconManager::class.java, "setBlockList", manager, original)
        assertEquals(1, chain.proceedCount)
        assertEquals(before, original)
        return (chain.proceedArgs?.get(0) ?: original) as List<*>
    }

    @Test fun missingLeftDoesNotInstallAnyLeftWorkOrSuppressNativeVisibility() {
        install("icons_wifi_mobile_atleft", "_alarm_atleft", "_sound_atleft", "_dnd_atleft",
            "_gps_atleft", "_netspeed_atleft", hasLeft = false)
        assertTrue(Hooks.recordedHooks.isEmpty())
    }

    @Test fun missingLeftKeepsDualSimProjectionOnTheOrdinaryController() {
        install("icons_wifi_mobile_atleft", hasLeft = false, dual = true)
        val items = mutableListOf<Any>()
        val chain = invoke(Right::class.java, "setMobileIcons", right, "mobile", items)
        assertEquals(1, chain.proceedCount)
        assertNull(chain.proceedArgs)
    }

    @Test fun swapUsesTheSuppliedArrayWithoutApplicationStartupOrAnAssumedSlotSet() {
        install("icons_swap_wifi_mobile", "icons_wifi_mobile_atleft", hasLeft = false)
        val slots = arrayOf("hotspot", "wireless_headset", "airplane", "hd", "mobile", "vpn", "wifi")
        val expected = listOf("wireless_headset", "vpn", "hotspot", "wifi", "hd", "mobile", "airplane")
        assertEquals(expected, slots(right, slots))
        assertEquals(expected, slots(right, expected.toTypedArray()))
        assertEquals(slots.toList(), slots(StatusBarIconList(slots), slots))
        assertEquals(listOf("mobile", "clock"), slots(right, arrayOf("mobile", "clock")))
        assertEquals(listOf("wifi", "wifi", "mobile"), slots(right, arrayOf("wifi", "wifi", "mobile")))
    }

    @Test fun leftSlotsAreScopedToTheLeftControllerAndNeverSynthesiseUnsupportedSignals() {
        install("icons_wifi_mobile_atleft", "_gps_atleft")
        assertEquals(native.toList(), slots(right, native))
        val expected = native.drop(2) + drip + "location"
        assertEquals(expected, slots(left, drip))
        assertEquals(expected, slots(left, expected.toTypedArray()))
        assertEquals(drip.toList(), slots(StatusBarIconList(drip), drip))
    }

    @Test fun moveRoutesOnlySignalSlotsIncludingSubscriptionCleanupAndKeepsVpnAndEthernetOnRight() {
        install("icons_wifi_mobile_atleft", "icons_swap_wifi_mobile")
        slots(right, native)
        assertEquals(listOf("hotspot", "slave_wifi", "wifi", "demo_wifi", "no_sim", "mobile", "demo_mobile",
            "airplane") + drip, slots(left, drip))
        val items = mutableListOf("first", "second")
        val state = StatusBarSignalPolicy.WifiIconState(6, true)
        fun call(method: String, vararg args: Any?) = invoke(Right::class.java, method, right, *args).proceedCount
        assertEquals(0, call("setIcon", "hotspot", 9, null))
        assertEquals(0, call("setIconVisibility", "no_sim", false))
        assertEquals(0, call("setSignalIcon", "wifi", state))
        assertEquals(0, call("setMobileIcons", "mobile", items))
        assertEquals(0, call("removeAllIconsForSlot", "mobile"))
        assertEquals(1, call("setIcon", "vpn", 7, "VPN"))
        assertEquals(1, call("setIconVisibility", "ethernet", true))
        assertEquals(1, call("setIconVisibility", "location", true))
        assertEquals(1, call("removeAllIconsForSlot", "vpn"))
        assertEquals(1, call("setIconVisibility", "hd", true))
        assertEquals(listOf(listOf("hotspot", 9, null), listOf("no_sim", false), listOf("wifi", state),
            listOf("mobile", items), listOf("mobile")), left.calls)
    }

    @Test fun unavailableDependencyPreservesNativeCallAndHostErrorsAreNeverRetried() {
        install("icons_wifi_mobile_atleft")
        slots(right, native)
        slots(left, drip)
        Dependency.setMock(Left::class.java, null)
        val items = mutableListOf("first", "second")
        val method = "setMobileIcons"
        assertEquals(1, invoke(Right::class.java, method, right, "mobile", items).proceedCount)
        Dependency.setMock(Left::class.java, left)
        val error = IllegalArgumentException("host failure")
        left.failure = error
        val record = Hooks.findHook(Right::class.java.name, method)!!
        val chain = FakeChain(record.executable, right, listOf("mobile", items), null, null)
        assertSame(error, assertThrows(IllegalArgumentException::class.java) { record.hook.intercept(chain) })
        assertEquals(0, chain.proceedCount)
        assertEquals(1, left.calls.size)
    }

    @Test fun failedSignalInstallLeavesSwapUsableWithoutHalfMovingTheIcons() {
        Hooks.failHook("setSignalIcon")
        install("icons_wifi_mobile_atleft", "icons_swap_wifi_mobile")
        assertEquals(native.size, slots(right, native).size)
        assertEquals("demo_wifi", slots(right, native)[5])
        assertEquals(drip.toList(), slots(left, drip))
        assertNull(Hooks.findHook(Right::class.java.name, "setMobileIcons"))
        assertNull(Hooks.findHook(Right::class.java.name, "setIcon"))
        assertNull(Hooks.findHook(Right::class.java.name, "setIconVisibility"))
    }

    @Test fun rightPinWinsConflictsAndOnlyKnownBlockListsAreCopied() {
        install("_alarm_atleft", "_alarm_atright", "_sound_atleft", "_netspeed_atright", "_netspeed_atleft")
        val rightManager = MiuiEndIconManager(FrameLayout(app))
        val full = MiuiEndIconManager.RIGHT_BLOCK_LIST
        val simple = MiuiEndIconManager.SIMPLIFY_BLOCK_LIST
        assertEquals(listOf("zen", "volume", "nfc", "headset"), blocks(rightManager, full))
        assertEquals(listOf("nfc", "volume"), blocks(rightManager, simple))
        assertEquals(full, blocks(rightManager, full.toList()))
        assertEquals(listOf("nfc"), blocks(IconManager(FrameLayout(app)), simple))
        assertNull(Hooks.findHook(Right::class.java.name, "setIconVisibility"))
        val bar = MiuiPhoneStatusBarView().apply { mCurrentStatusBarType = 1 }
        invoke(bar.javaClass, "updateCutoutLocation", bar, null)
        assertTrue(bar.mDripNetworkSpeedView.blocked)
    }

    @Test fun hyperOsPinUsesBothConsumersWithoutMutatingSharedData() {
        install("_alarm_atright", "_sound_atleft", "_headset_atright", hasLeft = false)
        val source = MiuiIconManagerUtils.RIGHT_BLOCK_LIST
        val container = MiuiStatusIconContainer()
        val chain = invoke(container.javaClass, "setIgnoredSlots", container, source)
        assertEquals(listOf("nfc"), chain.proceedArgs!![0])
        assertEquals(listOf("nfc"), blocks(IconManager(FrameLayout(app)), source))
        assertEquals(listOf("nfc", "headset", "alarm_clock"), source)
        assertNull(invoke(container.javaClass, "setIgnoredSlots", container, source.toList()).proceedArgs)
    }

    @Test fun onlyCurrentGroupRefreshesOnCutoutTransitionsAndHostFailureIsPreserved() {
        install("_alarm_atleft", "_dnd_atright", "_netspeed_atleft", "_gps_atleft")
        slots(left, drip)
        val area = FrameLayout(app).apply { visibility = View.GONE }
        val manager = IconManager(FrameLayout(app).also(area::addView))
        val other = IconManager(FrameLayout(app))
        left.mIconGroups.addAll(listOf(other, manager))
        val bar = MiuiPhoneStatusBarView().apply { mDripStatusBarLeftStatusIconArea = area }
        val fragment = MiuiCollapsedStatusBarFragment().apply { mStatusBar = bar }
        invoke(fragment.javaClass, "initMiuiViewsOnViewCreated", fragment, area)
        assertEquals(listOf("zen", "volume", "nfc", "headset"), manager.mBlockList)
        assertEquals(0, other.updates)
        assertEquals(1, left.refreshes)
        fun update(failure: Throwable? = null) = invoke(bar.javaClass, "updateCutoutLocation", bar, null, failure = failure)
        update()
        assertEquals(View.VISIBLE, area.visibility)
        assertFalse(bar.mDripNetworkSpeedView.blocked)
        assertEquals(1, manager.updates)
        bar.mCurrentStatusBarType = 1
        val failure = IllegalArgumentException("cutout")
        assertSame(failure, assertThrows(IllegalArgumentException::class.java) { update(failure) })
        assertEquals(1, manager.updates)
        manager.mController = left
        update()
        assertEquals(listOf("zen"), manager.mBlockList)
        assertEquals(2, left.refreshes)
        left.mIconGroups.remove(manager)
        bar.mCurrentStatusBarType = 0
        update()
        assertEquals(2, manager.updates)
        assertEquals(0, other.updates)
        assertEquals(0, invoke(Right::class.java, "setIconVisibility", right, "location", true).proceedCount)
        assertEquals(listOf("location", true), left.calls.single())
    }

    @Test fun zeusEmptyListAppliesOnlyToThePhoneAndTheHostVisibilityRemainsIntact() {
        install("_alarm_atleft", "_sound_atleft", "_dnd_atleft")
        val simple = java.util.Collections.emptyList<String>()
        val manager = MiuiEndIconManager(FrameLayout(app))
        assertEquals(listOf("alarm_clock", "volume", "zen"), blocks(manager, simple))
        assertSame(simple, blocks(IconManager(FrameLayout(app)), simple))
        assertTrue(simple.isEmpty())
        assertNull(Hooks.findHook(Right::class.java.name, "setIconVisibility"))
        assertNull(Hooks.findHook(Left::class.java.name, "setIconVisibility"))
    }

    @Test fun secondRowTakesPrecedenceAndKeepsNativeSpeedUpdates() {
        install("_dualrows", "_netspeed_atsecondrow", "_netspeed_atright")
        val bar = MiuiPhoneStatusBarView()
        bar.mDripNetworkSpeedView.blocked = true
        invoke(bar.javaClass, "updateCutoutLocation", bar, null)
        assertFalse(bar.mDripNetworkSpeedView.blocked)
        assertEquals(listOf("nfc", "network_speed"),
            blocks(MiuiEndIconManager(FrameLayout(app)), MiuiEndIconManager.SIMPLIFY_BLOCK_LIST))
        assertTrue(Hooks.recordedHooks.none { it.executable.name == "setVisibilityByController" })
    }

    @Test fun layoutHookFailureLeavesNoMovingOrFilteringHooks() {
        Hooks.failHook("updateCutoutLocation")
        install("icons_wifi_mobile_atleft", "_sound_atleft")
        assertTrue(Hooks.recordedHooks.isEmpty())
    }

    @Test fun ordinaryProjectionRunsBeforeForwardingAndAHostFailureStaysOnItsOriginalPath() {
        install("icons_wifi_mobile_atleft", dual = true)
        slots(right, native)
        slots(left, drip)
        val hooks = Hooks.recordedHooks.filter {
            it.executable.declaringClass == Right::class.java && it.executable.name == "setMobileIcons"
        }.sortedByDescending { it.hook.mPriority }
        assertEquals(2, hooks.size)
        assertTrue(hooks[0].hook.mPriority > hooks[1].hook.mPriority)
        val items = mutableListOf("one", "two")
        val args = listOf("mobile", items)
        val forwarding = FakeChain(hooks.last().executable, right, args, null, null)
        val projection = object : FakeChain(hooks.first().executable, right, args, null, null) {
            override fun callHost(receiver: Any?, actual: List<Any?>): Any? {
                assertSame(items, actual[1])
                return hooks.last().hook.intercept(forwarding)
            }
        }
        hooks.first().hook.intercept(projection)
        assertEquals(1, projection.proceedCount)
        assertEquals(0, forwarding.proceedCount)
        assertSame(items, left.calls.single()[1])
        val failure = IllegalStateException("ordinary controller")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            invoke(Right::class.java, "setIcon", right, "vpn", 7, "VPN", failure = failure)
        })
        assertEquals(1, left.calls.size)
    }

    @Test fun missingDestinationDoesNotHideTheSourceAndAStaleGroupCannotReopenTheArea() {
        install("_alarm_atleft", "_dnd_atleft")
        slots(left, drip)
        Dependency.setMock(Left::class.java, null)
        val simple = MiuiEndIconManager.SIMPLIFY_BLOCK_LIST
        assertSame(simple, blocks(MiuiEndIconManager(FrameLayout(app)), simple))
        val bar = MiuiPhoneStatusBarView()
        val area = FrameLayout(app).apply { visibility = View.GONE }
        bar.mDripStatusBarLeftStatusIconArea = area
        Dependency.setMock(Left::class.java, left)
        left.mIconGroups += IconManager(FrameLayout(app))
        invoke(bar.javaClass, "updateCutoutLocation", bar, null)
        assertEquals(View.GONE, area.visibility)
        assertEquals(0, left.refreshes)
    }
}
