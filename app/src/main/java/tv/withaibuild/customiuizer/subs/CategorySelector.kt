package tv.withaibuild.customiuizer.subs

import androidx.preference.Preference
import tv.withaibuild.customiuizer.prefs.PreferenceEx
import tv.withaibuild.customiuizer.SubFragment
import tv.withaibuild.customiuizer.openCategory

class CategorySelector : SubFragment() {
    override fun onPreferenceTreeClick(preference: Preference): Boolean {
        val section = preference.key ?: return false
        val category = arguments?.getString("cat") ?: return false
        return preference is PreferenceEx && openCategory(category, section)
    }
}
