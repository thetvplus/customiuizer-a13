package tv.withaibuild.customiuizer.subs

import android.os.Bundle
import tv.withaibuild.customiuizer.SubFragment
import tv.withaibuild.customiuizer.prefs.SeekBarPreference

class System_AutoBrightness : SubFragment() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        super.onCreatePreferences(savedInstanceState, rootKey)
        val minimum = findPreference<SeekBarPreference>("pref_key_system_autobrightness_min") ?: return
        val maximum = findPreference<SeekBarPreference>("pref_key_system_autobrightness_max") ?: return
        maximum.setMinValue(minimum.getValue() + 1)
        minimum.setOnValueChangeListener(preview = { maximum.setMinValue(it + 1) }, commit = {
            maximum.setValue(maximum.getValue(), save = true)
        })
    }
}
