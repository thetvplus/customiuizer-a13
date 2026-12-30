package tv.withaibuild.customiuizer.installers

import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.Controls
import tv.withaibuild.customiuizer.mods.GlobalActions
import tv.withaibuild.customiuizer.mods.ScreenOffKeys
import tv.withaibuild.customiuizer.mods.SystemSettingsMoreHooks
import tv.withaibuild.customiuizer.mods.SystemStatusBarAndClockHooks
import tv.withaibuild.customiuizer.mods.Various
import tv.withaibuild.customiuizer.mods.catalog.FeatureDispatcher
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.RuntimeFatality
import tv.withaibuild.customiuizer.mods.vpn.VpnAutoSwitchHooks
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.volumeMediaPlayers
import tv.withaibuild.customiuizer.prefs.hasVolumeMediaAction
import tv.withaibuild.customiuizer.utils.UsbDefaultFunctionMapper
import tv.withaibuild.customiuizer.utils.preferenceInt

object SystemServerInstaller {

    @JvmStatic
    fun install(lpparam: SystemServerStartingParam) {
        val prefs = MainModule.mPrefs
        val serverRuntime = FeatureDispatcher.createRuntime("android", lpparam, lpparam.classLoader, prefs)
        FeatureDispatcher.installById("packagePermissions", serverRuntime)
        SystemStatusBarAndClockHooks.StatusBarHeightSystemHook(lpparam)
        if (needGlobalActions()) GlobalActions.setupGlobalActions(lpparam)
        if (prefs.getBoolean("system_vpnauto_enabled")) {
            ModuleHelper.guarded("VPN.install") { VpnAutoSwitchHooks().install(lpparam.classLoader) }
        }

        if (prefs.getBoolean("system_screenshot_overlay")) {
            FeatureDispatcher.installById("tempHideOverlayApp", serverRuntime)
        }

        if (prefs.getBoolean("system_fw_forcein_actionsend")) {
            FeatureDispatcher.installById("openAppInFreeForm", serverRuntime)
        }

        if (prefs.getInt("controls_backlong_action", 1) > 1 ||
            prefs.getInt("controls_homelong_action", 1) > 1 ||
            prefs.getInt("controls_menulong_action", 1) > 1) FeatureDispatcher.installById("navBarActions", serverRuntime)
        if (prefs.getInt("controls_powerdt_action", 1) > 1 || prefs.getBoolean("controls_volumedowndt_torch")) FeatureDispatcher.installById("powerDoubleTapAction", serverRuntime)
        if (prefs.getInt("system_screenanim_duration", 0) > 0) FeatureDispatcher.installById("screenAnim", serverRuntime)
        if (prefs.getInt("system_volumesteps", 0) > 0) FeatureDispatcher.installById("volumeSteps", serverRuntime)
        if (prefs.getInt("system_applock_timeout", 1) > 1) FeatureDispatcher.installById("appLockTimeout", serverRuntime)
        if (prefs.getInt("system_dimtime", 0) > 0) FeatureDispatcher.installById("screenDimTime", serverRuntime)
        if (prefs.getInt("system_toasttime", 0) > 0) FeatureDispatcher.installById("toastTime", serverRuntime)
        if (UsbDefaultFunctionMapper.toA13Function(prefs.getString("system_defaultusb", "none")) != null) SystemSettingsMoreHooks.USBConfigHook(lpparam)
        if (prefs.getBoolean("system_removesecure")) FeatureDispatcher.installById("removeSecure", serverRuntime)
        if (prefs.getBoolean("system_remove_startactconfirm")) FeatureDispatcher.installById("removeActStartConfirm", serverRuntime)
        if (prefs.getBoolean("system_securelock")) FeatureDispatcher.installById("enhancedSecurity", serverRuntime)
        if (prefs.getBoolean("system_separatevolume")) FeatureDispatcher.installById("notificationVolume", serverRuntime)
        if (prefs.getBoolean("system_downgrade")) FeatureDispatcher.installById("noVersionCheck", serverRuntime)
        if (prefs.getBoolean("system_orientationlock")) FeatureDispatcher.installById("orientationLock", serverRuntime)
        if (prefs.getBoolean("system_noducking")) FeatureDispatcher.installById("noDucking", serverRuntime)
        if (prefs.getBoolean("system_cleanshare")) FeatureDispatcher.installById("cleanShareMenuService", serverRuntime)
        if (prefs.getBoolean("system_cleanopenwith")) FeatureDispatcher.installById("cleanOpenWithMenuService", serverRuntime)
        FeatureDispatcher.installById("autoBrightnessRange", serverRuntime)
        if (prefs.getBoolean("system_lockscreen_disable_strongauth_72h")) FeatureDispatcher.installById("disable72hStrongAuth", serverRuntime)
        if (prefs.getBoolean("system_applock")) FeatureDispatcher.installById("appLock", serverRuntime)
        if (prefs.getBoolean("system_applock_skip")) FeatureDispatcher.installById("skipAppLock", serverRuntime)
        if (prefs.getBoolean("various_alarmcompat")) Various.AlarmCompatServiceHook(lpparam)
        if (prefs.getBoolean("system_ignorecalls")) FeatureDispatcher.installById("noCallInterruption", serverRuntime)
        if (prefs.getBoolean("system_forceclose")) FeatureDispatcher.installById("forceClose", serverRuntime)
        if (prefs.getBoolean("system_hideproxywarn")) FeatureDispatcher.installById("hideProximityWarning", serverRuntime)
        if (prefs.getBoolean("system_firstpress")) FeatureDispatcher.installById("firstVolumePress", serverRuntime)
        if (prefs.getBoolean("system_apksign")) FeatureDispatcher.installById("noSignatureVerify", serverRuntime)
        if (prefs.getBoolean("system_disableintegrity")) FeatureDispatcher.installById("disableSystemIntegrity", serverRuntime)
        if (prefs.getBoolean("system_clearalltasks")) FeatureDispatcher.installById("clearAllTasks", serverRuntime)
        if (prefs.getBoolean("system_nodarkforce")) FeatureDispatcher.installById("noDarkForce", serverRuntime)
        if (prefs.getBoolean("system_fw_sticky")) FeatureDispatcher.installById("stickyFloatingWindows", serverRuntime)
        if (prefs.getBoolean("system_lswallpaper")) FeatureDispatcher.installById("setLockscreenWallpaper", serverRuntime)
        val flash = prefs.getBoolean("controls_powerflash")
        val media = hasVolumeMediaAction(prefs)
        if (flash || media) ScreenOffKeys.install(lpparam.classLoader, flash, media)
        Controls.installFingerprintFeedback(lpparam.classLoader)
        if (prefs.getBoolean("controls_fingerprintwake")) Controls.installFingerprintWake(lpparam.classLoader)
        if (prefs.getBoolean("various_disableapp")) FeatureDispatcher.installById("appsDisableService", serverRuntime)
        if (prefs.getBoolean("system_disableanynotif")) FeatureDispatcher.installById("disableAnyNotificationBlock", serverRuntime)
        if (prefs.getStringAsInt("system_allrotations2", 1) > 1) FeatureDispatcher.installById("allRotations", serverRuntime)
        if (prefs.getStringAsInt("system_nolightuponcharges", 1) > 1) FeatureDispatcher.installById("noLightUpOnCharge", serverRuntime)
        if (prefs.getStringAsInt("system_autogroupnotif", 1) > 1) FeatureDispatcher.installById("autoGroupNotifications", serverRuntime)
        if (prefs.getStringAsInt("system_vibration", 1) > 1) FeatureDispatcher.installById("selectiveVibration", serverRuntime)
        if (prefs.getStringAsInt("system_blocktoasts", 1) > 1) FeatureDispatcher.installById("selectiveToasts", serverRuntime)
        if (prefs.getStringAsInt("system_rotateanim", 1) > 1) FeatureDispatcher.installById("rotationAnimation", serverRuntime)

        if (prefs.getBoolean("system_fw_splitscreen")) FeatureDispatcher.installById("multiWindowPlus", serverRuntime)
        if (prefs.getBoolean("system_fw_noblacklist")) FeatureDispatcher.installById("noFloatingWindowBlacklist", serverRuntime)
        if (prefs.getBoolean("various_disable_access_devicelogs")) {
            FeatureDispatcher.installById("noAccessDeviceLogsRequest", serverRuntime)
        }
        if (prefs.getInt("system_other_wallpaper_scale", 6) > 6) FeatureDispatcher.installById("wallpaperScaleLevel", serverRuntime)
    }

    @JvmStatic
    fun needGlobalActions(): Boolean {
        val prefs = MainModule.mPrefs
        try {
            if (prefs.getBoolean("system_dttosleep") || prefs.getBoolean("controls_fingerprintscreen")) return true
            for ((key, value) in prefs.asMap()) {
                if (key.endsWith("_action") && preferenceInt(value, 1) > 1) return true
            }
        } catch (t: Throwable) {
            RuntimeFatality.throwIfFatal(t)
            XposedHelpers.log(t)
        }
        try {
            return volumeMediaPlayers(prefs).isNotEmpty()
        } catch (t: Throwable) {
            RuntimeFatality.throwIfFatal(t)
            XposedHelpers.log(t)
        }
        return false
    }
}
