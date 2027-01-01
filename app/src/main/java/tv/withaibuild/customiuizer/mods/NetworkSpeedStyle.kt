package tv.withaibuild.customiuizer.mods

import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ResourceHooks
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.utils.installHookGroup

internal object NetworkSpeedStyle {
    private val holderTag = ResourceHooks.getFakeResId("net_speed_view_holder")
    internal const val STATUS_BAR_CLOCK_TEXT_APPEARANCE = "TextAppearance.StatusBar.Clock"

    fun install(view: Class<*>) {
        val split = LinearLayout::class.java.isAssignableFrom(view)
        if (!split && !TextView::class.java.isAssignableFrom(view)) return
        val number = if (split) XposedHelpers.findFieldIfExists(view, "mNetworkSpeedNumberText") ?: return else null
        val unit = if (split) XposedHelpers.findFieldIfExists(view, "mNetworkSpeedUnitText") ?: return else null
        val text = String::class.java
        val setter = if (split) XposedHelpers.findMethodExactIfExists(view, "setNetworkSpeed", text, text)
            else XposedHelpers.findMethodExactIfExists(view, "setNetworkSpeed", text)
        if (setter?.returnType != Void.TYPE) return
        val density = XposedHelpers.findMethodExactIfExists(view, "onDensityOrFontScaleChanged")
        val bind = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                val meter = param.thisObject as? View ?: return
                if (meter.tag == "slot_text_icon" || SystemUIStatusBarHooks.isReadingView(meter)) return
                val reset = param.member == density
                var holder = meter.getTag(holderTag) as? Holder
                if (holder == null) {
                    // The ROM sets the text before showing the view. XML children and layout params
                    // are available here, unlike in a constructor or a delayed callback.
                    if (reset || (param.getArg(0) as? String).isNullOrEmpty()) return
                    holder = if (number != null && unit != null) {
                        Holder(number.get(meter) as? TextView ?: return, unit.get(meter) as? TextView ?: return)
                    } else Holder(meter as? TextView ?: return, null)
                    meter.setTag(holderTag, holder)
                }
                val value = if (reset) null else param.getArg(0) as? String
                val multiline = if (value.isNullOrEmpty()) holder.twoRows else '\n' in value
                if (!holder.styled || reset || multiline != holder.twoRows) holder.style(multiline)
                holder.applyWidthAndBold(meter)
            }
        }
        val hooks = mutableListOf(setter to bind)
        if (density?.returnType == Void.TYPE) hooks.add(density to bind)
        installHookGroup(hooks)
    }

    private class Holder(val number: TextView, val unit: TextView?) {
        private val numberFont = NetSpeedTypefaceHelper.State()
        private val unitFont = if (unit != null) NetSpeedTypefaceHelper.State() else null
        private val unitVisibility = unit?.visibility ?: View.GONE
        private val initialSize = number.textSize
        private val initialMaxLines = number.maxLines
        private var width = 0
        var styled = false
        var twoRows = false

        fun applyWidthAndBold(meter: View) {
            val lp = meter.layoutParams
            if (lp != null && width > 0 && lp.width != width) {
                lp.width = width
                meter.layoutParams = lp
            }
            val bold = MainModule.mPrefs.getBoolean("system_netspeed_bold")
            if (bold || numberFont.lastDesiredBold) {
                NetSpeedTypefaceHelper.apply(number, bold, numberFont)
                if (unit != null && unitFont != null) NetSpeedTypefaceHelper.apply(unit, bold, unitFont)
            }
        }

        fun style(dual: Boolean) {
            val prefs = MainModule.mPrefs
            val density = number.resources.displayMetrics.density
            val fixed = prefs.getInt("system_netspeed_fixedcontent_width", 10)
            width = if (fixed in 11..120) (density * fixed).toInt() else 0
            if (prefs.getBoolean("system_netspeed_use_clock_style")) {
                val style = number.resources.getIdentifier(STATUS_BAR_CLOCK_TEXT_APPEARANCE, "style", "com.android.systemui")
                if (style != 0) {
                    number.setTextAppearance(style)
                    unit?.setTextAppearance(style)
                }
            }
            var size = prefs.getInt("system_netspeed_fontsize", 13).coerceIn(13, 40)
            if (dual) {
                if (size > 23 || size == 13) size = 16
                number.setSingleLine(false)
                number.maxLines = 2
                number.setLineSpacing(0f, resolveNetSpeedLineSpacing(size, prefs.getInt("system_netspeed_rowspacing", 100)))
                unit?.visibility = View.GONE
            } else {
                if (twoRows) {
                    unit?.visibility = unitVisibility
                    number.setSingleLine(initialMaxLines == 1)
                    if (initialMaxLines > 0) number.maxLines = initialMaxLines
                    number.setLineSpacing(0f, 1f)
                    if (size == 13) number.setTextSize(TypedValue.COMPLEX_UNIT_PX, initialSize)
                }
                if (size in 14..19) size = 27
            }
            if (size != 13) number.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size * 0.5f)

            val start = prefs.getInt("system_netspeed_leftmargin", 0).coerceIn(0, 10)
            val end = prefs.getInt("system_netspeed_rightmargin", 0).coerceIn(0, 10)
            val top = prefs.getInt("system_netspeed_verticaloffset", 8).coerceIn(0, 16) - 8
            if (start != 0 || top != 0 || end != 0) {
                fun pixels(steps: Int, original: Int) = if (steps == 0) original else (steps * density * 0.5f).toInt()
                number.setPaddingRelative(pixels(start, number.paddingStart), pixels(top, number.paddingTop),
                    pixels(end, number.paddingEnd), number.paddingBottom)
            }
            when (prefs.getStringAsInt("system_detailednetspeed_align", 1)) {
                2 -> number.textAlignment = View.TEXT_ALIGNMENT_TEXT_START
                3 -> number.textAlignment = View.TEXT_ALIGNMENT_CENTER
                4 -> number.textAlignment = View.TEXT_ALIGNMENT_TEXT_END
            }
            twoRows = dual
            styled = true
        }
    }

    internal fun resolveNetSpeedLineSpacing(fontSize: Int, adjustmentPercent: Int): Float {
        val baseSpacing = if (fontSize > 17) 0.85f else 0.90f
        return baseSpacing * adjustmentPercent.coerceIn(70, 130) / 100f
    }
}
