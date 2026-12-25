package tv.withaibuild.customiuizer.subs

import android.os.Bundle
import androidx.preference.Preference
import tv.withaibuild.customiuizer.prefs.PreferenceEx
import tv.withaibuild.customiuizer.SubFragment
import tv.withaibuild.customiuizer.openCategory

class CategorySelector : SubFragment() {
    override fun onCreate(savedInstanceState: Bundle?) {
        activeMenus = when (requireArguments().getString("cat")) {
            "pref_key_system" -> "systemui"
            "pref_key_launcher" -> "launcher"
            else -> ""
        }
        super.onCreate(savedInstanceState)
    }

    override fun onPreferenceTreeClick(preference: Preference): Boolean {
        val section = preference.key ?: return false
        val category = arguments?.getString("cat") ?: return false
        return preference is PreferenceEx && openCategory(category, section)
    }
}
