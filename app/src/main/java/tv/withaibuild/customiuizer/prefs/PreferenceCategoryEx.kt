package tv.withaibuild.customiuizer.prefs

import android.content.Context
import android.util.AttributeSet
import androidx.preference.PreferenceCategory
import androidx.preference.Preference
import androidx.preference.PreferenceScreen

class PreferenceCategoryEx @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.preference.R.attr.preferenceCategoryStyle
) : PreferenceCategory(context, attrs, defStyleAttr) {
    init { readRowAttributes(attrs) }
    private var hidden = false

    override fun onPrepareAddPreference(preference: Preference): Boolean {
        preference.onParentChanged(this, shouldDisableDependents())
        return true
    }

    fun isDynamic(): Boolean = extras.getBoolean("ui.dynamic")
    fun isTitleVisible(): Boolean = !hidden
    fun isPageContainer(): Boolean = hidden && parent is PreferenceScreen
    fun hide() {
        hidden = true
        notifyChanged()
    }
}
