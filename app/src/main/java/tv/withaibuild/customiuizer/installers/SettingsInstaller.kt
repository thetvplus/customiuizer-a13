package tv.withaibuild.customiuizer.installers

import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.GlobalActions
import tv.withaibuild.customiuizer.mods.SystemAudioAndVolumeHooks
import tv.withaibuild.customiuizer.mods.SystemNotificationMoreHooks
import tv.withaibuild.customiuizer.mods.SystemSettingsAndConnectivityHooks
import tv.withaibuild.customiuizer.mods.SystemSettingsMoreHooks
import tv.withaibuild.customiuizer.utils.UsbDefaultFunctionMapper

/**
 * Installer for the Settings package.
 */
object SettingsInstaller {

    @JvmStatic
    fun install(lpparam: PackageReadyParam) {
        val prefs = MainModule.mPrefs
        if (prefs.getStringAsInt("miuizer_settingsiconpos", 1) > 0) {
            GlobalActions.miuizerSettingsHook(lpparam)
        }
        if (prefs.getBoolean("system_separatevolume")) {
            SystemAudioAndVolumeHooks.NotificationVolumeSettingsRes()
            SystemAudioAndVolumeHooks.NotificationVolumeSettingsHook(lpparam)
        }
        if (prefs.getBoolean("system_disableanynotif")) {
            SystemNotificationMoreHooks.DisableAnyNotificationHook(lpparam)
            SystemNotificationMoreHooks.DisableAnyNotificationBlockHook(lpparam)
        }
        if (UsbDefaultFunctionMapper.toA13Function(prefs.getString("system_defaultusb", "none")) != null) {
            SystemSettingsMoreHooks.USBConfigSettingsHook(lpparam)
        }
        if (prefs.getBoolean("system_notifimportance")) {
            SystemNotificationMoreHooks.NotificationImportanceHook(lpparam)
        }
        if (prefs.getBoolean("system_wifipassword")) {
            SystemSettingsAndConnectivityHooks.ViewWifiPasswordHook(lpparam)
        }
    }
}
