package tv.withaibuild.customiuizer.mods

import android.util.Pair as AndroidPair
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedInterface
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.utils.installHookGroup
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.Collections

/** One SystemUI installation. Only the MIUI 14 layout has a second icon controller. */
internal class StatusBarIconPlacement private constructor(private val loader: ClassLoader, prefs: PrefMap<String, Any>) {
    private val swap = prefs.getBoolean("system_statusbaricons_swap_wifi_mobile")
    private val left = XposedHelpers.findClassIfExists(PHONE + "MiuiDripLeftStatusBarIconControllerImpl", loader)
    private val moveSignals = left != null && prefs.getBoolean("system_statusbaricons_wifi_mobile_atleft")
    private val secondRow = left != null && prefs.getBoolean("system_statusbar_dualrows") &&
        prefs.getBoolean("system_statusbar_netspeed_atsecondrow")
    private val pinned = buildSet {
        if (!secondRow && prefs.getBoolean("system_statusbar_netspeed_atright")) add("network_speed")
        if (prefs.getBoolean("system_statusbar_alarm_atright")) add("alarm_clock")
        if (prefs.getBoolean("system_statusbar_sound_atright")) add("volume")
        if (prefs.getBoolean("system_statusbar_dnd_atright")) add("zen")
        if (prefs.getBoolean("system_statusbar_nfc_atright")) add("nfc")
        if (prefs.getBoolean("system_statusbar_btbattery_atright")) add("bluetooth_handsfree_battery")
        if (prefs.getBoolean("system_statusbar_headset_atright")) add("headset")
        if (prefs.getBoolean("system_statusbar_vpn_atright")) add("vpn")
    }

    // The two independent checkboxes can both be set, including by an old backup.
    private val mirrored = if (left == null) emptySet() else buildSet {
        if (prefs.getBoolean("system_statusbar_alarm_atleft")) add("alarm_clock")
        if (prefs.getBoolean("system_statusbar_sound_atleft")) add("volume")
        if (prefs.getBoolean("system_statusbar_dnd_atleft")) add("zen")
        if (secondRow || prefs.getBoolean("system_statusbar_netspeed_atleft")) add("network_speed")
    } - pinned
    private val pinnedLeft = pinned.filter { it in MIRRORED_ICONS }
    private val moveLocation = left != null && prefs.getBoolean("system_statusbar_gps_atleft")
    private val showLeft = moveSignals || moveLocation || mirrored.any { it != "network_speed" }
    private val speed = "network_speed" in pinned || "network_speed" in mirrored
    private val signalOrder = if (swap) WIFI + MOBILE else MOBILE + WIFI

    @Volatile private var leftInstalled = false
    @Volatile private var nativeSignals: List<String>? = null
    @Volatile private var hiddenLeft: List<String> = emptyList()

    private fun install() {
        if (!swap && pinned.isEmpty() && !showLeft && !speed) return
        val slots = if (swap || showLeft) {
            val right = XposedHelpers.findClass(RIGHT, loader)
            ModuleHelper.findAndHookConstructor(PHONE + "StatusBarIconList", loader, Array<String>::class.java,
                object : MethodHook() {
                    override fun before(param: BeforeHookCallback) {
                        val input = Array<String>::class.java.cast(param.getArg(0)) ?: return
                        val output = when (param.thisObject?.javaClass) {
                            right -> rightSlots(input)
                            left -> if (leftInstalled) leftSlots(input) else return
                            else -> return
                        }
                        if (!input.contentEquals(output)) param.args[0] = output
                    }
                }) ?: return
        } else null

        try {
            val hooks = mutableListOf<Pair<Method, MethodHook>>()
            if (pinned.isNotEmpty() || mirrored.isNotEmpty()) addRightFilters(hooks)
            if (left != null && (showLeft || speed || pinnedLeft.isNotEmpty())) {
                addLeftLayout(hooks, left)
                if (moveSignals || moveLocation) addForwarding(hooks, left)
            }
            installHookGroup(hooks)
            leftInstalled = showLeft
        } finally {
            // A standalone swap never depends on routing or the presence of a second controller.
            if (!leftInstalled && !swap) slots?.unhook()
        }
    }

    private fun rightSlots(input: Array<String>): Array<String> {
        if (!swap && !moveSignals) return input
        val ordered = signalOrder.filter { it in input }
        val valid = "mobile" in ordered && "wifi" in ordered && input.count { it in signalOrder } == ordered.size
        if (moveSignals) nativeSignals = if (valid) ordered else emptyList()
        if (!swap || !valid) return input
        return (input.filterNot { it in signalOrder } + ordered).toTypedArray()
    }

    private fun leftSlots(input: Array<String>): Array<String> {
        // The left controller receives config_drip_left_statusBarIcons, a different array.
        val signals = if (moveSignals) nativeSignals ?: configuredSignals() else emptyList()
        val native = input.filterNot { it in signals || (moveLocation && it == "location") }
        hiddenLeft = native.filterNot { it in mirrored }
        return buildList {
            addAll(signals)
            addAll(native)
            if (moveLocation) add("location")
        }.toTypedArray()
    }

    private fun configuredSignals(): List<String> {
        val resources = ModuleHelper.findContext()?.resources ?: return emptyList()
        val id = resources.getIdentifier("config_statusBarIcons", "array", "com.android.systemui")
        if (id == 0) return emptyList()
        val slots = resources.getStringArray(id)
        return signalOrder.filter { it in slots }
    }

    private fun addRightFilters(hooks: MutableList<Pair<Method, MethodHook>>) {
        val manager = XposedHelpers.findClass(PHONE + "StatusBarIconController\$IconManager", loader)
        val managerName = if (left == null) "MiuiIconManagerUtils" else "MiuiEndIconManager"
        val config = XposedHelpers.findClass(PHONE + managerName, loader)
        val full = XposedHelpers.findField(config, "RIGHT_BLOCK_LIST")
        val simple = if (left == null) null else XposedHelpers.findFieldIfExists(config, "SIMPLIFY_BLOCK_LIST")
        val dependency = if (mirrored.isEmpty()) null else dependencyGetter()
        val filter = object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val input = param.getArg(0) as? List<*> ?: return
                val phone = config.isInstance(param.thisObject)
                // zeus passes Collections.EMPTY_LIST instead of SIMPLIFY_BLOCK_LIST.
                if (input !== full.get(null) && !(phone && (input === simple?.get(null) ||
                    input === Collections.EMPTY_LIST))) return
                // Keyguard and the control center share the lists but have no left phone group.
                val hide = if (phone && dependency != null && left?.isInstance(dependency.invoke(null, left)) == true) {
                    mirrored
                } else emptySet()
                if (input.none { it in pinned } && hide.all { it in input }) return
                val copy = input.filterNot { it in pinned }.toMutableList()
                for (slot in hide) if (slot !in copy) copy.add(slot)
                param.args[0] = copy
            }
        }
        hooks += manager.voidMethod("setBlockList", List::class.java) to filter
        if (left == null) {
            val container = XposedHelpers.findClass(VIEWS + "MiuiStatusIconContainer", loader)
            hooks += container.voidMethod("setIgnoredSlots", List::class.java) to filter
        }
    }

    private fun addLeftLayout(hooks: MutableList<Pair<Method, MethodHook>>, controller: Class<*>) {
        val barClass = XposedHelpers.findClass(PHONE + "MiuiPhoneStatusBarView", loader)
        val type = XposedHelpers.findField(barClass, "mCurrentStatusBarType")
        val meter = if (speed) XposedHelpers.findField(barClass, "mDripNetworkSpeedView") else null
        val blockMeter = meter?.type?.voidMethod("setBlocked", Boolean::class.javaPrimitiveType!!)
        val area = XposedHelpers.findField(barClass, "mDripStatusBarLeftStatusIconArea")
        val groups = XposedHelpers.findField(controller, "mIconGroups")
        val manager = XposedHelpers.findClass(PHONE + "StatusBarIconController\$IconManager", loader)
        val group = XposedHelpers.findField(manager, "mGroup")
        val blocks = XposedHelpers.findField(manager, "mBlockList")
        val setBlocks = manager.voidMethod("setBlockList", List::class.java)
        val refresh = XposedHelpers.findMethodExactIfExists(controller, "refreshIconGroup", manager)
        val owner = XposedHelpers.findFieldIfExists(manager, "mController")
        val dependency = dependencyGetter()

        fun update(bar: Any) {
            val drip = type.getInt(bar) == 1
            meter?.get(bar)?.let { blockMeter?.invoke(it, "network_speed" in pinned) }
            if (!showLeft && pinnedLeft.isEmpty()) return
            val container = area.get(bar) as? View ?: return
            val current = dependency.invoke(null, controller) ?: return
            val attached = groups.get(current) as? List<*> ?: return
            // SystemUI adds and removes these groups with the fragment. Never retain a view or manager.
            val target = attached.firstOrNull {
                manager.isInstance(it) && (group.get(it) as? ViewGroup)?.parent === container
            } ?: return
            if (!drip && showLeft && container.visibility != View.VISIBLE) container.visibility = View.VISIBLE
            val blocked = if (drip || !showLeft) pinnedLeft else hiddenLeft
            if (blocks.get(target) == blocked) return
            setBlocks.invoke(target, blocked)
            // fuxi refreshes its children inline. On xaga/zeus the left controller may be unbound.
            if (refresh != null && owner?.get(target) == null) refresh.invoke(current, target)
        }

        val fragment = XposedHelpers.findClass(PHONE + "MiuiCollapsedStatusBarFragment", loader)
        val statusBar = XposedHelpers.findField(fragment, "mStatusBar")
        hooks += fragment.voidMethod("initMiuiViewsOnViewCreated", View::class.java) to object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                update(statusBar.get(param.thisObject) ?: return)
            }
        }
        hooks += barClass.voidMethod("updateCutoutLocation", AndroidPair::class.java) to object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                update(param.thisObject ?: return)
            }
        }
    }

    private fun addForwarding(hooks: MutableList<Pair<Method, MethodHook>>, controller: Class<*>) {
        val right = XposedHelpers.findClass(RIGHT, loader)
        val dependency = dependencyGetter()
        // The signal policy also owns VPN and Ethernet. Keep its controller and route only selected slots.
        fun route(name: String, vararg types: Class<*>) {
            val source = right.voidMethod(name, String::class.java, *types)
            val target = controller.voidMethod(name, String::class.java, *types)
            // Run after the ordinary dual-SIM projection and visibility filters.
            hooks += source to object : MethodHook(XposedInterface.PRIORITY_DEFAULT - 1) {
                override fun before(param: BeforeHookCallback) {
                    val slot = param.getArg(0) as? String ?: return
                    if (!(moveLocation && slot == "location") && nativeSignals?.contains(slot) != true) return
                    val destination = dependency.invoke(null, controller)
                    if (!controller.isInstance(destination)) return
                    try {
                        when (param.getArgsCount()) {
                            1 -> target.invoke(destination, slot)
                            2 -> target.invoke(destination, slot, param.getArg(1))
                            3 -> target.invoke(destination, slot, param.getArg(1), param.getArg(2))
                            else -> return
                        }
                        param.returnAndSkip(null)
                    } catch (e: InvocationTargetException) {
                        // Both mobile controllers reverse their input. Never replay a failed host call.
                        param.throwAndSkip(e.targetException)
                    }
                }
            }
        }
        route("setIcon", Int::class.javaPrimitiveType!!, CharSequence::class.java)
        route("setIconVisibility", Boolean::class.javaPrimitiveType!!)
        if (moveSignals) {
            route("setMobileIcons", List::class.java)
            route("setSignalIcon", XposedHelpers.findClass(PHONE + "StatusBarSignalPolicy\$WifiIconState", loader))
            route("removeAllIconsForSlot")
        }
    }

    private fun dependencyGetter() = XposedHelpers.findMethodExact(
        "com.android.systemui.Dependency", loader, "get", Class::class.java
    )

    private fun Class<*>.voidMethod(name: String, vararg types: Class<*>): Method =
        XposedHelpers.findMethodExact(this, name, *types).also { require(it.returnType == Void.TYPE) }

    companion object {
        fun install(loader: ClassLoader, prefs: PrefMap<String, Any>) {
            ModuleHelper.guarded("Status bar icon placement") { StatusBarIconPlacement(loader, prefs).install() }
        }

        private const val PHONE = "com.android.systemui.statusbar.phone."
        private const val VIEWS = "com.android.systemui.statusbar.views."
        const val RIGHT = PHONE + "StatusBarIconControllerImpl"
        private val WIFI = listOf("hotspot", "slave_wifi", "wifi", "demo_wifi")
        private val MOBILE = listOf("no_sim", "hd", "mobile", "demo_mobile", "airplane")
        private val MIRRORED_ICONS = setOf("alarm_clock", "volume", "zen", "nfc", "headset")
    }
}
