package tv.withaibuild.customiuizer.settings

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.widget.Toast
import tv.withaibuild.customiuizer.PreferenceFragmentBase
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.prefs.CheckBoxPreferenceEx
import tv.withaibuild.customiuizer.qs.AutoRotateService
import tv.withaibuild.customiuizer.utils.SettingsDiagnostics

// Alias names use the manifest namespace even when the installed application ID differs.
internal enum class SettingsComponent(private val key: String, private val className: String, private val default: Boolean) {
    Launcher("pref_key_miuizer_launchericon", "tv.withaibuild.customiuizer.GateWayLauncher", true),
    Credentials("pref_key_system_credentials", "tv.withaibuild.customiuizer.CredentialsLauncher", false),
    Rotation("pref_key_system_orientationlock", AutoRotateService::class.java.name, false);

    private fun enabled(context: Context): Boolean =
        when (context.packageManager.getComponentEnabledSetting(ComponentName(context, className))) {
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> default
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            else -> false
        }

    private fun update(context: Context, value: Boolean): Boolean = try {
        if (enabled(context) != value) {
            val state = if (value) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            context.packageManager.setComponentEnabledSetting(ComponentName(context, className), state, PackageManager.DONT_KILL_APP)
        }
        true
    } catch (e: RuntimeException) {
        SettingsDiagnostics.failure("SettingsComponent.$name", e)
        false
    }

    fun bind(page: PreferenceFragmentBase) {
        val preference = page.findPreference<CheckBoxPreferenceEx>(key) ?: return
        if (this == Credentials) preference.isChecked = enabled(preference.context)
        preference.setOnPreferenceChangeListener { item, value ->
            update(item.context, value == true).also {
                if (!it) Toast.makeText(item.context, R.string.component_update_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    companion object {
        fun reconcile(context: Context, prefs: SharedPreferences): Boolean {
            var success = true
            for (item in entries) {
                if (!item.update(context, prefs.getBoolean(item.key, item.default))) success = false
            }
            return success
        }
    }
}
