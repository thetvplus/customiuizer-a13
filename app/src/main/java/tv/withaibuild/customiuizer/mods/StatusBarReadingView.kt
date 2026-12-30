package tv.withaibuild.customiuizer.mods

import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers

/** Held only by the meter's own binding. SystemUI owns blocking for icon-manager children. */
internal class StatusBarReadingView(
    private val meter: View,
    private val key: String,
    val managed: Boolean
) {
    private val number = meter as? TextView
        ?: XposedHelpers.getObjectField(meter, "mNetworkSpeedNumberText") as TextView
    private val unit = if (number === meter) null
        else XposedHelpers.getObjectField(meter, "mNetworkSpeedUnitText") as TextView
    private val text = if (unit == null) meter.javaClass.getMethod("setNetworkSpeed", String::class.java)
        else meter.javaClass.getMethod("setNetworkSpeed", String::class.java, String::class.java)
    private val visibility = meter.javaClass.getMethod(
        if (managed) "setVisibilityByController" else "setBlocked", Boolean::class.javaPrimitiveType
    )
    private val initialWidth = meter.layoutParams.width
    private val restore = if (managed) captureLayout() else null

    // A native slot can be reclaimed by a different producer. Keep the original layout
    // objects and let the ROM reapply the current theme when the binding is released.
    private fun captureLayout(): () -> Unit {
        val appearance = XposedHelpers.findMethodExactIfExists(meter.javaClass, "onDensityOrFontScaleChanged")
        val unitVisibility = unit?.visibility
        val original = number.layoutParams
        val gravity = number.gravity
        val alignment = number.textAlignment
        val start = meter.paddingStart
        val end = meter.paddingEnd
        val numberStart = number.paddingStart
        val numberEnd = number.paddingEnd
        val top = number.paddingTop
        val bottom = number.paddingBottom
        val size = number.textSize
        val typeface = number.typeface
        return {
            if (unit != null && unitVisibility != null) {
                unit.visibility = unitVisibility
                if (original != null) number.layoutParams = original
                meter.setPaddingRelative(start, meter.paddingTop, end, meter.paddingBottom)
            }
            number.setSingleLine(true)
            number.setLineSpacing(0f, 1f)
            number.setPaddingRelative(numberStart, top, numberEnd, bottom)
            number.gravity = gravity
            number.textAlignment = alignment
            number.typeface = typeface
            number.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
            setWidth(initialWidth)
            appearance?.invoke(meter)
        }
    }

    fun release() {
        restore?.invoke()
    }

    fun bind() {
        if (managed && unit != null) {
            // HyperOS stacks two weighted children with separate margins. The reading
            // uses all of the height and has its own configurable horizontal padding.
            unit.visibility = View.GONE
            meter.setPaddingRelative(0, meter.paddingTop, 0, meter.paddingBottom)
            number.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT
            )
            number.gravity = Gravity.START or Gravity.CENTER_VERTICAL
        }
        style()
    }

    fun style() {
        val prefs = MainModule.mPrefs
        val res = meter.resources
        val style = res.getIdentifier(NetworkSpeedStyle.STATUS_BAR_CLOCK_TEXT_APPEARANCE, "style", "com.android.systemui")
        if (style != 0) number.setTextAppearance(style)
        val size = prefs.getInt(key + "_fontsize", 16).coerceIn(14, 40) * 0.5f
        val mode = prefs.getStringAsInt(key + "_content", 1)
        if ((mode == 1 || mode == 4 || mode == 5) && !prefs.getBoolean(key + "_singlerow")) {
            twoLines(size)
        }
        number.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
        if (prefs.getBoolean(key + "_bold")) number.typeface = Typeface.DEFAULT_BOLD
        val density = res.displayMetrics.density
        fun pixels(steps: Int) = (steps * density * 0.5f).toInt()
        val start = prefs.getInt(key + "_leftmargin", 8).coerceIn(0, 10)
        val end = prefs.getInt(key + "_rightmargin", 8).coerceIn(0, 10)
        val top = prefs.getInt(key + "_verticaloffset", 8).coerceIn(0, 16) - 8
        number.setPaddingRelative(pixels(start), pixels(top), pixels(end), 0)
        val width = prefs.getInt(key + "_fixedcontent_width", 10)
        setWidth(if (width in 11..120) (density * width).toInt() else initialWidth)
        when (prefs.getStringAsInt(key + "_align", 1)) {
            2 -> number.textAlignment = View.TEXT_ALIGNMENT_TEXT_START
            3 -> number.textAlignment = View.TEXT_ALIGNMENT_CENTER
            4 -> number.textAlignment = View.TEXT_ALIGNMENT_TEXT_END
        }
    }

    private fun setWidth(width: Int) {
        val params = meter.layoutParams ?: return
        if (params.width == width) return
        params.width = width
        meter.layoutParams = params
    }

    private fun twoLines(size: Float) {
        number.setSingleLine(false)
        number.maxLines = 2
        number.setLineSpacing(0f, if (size > 8.5f) 0.85f else 0.9f)
    }

    fun display(show: Boolean, value: String) {
        if (show) {
            if (number.maxLines != 2 && '\n' in value) twoLines(number.textSize / number.resources.displayMetrics.density)
            if (unit == null) text.invoke(meter, value) else text.invoke(meter, value, "")
        }
        visibility.invoke(meter, if (managed) show else !show)
    }
}
