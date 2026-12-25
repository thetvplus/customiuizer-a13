package tv.withaibuild.customiuizer.prefs

import android.content.Context
import android.util.AttributeSet
import androidx.preference.Preference
import tv.withaibuild.customiuizer.R

class PreferenceEx @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.preference.R.attr.preferenceStyle
) : Preference(context, attrs, defStyleAttr) {
    init { readRowAttributes(attrs) }
    private var customSummary: String? = null
    internal fun composeSummary(): String? = customSummary
    fun setCustomSummary(text: String?) {
        if (text == customSummary) return
        customSummary = text
        notifyChanged()
    }
    fun setUnsupported(value: Boolean) {
        extras.putBoolean("ui.unsupported", value)
        isEnabled = !value
    }
}

/** Read presentation attributes once when AndroidX creates the persistence model. */
internal fun Preference.readRowAttributes(attrs: AttributeSet?) {
    val row = context.obtainStyledAttributes(attrs, R.styleable.SettingsRow)
    try {
        if (row.getBoolean(R.styleable.SettingsRow_dynamic, false)) extras.putBoolean("ui.dynamic", true)
        if (row.getBoolean(R.styleable.SettingsRow_warning, false)) extras.putBoolean("ui.warning", true)
        if (row.getBoolean(R.styleable.SettingsRow_countAsSummary, false)) extras.putBoolean("ui.countAsSummary", true)
        if (row.getBoolean(R.styleable.SettingsRow_valueAsSummary, false)) extras.putBoolean("ui.valueAsSummary", true)
        val indent = row.getInt(R.styleable.SettingsRow_indentLevel, 0)
        if (indent != 0) extras.putInt("ui.indentLevel", indent)
    } finally {
        row.recycle()
    }
}
