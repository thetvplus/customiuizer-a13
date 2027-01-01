package tv.withaibuild.customiuizer.mods

import android.content.Context
import android.provider.Settings
import android.text.SpannableString
import android.text.Spanned
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.text.style.AbsoluteSizeSpan
import android.text.style.TypefaceSpan
import android.view.View
import android.widget.TextView
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.HookUtils
import java.lang.reflect.Field
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The host rewrites the date in updateTime. Append once, after the outermost clock update. */
internal class LockScreenAlarm(private val loader: ClassLoader) {
    private fun keyguard(name: String) = XposedHelpers.findClassIfExists("com.android.keyguard.clock.$name", loader)
    private fun clock(name: String) = XposedHelpers.findClassIfExists("com.miui.clock.$name", loader)
    private val date = clock("MiuiBaseClock")?.let { XposedHelpers.findFieldIfExists(it, "mCurrentDate") }
    private val large = clock("MiuiLeftTopLargeClock")?.let { XposedHelpers.findFieldIfExists(it, "mCurrentDateLarge") }
    private val local = clock("MiuiDualClock")?.let { XposedHelpers.findFieldIfExists(it, "mLocalDate") }

    private fun afterUpdate(type: Class<*>, update: (Any) -> Unit): Boolean =
        ModuleHelper.findAndHookMethod(type, "updateTime", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                update(param.thisObject ?: return)
            }
        }) != null

    fun install() {
        val single = keyguard("MiuiKeyguardSingleClock")
        val dual = keyguard("MiuiKeyguardDualClock")
        if (single == null && dual == null) {
            installContainerClocks()
            return
        }
        if (single != null) {
            val primary = XposedHelpers.findFieldIfExists(single, "mMiuiBaseClock")
            if (primary != null) installSingle(single, primary)
        }
        if (dual != null) {
            val owner = XposedHelpers.findFieldIfExists(dual, "mMiuiDualClock") ?: return
            afterUpdate(dual) { render(owner.get(it), dual = true) }
        }
    }

    private fun installSingle(single: Class<*>, primary: Field) {
        // Both overrides call super first, then update an independent notification-state face.
        val overrides = listOf(
            "MiuiKeyguardCenterVerticalClock" to "mMiuiCenterHorizontalClock",
            "MiuiKeyguardLeftTopLargeClock" to "mMiuiNoticationStateClock"
        ).mapNotNull { (name, field) ->
            val type = keyguard(name) ?: return@mapNotNull null
            val alternate = XposedHelpers.findFieldIfExists(type, field) ?: return@mapNotNull null
            if (!single.isAssignableFrom(type)) return@mapNotNull null
            if (afterUpdate(type) { render(primary.get(it), alternate.get(it)) }) type else null
        }
        afterUpdate(single) { owner ->
            if (overrides.none { it.isInstance(owner) }) render(primary.get(owner))
        }
    }

    private fun installContainerClocks() {
        val container = keyguard("KeyguardClockContainer") ?: return
        for (name in listOf("MiuiCenterHorizontalClock", "MiuiLeftTopClock", "MiuiLeftTopLargeClock",
                "MiuiVerticalClock", "MiuiDualClock")) {
            val type = clock(name) ?: continue
            val dual = name == "MiuiDualClock"
            afterUpdate(type) { owner ->
                // HyperOS uses the same views outside the lock screen, including previews.
                if (owner is View && container.isInstance(owner.parent)) render(owner, dual = dual)
            }
        }
    }

    private fun Field?.textView(clock: Any?): TextView? =
        if (this != null && declaringClass.isInstance(clock)) get(clock) as? TextView else null

    private fun render(primary: Any?, alternate: Any? = null, dual: Boolean = false) {
        val normal = (if (dual) local else date).textView(primary)
        val expanded = large.textView(primary)
        val secondary = date.textView(alternate)
        val context = (normal ?: expanded ?: secondary ?: return).context
        val alarm = nextAlarm(context) ?: return
        val position = if (dual) 0 else Settings.System.getInt(context.contentResolver, "selected_keyguard_clock_position", 0)
        val alignment = if (dual || position == 2 || position == 4) View.TEXT_ALIGNMENT_INHERIT else View.TEXT_ALIGNMENT_CENTER
        fun append(view: TextView) {
            if (view.textAlignment != alignment) view.textAlignment = alignment
            if (view.lineSpacingExtra != 0f || view.lineSpacingMultiplier != 1.5f) view.setLineSpacing(0f, 1.5f)
            view.append("\n$alarm")
        }
        if (normal != null) append(normal)
        if (secondary != null && secondary !== normal) append(secondary)
        if (expanded == null || expanded === normal || expanded === secondary) return
        val res = expanded.resources
        val size = res.getIdentifier("miui_clock_date_text_size", "dimen", "com.android.systemui")
        val px = if (size == 0) Math.round(res.displayMetrics.density * 14f) else res.getDimensionPixelSize(size)
        val label = SpannableString("\n\n\n $alarm")
        label.setSpan(AbsoluteSizeSpan(px), 0, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        label.setSpan(TypefaceSpan("sans-serif"), 0, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        expanded.append(label)
    }

    private fun nextAlarm(context: Context): String? {
        var timestamp = ModuleHelper.getNextMIUIAlarmTime(context)
        if (timestamp <= 0L && MainModule.mPrefs.getBoolean("system_lsalarm_all"))
            timestamp = HookUtils.getNextStockAlarmTime(context)
        if (timestamp <= 0L) return null
        val format = MainModule.mPrefs.getStringAsInt("system_lsalarm_format", 1)
        if (format !in 1..3) return null
        return buildString {
            append(ModuleHelper.getModuleRes(context).getString(R.string.system_statusbaricons_alarm_title)).append(' ')
            if (format != 2) {
                val locale = Locale.getDefault()
                val pattern = DateFormat.getBestDateTimePattern(locale, if (DateFormat.is24HourFormat(context)) "EHm" else "Ehma")
                append(SimpleDateFormat(pattern, locale).format(Date(timestamp)))
            }
            if (format != 1) {
                val relative = DateUtils.getRelativeTimeSpanString(timestamp, System.currentTimeMillis(), 0,
                    DateUtils.FORMAT_ABBREV_RELATIVE).toString().replaceFirstChar { it.lowercaseChar() }
                if (format == 3) append(" (").append(relative).append(')') else append(relative)
            }
        }
    }
}
