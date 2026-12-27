package tv.withaibuild.customiuizer.prefs

import android.content.Context
import android.util.AttributeSet
import androidx.preference.SwitchPreference

class CheckBoxPreferenceEx @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.preference.R.attr.switchPreferenceStyle
) : SwitchPreference(context, attrs, defStyleAttr) {
    init { readRowAttributes(attrs) }
    fun setUnsupported(value: Boolean) {
        extras.putBoolean("ui.unsupported", value)
        isEnabled = !value
    }
}
