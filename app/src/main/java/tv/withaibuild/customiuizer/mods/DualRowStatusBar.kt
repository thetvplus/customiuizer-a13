package tv.withaibuild.customiuizer.mods

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.TextView
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.RuntimeFatality
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.utils.installHookGroup
import java.lang.reflect.Method
import kotlin.math.roundToInt

/** Phone status bar only. Each inflated bar owns its rows and all of their children. */
internal class DualRowStatusBar(private val loader: ClassLoader) {
    private val host = XposedHelpers.findClass("com.android.systemui.statusbar.phone.MiuiPhoneStatusBarView", loader)
    private val leftField = XposedHelpers.findField(host, "mStatusBarLeftContainer")
    private val rightField = XposedHelpers.findField(host, "mSystemIconArea")
    private val gapField = XposedHelpers.findField(host, "mCutoutSpace")
    private val typeField = XposedHelpers.findField(host, "mCurrentStatusBarType")
    private val clockField = XposedHelpers.findField(host, "mClock")
    private val fullField = XposedHelpers.findField(host, "mFullscreenStatusBarNotificationIconArea")
    private val dripField = XposedHelpers.findField(host, "mDripStatusBarNotificationIconArea")
    private val statusField = XposedHelpers.findField(host, "mStatusBarStatusIcons")
    private val batteryField = XposedHelpers.findField(host, "mBattery")
    private val meterField = XposedHelpers.findFieldIfExists(host, "mDripNetworkSpeedView")
    private val combinedField = XposedHelpers.findFieldIfExists(host, "mStatusBatteryContainer")

    private class Side(context: Context) : LinearLayout(context)
    private class SystemIcons(context: Context) : LinearLayout(context)

    fun install() {
        val hooks = mutableListOf<Pair<Method, MethodHook>>()
        val update = XposedHelpers.findMethodExactIfExists(host, "updateCutoutLocation", android.util.Pair::class.java)
            ?: host.getDeclaredMethod("updateCutoutLocation")
        hooks += update to object : MethodHook(-1000) {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                val bar = param.thisObject ?: return
                val left = leftField.get(bar) as? Side ?: return
                val right = rightField.get(bar) as? Side ?: return
                if (left.parent != null && left.parent === right.parent) applyWeights(bar, left, right)
            }
        }

        // HyperOS stores the original, concretely typed container for the mirror on attach.
        // Redirect only that argument. The controller owns both ends of its layout listener.
        if (combinedField != null) {
            val cachedStatus = XposedHelpers.findField(combinedField.type, "mStatusIcon")
            val mirror = XposedHelpers.findMethodExact(
                "com.android.systemui.statusbar.policy.FakeStatusBarViewControllerImpl", loader,
                "setStatusBarStatusIcons", View::class.java
            )
            hooks += mirror to object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    val old = param.getArg(0) as? ViewGroup ?: return
                    if (old.parent != null || !combinedField.type.isInstance(old)) return
                    val status = cachedStatus.get(old) as? View ?: return
                    val live = status.parent?.parent as? SystemIcons ?: return
                    if (live.id == old.id && live.parent != null) param.args[0] = live
                }
            }
        }
        hooks += host.getDeclaredMethod("onFinishInflate") to object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                mount(param.thisObject as? FrameLayout ?: return)
            }
        }
        installHookGroup(hooks)
    }

    private fun mount(bar: FrameLayout) {
        val left = leftField.get(bar) as? LinearLayout ?: return
        val right = rightField.get(bar) as? ViewGroup ?: return
        if (left is Side || right is Side || left.id == View.NO_ID || right.id == View.NO_ID) return
        val contents = left.parent as? LinearLayout ?: return
        if (contents.parent !== bar || contents.orientation != LinearLayout.HORIZONTAL ||
            contents.childCount != 3 || contents.getChildAt(0) !== left ||
            contents.getChildAt(1) !== gapField.get(bar) || contents.getChildAt(2) !== right) return
        val leftParams = left.layoutParams as? LayoutParams ?: return
        val rightParams = right.layoutParams as? LayoutParams ?: return
        val drip = dripField.get(bar) as? FrameLayout ?: return
        val full = fullField.get(bar) as? FrameLayout ?: return
        val status = statusField.get(bar) as? ViewGroup ?: return
        val battery = batteryField.get(bar) as? View ?: return
        val combined = status.parent as? ViewGroup ?: return
        if (drip.parent !== left || full.parent !== right || combined.parent !== right ||
            combined === full || combined.childCount != 2 || status === battery || battery.parent !== combined ||
            combined.id == View.NO_ID || (combinedField != null && combinedField.get(bar) !== combined)) return

        val prefs = MainModule.mPrefs
        val span = prefs.getBoolean("system_statusbar_dualrows_clock_span2rows")
        val clock = if (span) clockField.get(bar) as? TextView ?: return else null
        val meter = if (meterField != null && prefs.getBoolean("system_statusbar_netspeed_atsecondrow")) {
            meterField.get(bar) as? View ?: return
        } else null
        if (clock != null && clock.parent !== left) return
        if (meter != null && (meter.parent !== left || meter === clock || meter === drip)) return

        val context = bar.context
        val margins = prefs.getBoolean("system_statusbar_dualrows_firstrow_horizmargin")
        fun margin(side: String): Int {
            if (!margins) return 0
            val dp = prefs.getInt("system_statusbar_dualrows_firstrow_horizmargin_$side", 0).coerceIn(0, 40)
            return (dp * bar.resources.displayMetrics.density).roundToInt()
        }
        val start = Side(context).apply {
            id = left.id
            layoutParams = LayoutParams(leftParams)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
        }
        val end = Side(context).apply {
            id = right.id
            layoutParams = LayoutParams(rightParams)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        applyWeights(bar, start, end)
        val rows = if (span) LinearLayout(context) else start
        rows.orientation = LinearLayout.VERTICAL
        val notifications = FrameLayout(context)
        val icons = SystemIcons(context).apply {
            id = combined.id
            orientation = LinearLayout.VERTICAL
            visibility = combined.visibility
        }
        fun iconRow() = LinearLayout(context).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        fun rowParams() = LayoutParams(MATCH_PARENT, 0, 1f)
        val first = iconRow()
        val second = iconRow()
        icons.addView(first, rowParams().apply { marginEnd = margin("right") })
        icons.addView(second, rowParams())
        // Reserve the remaining space after the user switcher and privacy indicator.
        // Only system_icons is animated by CollapsedStatusBarFragment.
        val box = FrameLayout(context)
        box.addView(icons, FrameLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT, Gravity.END))
        val siblings = List(right.childCount, right::getChildAt)
        val moves = ArrayList<Move>()
        fun move(view: View, target: ViewGroup?, params: ViewGroup.LayoutParams = view.layoutParams) {
            val original = view.parent as ViewGroup
            moves += Move(view, original, original.indexOfChild(view), view.layoutParams)
            original.removeView(view)
            target?.addView(view, params)
        }

        try {
            if (clock != null) {
                move(clock, start)
                start.addView(rows, LayoutParams(0, MATCH_PARENT, 1f))
            }
            move(left, rows, rowParams().apply { if (!span) marginStart = margin("left") })
            rows.addView(notifications, rowParams())
            move(drip, notifications, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            move(full, notifications, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            for (child in siblings) {
                when (child) {
                    full -> continue
                    combined -> {
                        move(child, null)
                        end.addView(box, LayoutParams(0, MATCH_PARENT, 1f))
                    }
                    else -> move(child, end, child.linearParams())
                }
            }
            move(status, first, status.linearParams())
            if (meter != null) move(meter, second)
            move(battery, second, battery.linearParams())
            move(right, null)
            left.id = View.NO_ID
            contents.addView(start, 0)
            contents.addView(end)
            leftField.set(bar, start)
            rightField.set(bar, end)
        } catch (failure: Throwable) {
            RuntimeFatality.throwIfFatal(failure)
            ModuleHelper.guarded { leftField.set(bar, left) }
            ModuleHelper.guarded { rightField.set(bar, right) }
            left.id = start.id
            ModuleHelper.guarded { contents.removeView(start) }
            ModuleHelper.guarded { contents.removeView(end) }
            for (move in moves.asReversed()) ModuleHelper.guarded { move.restore() }
            throw failure
        }
        ModuleHelper.guarded("Dual row readings") { SystemUIStatusBarHooks.addDeviceInfoIcons(second, loader) }
    }

    private class Move(val view: View, val parent: ViewGroup, val index: Int, val params: ViewGroup.LayoutParams) {
        fun restore() {
            if (view.parent === parent && parent.indexOfChild(view) == index) return
            (view.parent as? ViewGroup)?.removeView(view)
            parent.addView(view, index, params)
        }
    }

    private fun View.linearParams() = when (val lp = layoutParams) {
        is ViewGroup.MarginLayoutParams -> LayoutParams(lp) // Preserve the privacy indicator’s start margin.
        else -> LayoutParams(lp)
    }

    private fun applyWeights(bar: Any, left: Side, right: Side) {
        val weights = if (typeField.getInt(bar) == 0) {
            SystemUIStatusBarHooks.resolveDualRowsCutoutWeights(
                MainModule.mPrefs.getInt("system_statusbar_dualrows_left_ratio", 4)
            )
        } else null
        setWeight(left, weights?.first ?: 1f)
        setWeight(right, weights?.second ?: 1f)
    }

    private fun setWeight(side: Side, weight: Float) {
        val params = side.layoutParams as? LayoutParams ?: return
        if (params.width == 0 && params.weight == weight) return
        params.width = 0
        params.weight = weight
        side.requestLayout()
    }
}
