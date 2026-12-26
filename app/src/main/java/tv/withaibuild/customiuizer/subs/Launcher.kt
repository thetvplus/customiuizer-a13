package tv.withaibuild.customiuizer.subs

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.SubFragment
import tv.withaibuild.customiuizer.prefs.SeekBarPreference
import tv.withaibuild.customiuizer.utils.AppHelper
import tv.withaibuild.customiuizer.utils.Helpers

class Launcher : SubFragment() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        super.onCreatePreferences(savedInstanceState, rootKey)
        selectSub()
    }

    @Suppress("DEPRECATION")
    override fun onViewCreated(view: android.view.View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val onPrivacyAppClick = Preference.OnPreferenceClickListener {
            val act = activity as? AppCompatActivity ?: return@OnPreferenceClickListener false
            if (!Helpers.checkPermAndRequest(
                    act,
                    Helpers.ACCESS_SECURITY_CENTER,
                    Helpers.REQUEST_PERMISSIONS_SECURITY_CENTER
                )
            ) return@OnPreferenceClickListener false
            openAppSelector(Bundle().apply { putBoolean("privacy", true) })
            true
        }

        val onLaunchableClick = Preference.OnPreferenceClickListener { preference ->
            val args = Bundle().apply {
                putString("key", preference.key)
                putBoolean("custom_titles", true)
            }
            openAppSelector(args, R.string.launcher_renameapps_list_title)
            true
        }

        val opt = AppHelper.getStringAsIntOfAppPrefs("pref_key_launcher_mods", 1)

        when (sub) {
            "pref_key_launcher_cat_folders" -> {
                val columns = findPreference<SeekBarPreference>("pref_key_launcher_folder_cols") ?: return
                fun applyColumns(count: Int) {
                    findPreference<Preference>("pref_key_launcher_folderwidth")?.isEnabled = count > 1
                    findPreference<Preference>("pref_key_launcher_folderspace")?.isEnabled = count > 3
                }
                applyColumns(columns.getValue())
                columns.setOnValueChangeListener(commit = ::applyColumns)
            }
            "pref_key_launcher_cat_gestures" -> {
                findPreference<Preference>("pref_key_launcher_swipedown")?.onPreferenceClickListener = openLauncherActions
                findPreference<Preference>("pref_key_launcher_swipedown2")?.onPreferenceClickListener = openLauncherActions
                findPreference<Preference>("pref_key_launcher_swipeup")?.onPreferenceClickListener = openLauncherActions
                findPreference<Preference>("pref_key_launcher_swipeup2")?.onPreferenceClickListener = openLauncherActions
                findPreference<Preference>("pref_key_launcher_swiperight")?.onPreferenceClickListener = openLauncherActions
                findPreference<Preference>("pref_key_launcher_swipeleft")?.onPreferenceClickListener = openLauncherActions
                findPreference<Preference>("pref_key_launcher_shake")?.onPreferenceClickListener = openLauncherActions
                findPreference<Preference>("pref_key_launcher_doubletap")?.onPreferenceClickListener = openLauncherActions
                findPreference<Preference>("pref_key_launcher_pinch")?.onPreferenceClickListener = openLauncherActions
                findPreference<Preference>("pref_key_launcher_spread")?.onPreferenceClickListener = openLauncherActions
                findPreference<Preference>("pref_key_launcher_swipeup")?.isEnabled = opt == 1
            }
            "pref_key_launcher_cat_privacyapps" -> {
                findPreference<Preference>("pref_key_launcher_cat_privacyapps")?.isEnabled = opt == 1
                findPreference<Preference>("pref_key_launcher_privacyapps_list")?.onPreferenceClickListener = onPrivacyAppClick
            }
            "pref_key_launcher_cat_titles" -> {
                findPreference<Preference>("pref_key_launcher_renameapps_list")?.onPreferenceClickListener = onLaunchableClick
            }
            "pref_key_launcher_cat_bugfixes" -> {
                findPreference<Preference>("pref_key_launcher_fixanim")?.isEnabled = opt == 1
                findPreference<Preference>("pref_key_launcher_nounlockanim")?.isEnabled = opt == 1
                findPreference<Preference>("pref_key_launcher_oldlaunchanim")?.isEnabled = opt == 1
            }
            "pref_key_launcher_cat_layout" -> {
                findPreference<Preference>("pref_key_launcher_unlockgrids")?.isEnabled = opt == 1
                findPreference<Preference>("pref_key_launcher_hideseekpoints")?.isEnabled = opt == 1
            }
            "pref_key_launcher_cat_other" -> {
                findPreference<Preference>("pref_key_launcher_closedrawer")?.isEnabled = opt == 1
            }
        }
    }
}
