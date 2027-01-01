package tv.withaibuild.customiuizer.mods

import android.content.Context
import android.os.LocaleList
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols

internal object NetworkSpeedText {
    // MIUI 14 supplies formatted text. HyperOS 1 owns a two-element array and reuses its empty one.
    fun format(value: Any, hide: Boolean, shortUnit: Boolean, split: Boolean): Any {
        if (!hide && !shortUnit && !split) return value
        if (value is String) {
            if (hide) return ""
            val text = if (shortUnit) stripNetSpeedSuffix(value) else value
            if (!split) return text
            val end = text.indexOfLast { it.isDigit() } + 1
            if (end == 0 || end == text.length) return text
            val unit = text.substring(end).trimStart()
            return if (unit.isEmpty()) text else text.substring(0, end) + "\n" + unit
        }
        if (value !is Array<*> || !value.isArrayOf<String>() || value.size != 2) return value
        val number = value[0] as? String ?: return value
        val original = value[1] as? String ?: return value
        if (number.isEmpty() || original.isEmpty()) return value
        if (hide) return arrayOf("", "")
        val unit = if (shortUnit) stripNetSpeedSuffix(original) else original
        return when {
            split -> arrayOf(number + "\n" + unit, "")
            unit !== original -> arrayOf(number, unit)
            else -> value
        }
    }

    internal fun stripNetSpeedSuffix(value: String): String {
        for (i in 0 until value.lastIndex) {
            val marker = value[i]
            if (marker != '/' && marker != '\'') continue
            // Some ROMs localize both the byte symbol and the time unit (КБ/с, ك.ب/ث, KB/秒).
            if (marker == '/' && i > 0) {
                val scale = when (value[i - 1]) {
                    'B', 'Б', 'б', 'Բ', 'o', 't' -> i - 2
                    'ب' -> if (i >= 3 && value[i - 2] == '.') i - 3 else -1
                    else -> i - 1
                }
                if (scale >= 0 && value[scale] in "KkMКМԿՄكمک" &&
                    (scale == 0 || value[scale - 1].isDigit() || value[scale - 1].isWhitespace())) {
                    return value.substring(0, scale + 1)
                }
            }
            if (value[i + 1] == 's') {
                val start = if (i > 0 && value[i - 1] == 'B') i - 1 else i
                return value.removeRange(start, i + 2)
            }
        }
        return value
    }

    // Only the controller's UI handler formats rates. Keep no host Context or Resources.
    class Formatter(private val locales: LocaleList, private val scales: String, private val suffix: String) {
        private val symbols = DecimalFormatSymbols.getInstance(locales[0])
        private val decimal = DecimalFormat("0.0", symbols)
        private val integer = DecimalFormat("0", symbols)

        fun line(bytes: Long, upload: Boolean, threshold: Long, hideLow: Boolean, shortUnit: Boolean, icons: Int): String {
            val slow = bytes < threshold
            if (slow && hideLow) return ""
            var amount = bytes / 1024.0
            var scale = 0
            if (amount > 999.0) {
                scale = 1
                amount /= 1024.0
            }
            val number = if (amount < 100.0) decimal.format(amount) else integer.format(Math.round(amount))
            val arrow = when (icons) {
                2 -> if (upload) (if (slow) "△" else "▲") else (if (slow) "▽" else "▼")
                3 -> if (upload) (if (slow) " ☖" else " ☗") else (if (slow) " ⛉" else " ⛊")
                else -> ""
            }
            return number + scales[scale] + (if (shortUnit) "" else suffix) + arrow
        }

        companion object {
            fun forContext(context: Context, previous: Formatter?): Formatter {
                val locales = context.resources.configuration.locales
                if (previous != null && previous.locales == locales) return previous
                val resources = ModuleHelper.getModuleRes(context)
                return Formatter(locales, resources.getString(R.string.speedunits), resources.getString(R.string.Bs))
            }
        }
    }
}
