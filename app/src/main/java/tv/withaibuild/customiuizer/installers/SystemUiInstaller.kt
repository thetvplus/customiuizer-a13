package tv.withaibuild.customiuizer.installers

import android.content.Context
import android.provider.Settings
import android.widget.LinearLayout
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.Controls
import tv.withaibuild.customiuizer.mods.GlobalActions
import tv.withaibuild.customiuizer.mods.SystemAudioAndVisualAndMoreHooks
import tv.withaibuild.customiuizer.mods.SystemDisplayAndWindowHooks
import tv.withaibuild.customiuizer.mods.SystemFreeformAndMultiWindowHooks
import tv.withaibuild.customiuizer.mods.SystemLockScreenHooks
import tv.withaibuild.customiuizer.mods.SystemLockScreenMoreHooks
import tv.withaibuild.customiuizer.mods.SystemNotificationAndShareHooks
import tv.withaibuild.customiuizer.mods.SystemNotificationMoreHooks
import tv.withaibuild.customiuizer.mods.SystemNotificationPopupsHooks
import tv.withaibuild.customiuizer.mods.SystemSecurityAndSystemHooks
import tv.withaibuild.customiuizer.mods.SystemSettingsAndConnectivityHooks
import tv.withaibuild.customiuizer.mods.SystemStatusBarAndClockHooks
import tv.withaibuild.customiuizer.mods.SystemStatusBarClockAndMoreHooks
import tv.withaibuild.customiuizer.mods.SystemStatusBarMoreHooks
import tv.withaibuild.customiuizer.mods.SystemUIBatteryHooks
import tv.withaibuild.customiuizer.mods.SystemUIControlCenterHooks
import tv.withaibuild.customiuizer.mods.SystemUILockScreenHooks
import tv.withaibuild.customiuizer.mods.SystemUIMonitorAndTileHooks
import tv.withaibuild.customiuizer.mods.SystemUINotificationHooks
import tv.withaibuild.customiuizer.mods.SystemUIStatusBarHooks
import tv.withaibuild.customiuizer.mods.catalog.FeatureDispatcher
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.volumeMediaPlayers
import tv.withaibuild.customiuizer.utils.PrefMap
import tv.withaibuild.customiuizer.utils.preferenceInt
import java.util.concurrent.atomic.AtomicBoolean

object SystemUiInstaller {

    @JvmStatic
    fun install(lpparam: PackageReadyParam, watchPreferences: Runnable) {
        val prefs = MainModule.mPrefs
        val pkg = lpparam.packageName
        if (pkg != "com.android.systemui") return

        // Home restarts are independent of optional features. Launcher gestures need no UI resources.
        val startup = hasAnySystemUiStartupFeature(prefs)
        val gestures = startup || prefs.asMap().any { (key, value) ->
            key.endsWith("_action") && key.removePrefix("pref_key_").startsWith("launcher_") && preferenceInt(value, 1) > 1
        }
        GlobalActions.setupStatusBar(lpparam, gestures)
        if (!startup) return

        if (SystemStatusBarAndClockHooks.hasCustomStatusBarHeight(prefs)) SystemStatusBarAndClockHooks.StatusBarHeightRes()
        if (prefs.getInt("controls_navbarheight", 19) > 19) Controls.NavbarHeightRes()
        val mContext = ModuleHelper.findContext(lpparam)
        val restartTime = if (mContext == null) 0L else Settings.System.getLong(mContext.contentResolver, "systemui_restart_time", 0L)
        val currentTime = java.lang.System.currentTimeMillis()
        val networkSpeedViewClass = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.views.NetworkSpeedView", lpparam.classLoader)
        if (networkSpeedViewClass != null) {
            SystemUIStatusBarHooks.newStyle = LinearLayout::class.java.isAssignableFrom(networkSpeedViewClass)
        }
        ModuleHelper.findAndHookMethodWithId("com.android.systemui.SystemUIApplication", lpparam.classLoader, "onCreate", XposedHelpers.HOOK_ID_SYSTEMUI_CREATE, object : MethodHook() {
            private val isHooked = AtomicBoolean()

            override fun after(param: AfterHookCallback) {
                if (param.throwable == null && isHooked.compareAndSet(false, true)) {
                    val context = XposedHelpers.callMethod(param.thisObject, "getApplicationContext") as? Context ?: return
                    SystemUIStatusBarHooks.setupStatusBar(context)
                    watchPreferences.run()
                }
            }
        })

        if (isWithinSystemUiRestartGuard(restartTime, currentTime)) {
            return
        }

        val systemuiRuntime = FeatureDispatcher.createRuntime(pkg, lpparam, lpparam.classLoader, prefs)

        if (prefs.getStringAsInt("various_showcallui", 0) > 0
            || prefs.getBoolean("controls_volumecursor")
        ) GlobalActions.setupForegroundMonitor(lpparam)

        FeatureDispatcher.installById("tempHideOverlaySystemUI", systemuiRuntime)

        if (
            prefs.getBoolean("system_fivegtile")
            || prefs.getBoolean("system_cc_fpstile")
        ) {
            SystemUIMonitorAndTileHooks.AddCustomTileHook(lpparam)
        }

        FeatureDispatcher.installById("hideStatusBarBeforeScreenshot", systemuiRuntime)

        if (prefs.getInt("system_qsgridcolumns", 2) > 2 || prefs.getInt("system_qsgridrows", 1) > 1) SystemUIControlCenterHooks.QSGridRes()
        if (prefs.getInt("system_qqsgridcolumns", 2) > 2) SystemUIControlCenterHooks.QQSGridRes()
        if (prefs.getBoolean("system_networkindicator_wifi")) FeatureDispatcher.installById("networkIndicatorWifi", systemuiRuntime)

        if (prefs.getInt("system_drawer_blur", 100) < 100) SystemDisplayAndWindowHooks.DrawerBlurRatioHook(lpparam)
        if (prefs.getInt("system_chargeanimtime", 20) < 20) SystemDisplayAndWindowHooks.ChargeAnimationHook(lpparam)
        if (SystemNotificationPopupsHooks.hasCustomHideDelay(prefs)) SystemNotificationPopupsHooks.BetterPopupsHideDelayHook(lpparam)
        if (prefs.getInt("system_netspeedinterval", 4) != 4) SystemUIStatusBarHooks.NetSpeedIntervalHook(lpparam)
        if (prefs.getInt("system_qsgridrows", 1) > 1 || prefs.getBoolean("system_qsnolabels")) SystemUIControlCenterHooks.QSGridLabelsHook(lpparam)
        if (prefs.getInt("system_lstimeout", 3) > 3) SystemAudioAndVisualAndMoreHooks.LockScreenTimeoutHook(lpparam)
        if (prefs.getInt("controls_fsg_assist_left_action", 1) > 1
            || prefs.getInt("controls_fsg_assist_right_action", 1) > 1
        ) Controls.AssistGestureActionHook(lpparam)
        if (prefs.getInt("controls_navbarleft_action", 1) > 1 ||
                prefs.getInt("controls_navbarleftlong_action", 1) > 1 ||
                prefs.getInt("controls_navbarright_action", 1) > 1 ||
                prefs.getInt("controls_navbarrightlong_action", 1) > 1) Controls.NavBarButtonsHook(lpparam)
        if (prefs.getBoolean("system_scramblepin")) SystemLockScreenHooks.ScramblePINHook(lpparam)
        if (prefs.getBoolean("system_dttosleep")) SystemDisplayAndWindowHooks.DoubleTapToSleepHook(lpparam)
        FeatureDispatcher.installById("statusBarClockTweak", systemuiRuntime)
        if (prefs.getBoolean("system_noscreenlock_act")) SystemLockScreenMoreHooks.NoScreenLockHook(lpparam)
        if (
            prefs.getBoolean("system_detailednetspeed")
            && !prefs.getBoolean("system_detailednetspeed_fakedualrow")
        ) SystemUIStatusBarHooks.DetailedNetSpeedHook(lpparam)
        if (prefs.getBoolean("system_albumartonlock")) SystemUILockScreenHooks.LockScreenAlbumArtHook(lpparam)
        if (prefs.getStringAsInt("system_expandheadups", 1) > 1) SystemStatusBarClockAndMoreHooks.ExpandHeadsUpHook(lpparam)
        if (prefs.getBoolean("system_betterpopups_nohide")) SystemNotificationPopupsHooks.BetterPopupsNoHideHook(lpparam)
        if (prefs.getBoolean("system_betterpopups_swipedown")) SystemNotificationPopupsHooks.BetterPopupsSwipeDownHook(lpparam)
        if (prefs.getBoolean("system_betterpopups_center")) SystemNotificationMoreHooks.BetterPopupsCenteredHook(lpparam)
        FeatureDispatcher.installById("noMoreIcon", systemuiRuntime)
        if (prefs.getBoolean("system_notifafterunlock")) SystemNotificationMoreHooks.ShowNotificationsAfterUnlockHook(lpparam)
        if (prefs.getBoolean("system_notifrowmenu")) SystemNotificationMoreHooks.NotificationRowMenuHook(lpparam)
        if (prefs.getBoolean("system_compactnotif")) SystemNotificationAndShareHooks.CompactNotificationsHook(lpparam)
        if (prefs.getBoolean("system_removedismiss")) FeatureDispatcher.installById("hideDismissView", systemuiRuntime)
        if (prefs.getBoolean("system_drawer_removeshortcut")) SystemUINotificationHooks.HideNoficationAccessIconHook(lpparam)
        if (prefs.getBoolean("controls_nonavbar")) Controls.HideNavBarHook(lpparam)
        else {
            if (prefs.getBoolean("controls_hidenavbar_whenscreenshot")) FeatureDispatcher.installById("hideNavBarBeforeScreenshot", systemuiRuntime)
            if (prefs.getBoolean("controls_imebackalticon")) Controls.ImeBackAltIconHook(lpparam)
        }
        if (prefs.getBoolean("controls_hide_ime_dismiss_button")) Controls.HideImeDismissButtonHook(lpparam)
        if (prefs.getBoolean("system_visualizer")) SystemAudioAndVisualAndMoreHooks.AudioVisualizerHook(lpparam)
        if (prefs.getBoolean("system_nosilentvibrate")
            || prefs.getBoolean("system_qs_force_systemfonts")
            || prefs.getBoolean("system_volumetimer")
            || prefs.getBoolean("system_qsnolabels")
            || prefs.getBoolean("system_cc_volume_showpct")
            || prefs.getBoolean("system_volume_ios")
            || prefs.getBoolean("system_volumebar_blur_mtk")
            || prefs.getBoolean("system_cc_hidedate")
            || prefs.getBoolean("system_cc_hide_shortcuticons")
            || prefs.getBoolean("system_cc_clocktweak")
            || prefs.getBoolean("system_cc_tile_roundedrect")
            || prefs.getStringAsInt("system_cc_bluetooth_tile_style", 1) > 1
            || (prefs.getBoolean("system_separatevolume") && prefs.getBoolean("system_separatevolume_slider"))
            || (prefs.getInt("system_volumedialogdelay_collapsed", 0) > 0 || prefs.getInt("system_volumedialogdelay_expanded", 0) > 0)
            || (prefs.getInt("system_volumeblur_collapsed", 0) > 0 || prefs.getInt("system_volumeblur_expanded", 0) > 0)
        ) {
            SystemUIControlCenterHooks.MIUIVolumeDialogHook(lpparam)
        }
        FeatureDispatcher.installById("batteryIndicator", systemuiRuntime)
        if (prefs.getBoolean("system_disableanynotif")) SystemNotificationMoreHooks.DisableAnyNotificationHook(lpparam)
        if (prefs.getBoolean("system_lockscreenshortcuts")) SystemUILockScreenHooks.LockScreenShortcutHook(lpparam)
        if (prefs.getBoolean("system_4gtolte")
            || (prefs.getBoolean("system_statusbar_mobiletype_single") &&
                prefs.getString("system_statusbar_mobile_showname", "").isNotEmpty())
        ) SystemStatusBarMoreHooks.MobileNetworkTypeHook(lpparam)
        val moveRight = prefs.getBoolean("system_statusbar_netspeed_atright")
            || prefs.getBoolean("system_statusbar_alarm_atright")
            || prefs.getBoolean("system_statusbar_sound_atright")
            || prefs.getBoolean("system_statusbar_dnd_atright")
            || prefs.getBoolean("system_statusbar_nfc_atright")
            || prefs.getBoolean("system_statusbar_btbattery_atright")
            || prefs.getBoolean("system_statusbar_headset_atright")
            || prefs.getBoolean("system_statusbar_vpn_atright")
        val moveLeft = prefs.getBoolean("system_statusbar_alarm_atleft")
            || prefs.getBoolean("system_statusbar_sound_atleft")
            || prefs.getBoolean("system_statusbar_dnd_atleft")
            || prefs.getBoolean("system_statusbar_gps_atleft")
        if (moveRight || moveLeft
            || prefs.getBoolean("system_statusbar_netspeed_atleft")
            || (prefs.getBoolean("system_statusbar_dualrows") && prefs.getBoolean("system_statusbar_netspeed_atsecondrow"))
            || prefs.getBoolean("system_statusbaricons_wifi_mobile_atleft")
            || prefs.getBoolean("system_statusbaricons_swap_wifi_mobile")
        ) {
            SystemUIStatusBarHooks.StatusBarIconsPositionAdjustHook(lpparam, moveRight, moveLeft)
        }
        if (prefs.getStringAsInt("system_statusbar_clock_position", 1) > 1 && !prefs.getBoolean("system_statusbar_dualrows")) {
            SystemUIStatusBarHooks.StatusBarClockPositionHook(lpparam)
        }
        val duo = prefs.getBoolean("system_statusbar_duo")
            && SystemUIBatteryHooks.installDuo(lpparam.classLoader)
        if (!duo && prefs.getBoolean("system_statusbar_batterystyle")) {
            SystemUIBatteryHooks.StatusBarStyleBatteryIconHook(lpparam)
        }
        if (prefs.getBoolean("system_statusbar_batterytempandcurrent")
            || prefs.getBoolean("system_statusbar_showdevicetemperature")
        ) SystemUIStatusBarHooks.MonitorDeviceInfoHook(lpparam)
        if (prefs.getBoolean("system_statusbar_topmargin") && prefs.getBoolean("system_statusbar_topmargin_unset_lockscreen")) SystemUILockScreenHooks.LockScreenTopMarginHook(lpparam)
        if (prefs.getBoolean("system_statusbar_horizmargin")) SystemUIStatusBarHooks.HorizMarginHook(lpparam)
        if (prefs.getBoolean("system_showpct")) SystemUIControlCenterHooks.BrightnessPctHook(lpparam)
        if (prefs.getBoolean("system_hidelsstatusbar")) SystemLockScreenMoreHooks.HideLockScreenStatusBarHook(lpparam)
        if (prefs.getBoolean("system_hidelsclock")) SystemLockScreenMoreHooks.HideLockScreenClockHook(lpparam)
        if (prefs.getBoolean("system_ls_force_systemfonts")) SystemUIStatusBarHooks.ForceClockUseSystemFontsHook(lpparam)
        if (prefs.getBoolean("system_hidelshint")) FeatureDispatcher.installById("hideLockScreenHint", systemuiRuntime)
        if (prefs.getBoolean("system_allowdirectreply")) SystemAudioAndVisualAndMoreHooks.AllowDirectReplyHook(lpparam)
        if (prefs.getBoolean("system_allownotifonkeyguard")) SystemAudioAndVisualAndMoreHooks.AllowAllKeyguardHook(lpparam)
        if (prefs.getBoolean("system_allownotiffloat")) SystemAudioAndVisualAndMoreHooks.AllowAllFloatHook(lpparam)
        if (prefs.getBoolean("system_hideqs")) SystemAudioAndVisualAndMoreHooks.HideQSHook(lpparam)
        if (prefs.getBoolean("system_lsalarm")) SystemAudioAndVisualAndMoreHooks.LockScreenAlarmHook(lpparam)
        if (prefs.getBoolean("system_statusbarcontrols")) SystemUIControlCenterHooks.StatusBarGesturesHook(lpparam)
        if (prefs.getBoolean("system_nonetspeedseparator")) FeatureDispatcher.installById("noNetworkSpeedSeparator", systemuiRuntime)
        if (prefs.getBoolean("system_statusbaricons_clock")) FeatureDispatcher.installById("hideIconsClock", systemuiRuntime)
        if (prefs.getBoolean("system_detailednetspeed_fakedualrow")
            || (!prefs.getBoolean("system_detailednetspeed")
                && (prefs.getBoolean("system_detailednetspeed_secunit")
                    || prefs.getBoolean("system_detailednetspeed_low")
                    )
                )
        ) {
            SystemUIStatusBarHooks.FormatNetworkSpeedHook(lpparam)
        }
        if (
            prefs.getInt("system_netspeed_fontsize", 13) > 13
            || prefs.getInt("system_netspeed_verticaloffset", 8) != 8
            || prefs.getBoolean("system_detailednetspeed")
            || prefs.getBoolean("system_detailednetspeed_fakedualrow")
            || prefs.getBoolean("system_netspeed_bold")
            || prefs.getBoolean("system_netspeed_use_clock_style")
            || prefs.getInt("system_netspeed_leftmargin", 0) > 0
            || prefs.getInt("system_netspeed_fixedcontent_width", 10) > 10
            || prefs.getInt("system_netspeed_rightmargin", 0) > 0
            || prefs.getStringAsInt("system_detailednetspeed_align", 1) > 1
        ) {
            SystemUIStatusBarHooks.NetSpeedStyleHook(lpparam)
        }
        if (prefs.getBoolean("system_taptounlock")) SystemAudioAndVisualAndMoreHooks.TapToUnlockHook(lpparam)
        if (prefs.getBoolean("system_nosos")) SystemSecurityAndSystemHooks.NoSOSHook(lpparam)
        if (prefs.getBoolean("system_morenotif")) SystemNotificationMoreHooks.MoreNotificationsHook(lpparam)
        if (prefs.getBoolean("system_charginginfo")) FeatureDispatcher.installById("chargingInfo", systemuiRuntime)
        if (prefs.getBoolean("system_secureqs")) SystemUILockScreenHooks.SecureQSTilesHook(lpparam)
        if (prefs.getBoolean("system_mutevisiblenotif")) FeatureDispatcher.installById("muteVisibleNotifications", systemuiRuntime)
        if (prefs.getBoolean("system_statusbaricons_battery1")) SystemStatusBarMoreHooks.HideIconsBattery1Hook(lpparam)
        if (prefs.getBoolean("system_statusbaricons_battery3")
            || prefs.getBoolean("system_statusbaricons_battery4")
            || prefs.getBoolean("system_statusbaricons_battery2")
        ) SystemStatusBarMoreHooks.HideIconsBattery2Hook(lpparam)
        if (prefs.getStringAsInt("system_statusbaricons_wifistandard", 1) > 1) SystemStatusBarMoreHooks.DisplayWifiStandardHook(lpparam)
        if (prefs.getBoolean("system_statusbaricons_signal")
            || prefs.getBoolean("system_statusbaricons_sim1")
            || prefs.getBoolean("system_statusbaricons_sim2")
            || prefs.getBoolean("system_statusbaricons_sim_nodata")
            || prefs.getBoolean("system_statusbaricons_roaming")
            || prefs.getBoolean("system_statusbaricons_volte")
        ) SystemUIStatusBarHooks.HideIconsSignalHook(lpparam)
        if (prefs.getBoolean("system_statusbaricons_vowifi")) SystemUIStatusBarHooks.HideIconsVoWiFiHook(lpparam)
        if (!prefs.getBoolean("system_statusbaricons_alarm") && prefs.getInt("system_statusbaricons_alarmn", 0) > 0) SystemStatusBarMoreHooks.HideIconsSelectiveAlarmHook(lpparam)
        if (prefs.getString("system_shortcut_app", "").isNotEmpty()
            || prefs.getString("system_calendar_app", "").isNotEmpty()
            || prefs.getString("system_clock_app", "").isNotEmpty()) SystemUINotificationHooks.ReplaceShortcutAppHook(lpparam)
        if (prefs.getStringAsInt("system_qshaptics", 1) > 1) SystemNotificationAndShareHooks.QSHapticHook(lpparam)
        if (prefs.getBoolean("system_qs_hideoperator")) SystemSettingsAndConnectivityHooks.HideCCOperatorHook(lpparam)
        if (prefs.getBoolean("system_cc_hideoperator_delimiter")) SystemSettingsAndConnectivityHooks.HideCCOperatorDelimiterHook(lpparam)
        if (prefs.getBoolean("system_cc_show_stepcount")
            || prefs.getBoolean("system_drawer_show_stepcount")
        ) SystemUIControlCenterHooks.ShowCCStepCountHook(lpparam)
        if (prefs.getBoolean("system_cc_disable_bluetooth_restrict")) SystemSettingsAndConnectivityHooks.DisableBluetoothRestrictHook(lpparam)
        if (prefs.getBoolean("system_cc_collapse_after_clicked")) SystemSettingsAndConnectivityHooks.CollapseCCAfterClickHook(lpparam)
        if (prefs.getBoolean("system_cc_switch_qsandnotification")) SystemUIControlCenterHooks.SwitchCCAndNotificationHook(lpparam)
        if (prefs.getStringAsInt("system_expandnotifs", 1) > 1) SystemStatusBarClockAndMoreHooks.ExpandNotificationsHook(lpparam)
        if (prefs.getStringAsInt("system_inactivebrightness", 1) > 1) SystemAudioAndVisualAndMoreHooks.InactiveBrightnessSliderHook(lpparam)
        if (prefs.getStringAsInt("system_mobiletypeicon", 1) > 1
            || prefs.getBoolean("system_networkindicator_mobile")
            || prefs.getBoolean("system_statusbar_mobiletype_show_wificonnected")
        ) {
            SystemUIStatusBarHooks.HideMobileNetworkIndicatorHook(lpparam)
        }
        if (prefs.getStringAsInt("system_statusbaricons_bluetooth", 1) > 1) SystemStatusBarMoreHooks.HideIconsBluetoothHook(lpparam)
        if (prefs.getBoolean("system_epm")) SystemUINotificationHooks.ExtendedPowerMenuHook(lpparam)

        val hideIconsActive =
            prefs.getBoolean("system_statusbaricons_wifi") ||
            prefs.getBoolean("system_statusbaricons_dualwifi") ||
            prefs.getBoolean("system_statusbaricons_alarm") ||
            prefs.getBoolean("system_statusbaricons_profile") ||
            prefs.getBoolean("system_statusbaricons_sound") ||
            prefs.getBoolean("system_statusbaricons_dnd") ||
            prefs.getBoolean("system_statusbaricons_secondspace") ||
            prefs.getBoolean("system_statusbaricons_headset") ||
            prefs.getBoolean("system_statusbaricons_wireless_headset") ||
            prefs.getBoolean("system_statusbaricons_nfc") ||
            prefs.getBoolean("system_statusbaricons_vpn") ||
            prefs.getBoolean("system_statusbaricons_airplane") ||
            prefs.getBoolean("system_statusbaricons_hotspot") ||
            prefs.getBoolean("system_statusbaricons_nosims") ||
            prefs.getBoolean("system_statusbaricons_gps") ||
            prefs.getBoolean("system_statusbaricons_btbattery") ||
            prefs.getBoolean("system_statusbaricons_ble_unlock") ||
            prefs.getBoolean("system_statusbaricons_volte")
        if (hideIconsActive) SystemUIStatusBarHooks.HideIconsHook(lpparam)

        if (
            prefs.getBoolean("system_statusbaricons_privacy")
            || prefs.getBoolean("system_statusbaricons_mute")
            || prefs.getBoolean("system_statusbaricons_speaker")
            || prefs.getBoolean("system_statusbaricons_record")
        ) SystemUIStatusBarHooks.HideIconsFromSystemManager(lpparam)
        if (prefs.getInt("system_messagingstylelines", 0) > 0) SystemFreeformAndMultiWindowHooks.MessagingStyleLinesHook(lpparam)
        if (prefs.getBoolean("system_betterpopups_allowfloat")) SystemFreeformAndMultiWindowHooks.BetterPopupsAllowFloatHook(lpparam)
        if (prefs.getBoolean("system_betterpopups_autoclose_expanded")) SystemNotificationMoreHooks.AutoDismissExpandedPopupsHook(lpparam)
        if (prefs.getBoolean("system_betterpopups_disablewhenmute")) SystemUINotificationHooks.DisableHeadsUpWhenMuteHook(lpparam)
        if (prefs.getBoolean("system_securecontrolcenter")) SystemFreeformAndMultiWindowHooks.SecureControlCenterHook(lpparam)
        if (prefs.getBoolean("system_minimalnotifview")) SystemNotificationMoreHooks.MinimalNotificationViewHook(lpparam)
        if (prefs.getBoolean("system_notifchannelsettings")) SystemNotificationMoreHooks.NotificationChannelSettingsHook(lpparam)
        if (prefs.getStringAsInt("system_maxsbicons", 0) != 0) SystemNotificationMoreHooks.MaxNotificationIconsHook(lpparam)
        if (prefs.getBoolean("system_statusbar_mobiletype_single")) {
            SystemUIStatusBarHooks.MobileTypeSingleHook(lpparam)
        }
        if (prefs.getBoolean("system_statusbar_dualsimin2rows")) {
            SystemUIStatusBarHooks.DualRowSignalHook(lpparam)
        }
        if (prefs.getBoolean("system_statusbar_dualrows")) {
            SystemUIStatusBarHooks.DualRowStatusbarHook(lpparam)
        }
        if (prefs.getInt("system_ccgridcolumns", 4) > 4 || prefs.getInt("system_ccgridrows", 4) != 4) SystemUIControlCenterHooks.SystemCCGridHook(lpparam)
        if (prefs.getStringAsInt("system_colorizenotifs", 1) > 1) SystemNotificationAndShareHooks.ColorizeNotificationCardHook(lpparam)
        if (prefs.getBoolean("system_notify_openinfw")) SystemUINotificationHooks.OpenNotifyInFloatingWindowHook(lpparam)
        if (prefs.getBoolean("system_fw_noblacklist")) SystemFreeformAndMultiWindowHooks.DisableSideBarSuggestionHook(lpparam)

        if (prefs.getBoolean("system_nosafevolume")) {
            SystemUIControlCenterHooks.HideSafeVolumeDlgHook(lpparam)
        }
        if (prefs.getBoolean("system_lockscreen_hidezenmode")) {
            SystemUILockScreenHooks.HideLockscreenZenModeHook(lpparam)
        }
        if (prefs.getBoolean("system_nopassword")) SystemLockScreenHooks.NoPasswordHook(lpparam)
    }

    @JvmStatic
    fun hasAnySystemUiStartupFeature(prefs: PrefMap<String, Any>): Boolean {
        if (hasAnyGlobalAction(prefs)) return true
        if (SystemStatusBarAndClockHooks.hasCustomStatusBarHeight(prefs)) return true
        if (prefs.getInt("controls_navbarheight", 19) > 19) return true
        if (prefs.getStringAsInt("various_showcallui", 0) > 0 || prefs.getBoolean("controls_volumecursor")) return true
        if (prefs.getBoolean("system_fivegtile") || prefs.getBoolean("system_cc_fpstile")) return true
        if (prefs.getInt("system_qsgridcolumns", 2) > 2 || prefs.getInt("system_qsgridrows", 1) > 1) return true
        if (prefs.getInt("system_qqsgridcolumns", 2) > 2) return true
        if (prefs.getBoolean("system_networkindicator_wifi")) return true
        if (prefs.getInt("system_drawer_blur", 100) < 100) return true
        if (prefs.getInt("system_chargeanimtime", 20) < 20) return true
        if (SystemNotificationPopupsHooks.hasCustomHideDelay(prefs)) return true
        if (prefs.getInt("system_netspeedinterval", 4) != 4) return true
        if (prefs.getInt("system_qsgridrows", 1) > 1 || prefs.getBoolean("system_qsnolabels")) return true
        if (prefs.getInt("system_lstimeout", 3) > 3) return true
        if (prefs.getInt("controls_fsg_assist_left_action", 1) > 1 || prefs.getInt("controls_fsg_assist_right_action", 1) > 1) return true
        if (prefs.getInt("controls_navbarleft_action", 1) > 1 || prefs.getInt("controls_navbarleftlong_action", 1) > 1 || prefs.getInt("controls_navbarright_action", 1) > 1 || prefs.getInt("controls_navbarrightlong_action", 1) > 1) return true
        if (prefs.getBoolean("system_scramblepin")) return true
        if (prefs.getBoolean("system_dttosleep")) return true
        if (prefs.getBoolean("system_noscreenlock_act")) return true
        if (prefs.getBoolean("system_detailednetspeed") && !prefs.getBoolean("system_detailednetspeed_fakedualrow")) return true
        if (prefs.getBoolean("system_albumartonlock")) return true
        if (prefs.getStringAsInt("system_expandheadups", 1) > 1) return true
        if (prefs.getBoolean("system_betterpopups_nohide")) return true
        if (prefs.getBoolean("system_betterpopups_swipedown")) return true
        if (prefs.getBoolean("system_betterpopups_center")) return true
        if (prefs.getBoolean("system_notifafterunlock")) return true
        if (prefs.getBoolean("system_notifrowmenu")) return true
        if (prefs.getBoolean("system_compactnotif")) return true
        if (prefs.getBoolean("system_removedismiss")) return true
        if (prefs.getBoolean("system_drawer_removeshortcut")) return true
        if (prefs.getBoolean("controls_nonavbar")) return true
        if (prefs.getBoolean("controls_hidenavbar_whenscreenshot")) return true
        if (prefs.getBoolean("controls_imebackalticon")) return true
        if (prefs.getBoolean("controls_hide_ime_dismiss_button")) return true
        if (prefs.getBoolean("system_visualizer")) return true
        if (prefs.getBoolean("system_nosilentvibrate") || prefs.getBoolean("system_qs_force_systemfonts") || prefs.getBoolean("system_volumetimer") || prefs.getBoolean("system_qsnolabels") || prefs.getBoolean("system_cc_volume_showpct") || prefs.getBoolean("system_volume_ios") || prefs.getBoolean("system_volumebar_blur_mtk") || prefs.getBoolean("system_cc_hidedate") || prefs.getBoolean("system_cc_hide_shortcuticons") || prefs.getBoolean("system_cc_clocktweak") || prefs.getBoolean("system_cc_tile_roundedrect") || prefs.getStringAsInt("system_cc_bluetooth_tile_style", 1) > 1 || (prefs.getBoolean("system_separatevolume") && prefs.getBoolean("system_separatevolume_slider")) || (prefs.getInt("system_volumedialogdelay_collapsed", 0) > 0 || prefs.getInt("system_volumedialogdelay_expanded", 0) > 0) || (prefs.getInt("system_volumeblur_collapsed", 0) > 0 || prefs.getInt("system_volumeblur_expanded", 0) > 0)) return true
        if (prefs.getBoolean("system_disableanynotif")) return true
        if (prefs.getBoolean("system_lockscreenshortcuts")) return true
        if (prefs.getBoolean("system_4gtolte") || (prefs.getBoolean("system_statusbar_mobiletype_single") && prefs.getString("system_statusbar_mobile_showname", "").isNotEmpty())) return true
        if ((prefs.getBoolean("system_statusbar_netspeed_atright") || prefs.getBoolean("system_statusbar_alarm_atright") || prefs.getBoolean("system_statusbar_sound_atright") || prefs.getBoolean("system_statusbar_dnd_atright") || prefs.getBoolean("system_statusbar_nfc_atright") || prefs.getBoolean("system_statusbar_btbattery_atright") || prefs.getBoolean("system_statusbar_headset_atright") || prefs.getBoolean("system_statusbar_vpn_atright")) || (prefs.getBoolean("system_statusbar_alarm_atleft") || prefs.getBoolean("system_statusbar_sound_atleft") || prefs.getBoolean("system_statusbar_dnd_atleft") || prefs.getBoolean("system_statusbar_gps_atleft")) || prefs.getBoolean("system_statusbar_netspeed_atleft") || (prefs.getBoolean("system_statusbar_dualrows") && prefs.getBoolean("system_statusbar_netspeed_atsecondrow")) || prefs.getBoolean("system_statusbaricons_wifi_mobile_atleft") || prefs.getBoolean("system_statusbaricons_swap_wifi_mobile")) return true
        if (prefs.getStringAsInt("system_statusbar_clock_position", 1) > 1 && !prefs.getBoolean("system_statusbar_dualrows")) return true
        if (prefs.getBoolean("system_statusbar_batterystyle") || prefs.getBoolean("system_statusbar_duo")) return true
        if (prefs.getBoolean("system_statusbar_batterytempandcurrent") || prefs.getBoolean("system_statusbar_showdevicetemperature")) return true
        if (prefs.getBoolean("system_statusbar_topmargin") && prefs.getBoolean("system_statusbar_topmargin_unset_lockscreen")) return true
        if (prefs.getBoolean("system_statusbar_horizmargin")) return true
        if (prefs.getBoolean("system_showpct")) return true
        if (prefs.getBoolean("system_hidelsstatusbar")) return true
        if (prefs.getBoolean("system_hidelsclock")) return true
        if (prefs.getBoolean("system_ls_force_systemfonts")) return true
        if (prefs.getBoolean("system_hidelshint")) return true
        if (prefs.getBoolean("system_allowdirectreply")) return true
        if (prefs.getBoolean("system_allownotifonkeyguard")) return true
        if (prefs.getBoolean("system_allownotiffloat")) return true
        if (prefs.getBoolean("system_hideqs")) return true
        if (prefs.getBoolean("system_lsalarm")) return true
        if (prefs.getBoolean("system_statusbarcontrols")) return true
        if (prefs.getBoolean("system_nonetspeedseparator")) return true
        if (prefs.getBoolean("system_statusbaricons_clock")) return true
        if (prefs.getBoolean("system_detailednetspeed_fakedualrow") || (!prefs.getBoolean("system_detailednetspeed") && (prefs.getBoolean("system_detailednetspeed_secunit") || prefs.getBoolean("system_detailednetspeed_low") ) )) return true
        if (prefs.getInt("system_netspeed_fontsize", 13) > 13 || prefs.getInt("system_netspeed_verticaloffset", 8) != 8 || prefs.getBoolean("system_detailednetspeed") || prefs.getBoolean("system_detailednetspeed_fakedualrow") || prefs.getBoolean("system_netspeed_bold") || prefs.getBoolean("system_netspeed_use_clock_style") || prefs.getInt("system_netspeed_leftmargin", 0) > 0 || prefs.getInt("system_netspeed_fixedcontent_width", 10) > 10 || prefs.getInt("system_netspeed_rightmargin", 0) > 0 || prefs.getStringAsInt("system_detailednetspeed_align", 1) > 1) return true
        if (prefs.getBoolean("system_taptounlock")) return true
        if (prefs.getBoolean("system_nosos")) return true
        if (prefs.getBoolean("system_morenotif")) return true
        if (prefs.getBoolean("system_charginginfo")) return true
        if (prefs.getBoolean("system_secureqs")) return true
        if (prefs.getBoolean("system_mutevisiblenotif")) return true
        if (prefs.getBoolean("system_statusbaricons_battery1")) return true
        if (prefs.getBoolean("system_statusbaricons_battery3") || prefs.getBoolean("system_statusbaricons_battery4") || prefs.getBoolean("system_statusbaricons_battery2")) return true
        if (prefs.getStringAsInt("system_statusbaricons_wifistandard", 1) > 1) return true
        if (prefs.getBoolean("system_statusbaricons_signal") || prefs.getBoolean("system_statusbaricons_sim1") || prefs.getBoolean("system_statusbaricons_sim2") || prefs.getBoolean("system_statusbaricons_sim_nodata") || prefs.getBoolean("system_statusbaricons_roaming") || prefs.getBoolean("system_statusbaricons_volte")) return true
        if (prefs.getBoolean("system_statusbaricons_vowifi")) return true
        if (!prefs.getBoolean("system_statusbaricons_alarm") && prefs.getInt("system_statusbaricons_alarmn", 0) > 0) return true
        if (prefs.getString("system_shortcut_app", "").isNotEmpty() || prefs.getString("system_calendar_app", "").isNotEmpty() || prefs.getString("system_clock_app", "").isNotEmpty()) return true
        if (prefs.getStringAsInt("system_qshaptics", 1) > 1) return true
        if (prefs.getBoolean("system_qs_hideoperator")) return true
        if (prefs.getBoolean("system_cc_hideoperator_delimiter")) return true
        if (prefs.getBoolean("system_cc_show_stepcount") || prefs.getBoolean("system_drawer_show_stepcount")) return true
        if (prefs.getBoolean("system_cc_disable_bluetooth_restrict")) return true
        if (prefs.getBoolean("system_cc_collapse_after_clicked")) return true
        if (prefs.getBoolean("system_cc_switch_qsandnotification")) return true
        if (prefs.getStringAsInt("system_expandnotifs", 1) > 1) return true
        if (prefs.getStringAsInt("system_inactivebrightness", 1) > 1) return true
        if (prefs.getStringAsInt("system_mobiletypeicon", 1) > 1 || prefs.getBoolean("system_networkindicator_mobile") || prefs.getBoolean("system_statusbar_mobiletype_show_wificonnected")) return true
        if (prefs.getStringAsInt("system_statusbaricons_bluetooth", 1) > 1) return true
        if (prefs.getBoolean("system_epm")) return true
        if ((prefs.getBoolean("system_statusbaricons_wifi") || prefs.getBoolean("system_statusbaricons_dualwifi") || prefs.getBoolean("system_statusbaricons_alarm") || prefs.getBoolean("system_statusbaricons_profile") || prefs.getBoolean("system_statusbaricons_sound") || prefs.getBoolean("system_statusbaricons_dnd") || prefs.getBoolean("system_statusbaricons_secondspace") || prefs.getBoolean("system_statusbaricons_headset") || prefs.getBoolean("system_statusbaricons_wireless_headset") || prefs.getBoolean("system_statusbaricons_nfc") || prefs.getBoolean("system_statusbaricons_vpn") || prefs.getBoolean("system_statusbaricons_airplane") || prefs.getBoolean("system_statusbaricons_hotspot") || prefs.getBoolean("system_statusbaricons_nosims") || prefs.getBoolean("system_statusbaricons_gps") || prefs.getBoolean("system_statusbaricons_btbattery") || prefs.getBoolean("system_statusbaricons_ble_unlock") || prefs.getBoolean("system_statusbaricons_volte"))) return true
        if (prefs.getBoolean("system_statusbaricons_privacy") || prefs.getBoolean("system_statusbaricons_mute") || prefs.getBoolean("system_statusbaricons_speaker") || prefs.getBoolean("system_statusbaricons_record")) return true
        if (prefs.getInt("system_messagingstylelines", 0) > 0) return true
        if (prefs.getBoolean("system_betterpopups_allowfloat")) return true
        if (prefs.getBoolean("system_betterpopups_autoclose_expanded")) return true
        if (prefs.getBoolean("system_betterpopups_disablewhenmute")) return true
        if (prefs.getBoolean("system_securecontrolcenter")) return true
        if (prefs.getBoolean("system_minimalnotifview")) return true
        if (prefs.getBoolean("system_notifchannelsettings")) return true
        if (prefs.getStringAsInt("system_maxsbicons", 0) != 0) return true
        if (prefs.getBoolean("system_statusbar_mobiletype_single")) return true
        if (prefs.getBoolean("system_statusbar_dualsimin2rows")) return true
        if (prefs.getBoolean("system_statusbar_dualrows")) return true
        if (prefs.getInt("system_ccgridcolumns", 4) > 4 || prefs.getInt("system_ccgridrows", 4) != 4) return true
        if (prefs.getStringAsInt("system_colorizenotifs", 1) > 1) return true
        if (prefs.getBoolean("system_notify_openinfw")) return true
        if (prefs.getBoolean("system_fw_noblacklist")) return true
        if (prefs.getBoolean("system_nosafevolume")) return true
        if (prefs.getBoolean("system_lockscreen_hidezenmode")) return true
        if (prefs.getBoolean("system_nopassword")) return true
        if (prefs.getBoolean("system_statusbar_topmargin")) return true
        if (prefs.getBoolean("system_cc_enable_style_switch")) return true
        if (prefs.getBoolean("system_qs_force_systemfonts")) return true
        if (prefs.getBoolean("system_detailednetspeed_fakedualrow")) return true
        if (prefs.getBoolean("system_volumetimer")) return true
        if (prefs.getBoolean("system_cc_tile_roundedrect")) return true
        if ((prefs.getInt("system_statusbar_iconsize", 6)) > 6) return true
        if (prefs.getBoolean("system_cc_show_stepcount")) return true
        if ((prefs.getBoolean("system_statusbaricons_swap_wifi_mobile")) || (prefs.getBoolean("system_statusbaricons_wifi_mobile_atleft"))) return true
        if (prefs.getBoolean("system_screenshot_overlay")) return true
        if (prefs.getBoolean("system_hidestatusbar_whenscreenshot")) return true
        if (prefs.getBoolean("system_statusbar_clocktweak") ||
                prefs.getBoolean("system_cc_clocktweak") ||
                prefs.getBoolean("system_cc_hidedate") ||
                prefs.getString("system_cc_dateformat", "").isNotEmpty()) return true
        if (prefs.getBoolean("system_hidemoreicon")) return true
        if (prefs.getBoolean("system_batteryindicator")) return true
        return false
    }

    private fun hasAnyGlobalAction(prefs: PrefMap<String, Any>): Boolean {
        for ((key, value) in prefs.asMap()) {
            if (isSystemUiGlobalActionKey(key) && preferenceInt(value, 1) > 1) return true
        }
        return volumeMediaPlayers(prefs).isNotEmpty()
    }

    /**
     * Returns true only for action keys that belong to the SystemUI / GlobalActions
     * domain. Launcher actions, app-internal actions and unknown action keys are
     * rejected by default (positive-domain gating).
     */
    @JvmStatic
    fun isSystemUiGlobalActionKey(key: String?): Boolean {
        if (key == null || !key.endsWith("_action")) return false
        val base = key.removePrefix("pref_key_")
        return base.startsWith("controls_") || base.startsWith("system_")
    }

    /**
     * Pure predicate for the restart-time guard. Returns true when the elapsed
     * time since the last recorded SystemUI restart is shorter than the guard
     * window, indicating that the heavy runtime setup should be skipped this pass.
     */
    @JvmStatic
    fun isWithinSystemUiRestartGuard(restartTime: Long, currentTime: Long): Boolean {
        return currentTime - restartTime < 10000
    }
}
