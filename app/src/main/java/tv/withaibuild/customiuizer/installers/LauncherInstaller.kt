package tv.withaibuild.customiuizer.installers

import android.app.Application
import android.content.Context
import java.util.concurrent.atomic.AtomicBoolean
import tv.withaibuild.customiuizer.utils.PrefMap

import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.Controls
import tv.withaibuild.customiuizer.mods.LauncherAnimationHooks
import tv.withaibuild.customiuizer.mods.LauncherDockBackground
import tv.withaibuild.customiuizer.mods.recents.IosDeck
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.LauncherFolderHooks
import tv.withaibuild.customiuizer.mods.LauncherGestureHooks
import tv.withaibuild.customiuizer.mods.LauncherIconHooks
import tv.withaibuild.customiuizer.mods.LauncherLayoutHooks
import tv.withaibuild.customiuizer.mods.LauncherSystemHooks
import tv.withaibuild.customiuizer.mods.SystemFreeformAndMultiWindowHooks
import tv.withaibuild.customiuizer.mods.SystemStatusBarAndClockHooks
import tv.withaibuild.customiuizer.mods.catalog.FeatureDispatcher

object LauncherInstaller {

    // Startup family predicate for Launcher

    @JvmStatic
    fun installPackageReady(lpparam: PackageReadyParam) {
        val prefs = MainModule.mPrefs
        if (prefs.getInt("launcher_horizmargin", 0) > 0) LauncherLayoutHooks.HorizontalSpacingRes()
        if (prefs.getInt("launcher_indicatorheight", 9) > 9) LauncherLayoutHooks.IndicatorHeightRes()
        if (prefs.getInt("launcher_indicator_topmargin", 0) > 0) LauncherLayoutHooks.IndicatorMarginTopHook(lpparam)
        if (prefs.getBoolean("launcher_unlockgrids")) {
            LauncherLayoutHooks.UnlockGridsRes()
            LauncherLayoutHooks.UnlockGridsHook(lpparam)
        }
        if (prefs.getBoolean("launcher_docktitles")) LauncherLayoutHooks.ShowHotseatTitlesRes()
        if (prefs.getBoolean("launcher_disable_log")) {
            LauncherSystemHooks.DisableLauncherLogHook(lpparam)
        }
        if (prefs.getInt("launcher_topmargin", 0) > 0) LauncherLayoutHooks.WorkspaceCellPaddingTopHook(lpparam)
        if (prefs.getInt("launcher_dock_topmargin", 0) > 0) LauncherLayoutHooks.DockMarginTopHook(lpparam)
        if (prefs.getInt("launcher_dock_bottommargin", 0) > 0) LauncherLayoutHooks.DockMarginBottomHook(lpparam)
        if (prefs.getInt("launcher_dock_height", 60) > 60) LauncherLayoutHooks.DockHeightHook(lpparam)
    }

    @JvmStatic
    fun handleLoadLauncher(lpparam: PackageReadyParam) {
        val prefs = MainModule.mPrefs
        var closeOnLaunch = false
        val launcherRuntime = FeatureDispatcher.createRuntime(lpparam.packageName, lpparam, lpparam.classLoader, prefs)
        if (prefs.getInt("launcher_swipedown_action", 1) != 1 ||
                prefs.getInt("launcher_swipeup_action", 1) != 1 ||
                prefs.getInt("launcher_swipedown2_action", 1) != 1 ||
                prefs.getInt("launcher_swipeup2_action", 1) != 1) LauncherGestureHooks.HomescreenSwipesHook(lpparam)
        if (prefs.getInt("launcher_swipeleft_action", 1) != 1 ||
                prefs.getInt("launcher_swiperight_action", 1) != 1) LauncherGestureHooks.HotSeatSwipesHook(lpparam)
        if (prefs.getInt("launcher_shake_action", 1) != 1) LauncherGestureHooks.ShakeHook(lpparam)
        if (prefs.getInt("launcher_doubletap_action", 1) != 1) LauncherGestureHooks.LauncherDoubleTapHook(lpparam)
        if (prefs.getInt("launcher_pinch_action", 1) != 1) LauncherGestureHooks.LauncherPinchHook(lpparam)
        if (prefs.getInt("launcher_folder_cols", 1) > 1) FeatureDispatcher.installById("folderColumns", launcherRuntime)
        if (prefs.getInt("launcher_iconscale", 45) > 45) LauncherIconHooks.IconScaleHook(lpparam)
        if (prefs.getInt("launcher_titlefontsize", 5) > 5) LauncherIconHooks.TitleFontSizeHook(lpparam)
        if (prefs.getInt("launcher_titletopmargin", 0) > 0) FeatureDispatcher.installById("titleTopMargin", launcherRuntime)
        FeatureDispatcher.installById("noClockHide", launcherRuntime)
        if (prefs.getBoolean("launcher_renameapps")) LauncherIconHooks.RenameShortcutsHook(lpparam)
        if (prefs.getBoolean("launcher_darkershadow")) LauncherIconHooks.TitleShadowHook(lpparam)
        if (prefs.getBoolean("controls_nonavbar")) LauncherLayoutHooks.HideNavBarHook(lpparam)
        if (prefs.getBoolean("launcher_infinitescroll")) LauncherLayoutHooks.InfiniteScrollHook(lpparam)
        if (prefs.getBoolean("launcher_hidetitles")) FeatureDispatcher.installById("hideLauncherTitles", launcherRuntime)
        if (prefs.getBoolean("launcher_fixlaunch")) FeatureDispatcher.installById("fixAppInfoLaunch", launcherRuntime)
        FeatureDispatcher.installById("noWidgetOnly", launcherRuntime)
        if (prefs.getBoolean("launcher_sensorportrait")) LauncherAnimationHooks.ReverseLauncherPortraitHook(lpparam)
        if (prefs.getBoolean("launcher_unlockhotseat")) LauncherLayoutHooks.MaxHotseatIconsCountHook(lpparam)
        if (prefs.getStringAsInt("launcher_closefolders", 1) > 1) {
            LauncherFolderHooks.CloseFolderOnLaunchHook(lpparam)
            closeOnLaunch = true
        }
        if (lpparam.packageName == "com.miui.home") {
            if (prefs.getBoolean("launcher_dock_background")) {
                ModuleHelper.guarded("Dock") { LauncherDockBackground.install(lpparam) }
            }
            if (prefs.getBoolean("system_recents_ios18_deck")) IosDeck.install(lpparam.classLoader)
            if (prefs.getInt("system_recents_blur", 100) < 100) LauncherAnimationHooks.RecentsBlurRatioHook(lpparam)
            if (prefs.getInt("controls_fsg_coverage", 60) != 60) Controls.BackGestureAreaHeightHook(lpparam)
            if (prefs.getInt("controls_fsg_width", 100) > 100) Controls.BackGestureAreaWidthHook(lpparam)
            if (prefs.getBoolean("controls_fsg_horiz")) LauncherGestureHooks.FSGesturesHook(lpparam)
            if (prefs.getBoolean("system_removecleaner")) SystemStatusBarAndClockHooks.HideMemoryCleanHook(lpparam, true)
            if (prefs.getBoolean("system_recents_disable_wallpaperscale") || prefs.getBoolean("launcher_disable_wallpaperscale")) LauncherAnimationHooks.DisableLauncherWallpaperScale(lpparam)
            if (prefs.getBoolean("system_fw_sticky")) LauncherSystemHooks.StickyFloatingWindowsLauncherHook(lpparam)
            if (prefs.getBoolean("system_recents_hide_statusbar")) LauncherSystemHooks.HideStatusBarInRecentsHook(lpparam)
            if (prefs.getBoolean("system_fw_splitscreen")) SystemFreeformAndMultiWindowHooks.MultiWindowPlusHook(lpparam)
            if (prefs.getBoolean("launcher_fixanim")) LauncherAnimationHooks.FixAnimHook(lpparam)
            if (prefs.getBoolean("launcher_hideseekpoints")) LauncherLayoutHooks.HideSeekPointsHook(lpparam)
            if (prefs.getBoolean("launcher_privacyapps_gest")
                || prefs.getInt("launcher_spread_action", 1) != 1) LauncherFolderHooks.PrivacyFolderHook(lpparam)
            if (prefs.getBoolean("system_hidefromrecents")) LauncherSystemHooks.HideFromRecentsHook(lpparam)
            if (prefs.getBoolean("launcher_folderblur_disable")
                || prefs.getInt("launcher_folderblur_opacity", 0) > 0) LauncherFolderHooks.FolderBlurHook(lpparam)
            if (prefs.getBoolean("launcher_nounlockanim")) FeatureDispatcher.installById("noUnlockAnimation", launcherRuntime)
            if (prefs.getBoolean("launcher_nozoomanim")) LauncherAnimationHooks.NoZoomAnimationHook(lpparam)
            if (prefs.getBoolean("launcher_oldlaunchanim")) LauncherAnimationHooks.UseOldLaunchAnimationHook(lpparam)
            if (prefs.getBoolean("launcher_closedrawer")) {
                LauncherSystemHooks.CloseDrawerOnLaunchHook(lpparam)
                closeOnLaunch = true
            }
            if (prefs.getInt("launcher_horizwidgetmargin", 0) > 0) LauncherLayoutHooks.HorizontalWidgetSpacingHook(lpparam)
            if (prefs.getInt("controls_fsg_assist_left_action", 1) > 1
                || prefs.getInt("controls_fsg_assist_right_action", 1) > 1
            ) LauncherGestureHooks.AssistGestureActionHook(lpparam)
            if (prefs.getInt("controls_fsg_swipeandstop_action", 1) > 1) LauncherGestureHooks.SwipeAndStopActionHook(lpparam)
        }
        if (closeOnLaunch) LauncherFolderHooks.CloseFolderOrDrawerOnLaunchShortcutMenuHook(lpparam)
        if (prefs.getBoolean("system_resizablewidgets")) LauncherLayoutHooks.ResizableWidgetsHook(lpparam)
    }

    @JvmStatic
    fun installApplication(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethodWithId(Application::class.java, "attach", XposedHelpers.HOOK_ID_APPLICATION_ATTACH, Context::class.java, object : MethodHook() {
            private val installed = AtomicBoolean()
            override fun after(param: AfterHookCallback) {
                if (param.isSkipped || param.throwable != null || installed.get()) return
                if (!isTargetPackage(param.thisObject, lpparam) || !installed.compareAndSet(false, true)) return
                handleLoadLauncher(lpparam)
            }
        })
    }

    /**
     * Verifies the hooked Application instance belongs to the package this installer was
     * registered for. This prevents a foreign package's Application.attach in the same
     * process from re-running legacy hook installation with a stale lpparam.
     */
    @JvmStatic
    fun isTargetPackage(thisObject: Any?, lpparam: PackageReadyParam): Boolean {
        return thisObject is Application && lpparam.packageName == thisObject.packageName
    }

    // Startup family predicates for Launcher

    @JvmStatic
    fun hasAnyLauncherPackageReadyFeature(prefs: PrefMap<String, Any>): Boolean {
        if (prefs.getInt("launcher_horizmargin", 0) > 0) return true
        if (prefs.getInt("launcher_indicatorheight", 9) > 9) return true
        if (prefs.getInt("launcher_indicator_topmargin", 0) > 0) return true
        if (prefs.getBoolean("launcher_unlockgrids")) return true
        if (prefs.getBoolean("launcher_docktitles")) return true
        if (prefs.getBoolean("launcher_disable_log")) return true
        if (prefs.getInt("launcher_topmargin", 0) > 0) return true
        if (prefs.getInt("launcher_dock_topmargin", 0) > 0) return true
        if (prefs.getInt("launcher_dock_bottommargin", 0) > 0) return true
        if (prefs.getInt("launcher_dock_height", 60) > 60) return true
        return false
    }

    @JvmStatic
    fun hasAnyLauncherApplicationFeature(prefs: PrefMap<String, Any>): Boolean {
        if (prefs.getInt("launcher_swipedown_action", 1) != 1 ||
                prefs.getInt("launcher_swipeup_action", 1) != 1 ||
                prefs.getInt("launcher_swipedown2_action", 1) != 1 ||
                prefs.getInt("launcher_swipeup2_action", 1) != 1) return true
        if (prefs.getInt("launcher_swipeleft_action", 1) != 1 ||
                prefs.getInt("launcher_swiperight_action", 1) != 1) return true
        if (prefs.getInt("launcher_shake_action", 1) != 1) return true
        if (prefs.getInt("launcher_doubletap_action", 1) != 1) return true
        if (prefs.getInt("launcher_pinch_action", 1) != 1) return true
        if (prefs.getInt("launcher_folder_cols", 1) > 1) return true
        if (prefs.getInt("launcher_iconscale", 45) > 45) return true
        if (prefs.getInt("launcher_titlefontsize", 5) > 5) return true
        if (prefs.getInt("launcher_titletopmargin", 0) > 0) return true
        if (prefs.getBoolean("launcher_renameapps")) return true
        if (prefs.getBoolean("launcher_darkershadow")) return true
        if (prefs.getBoolean("controls_nonavbar")) return true
        if (prefs.getBoolean("launcher_infinitescroll")) return true
        if (prefs.getBoolean("launcher_hidetitles")) return true
        if (prefs.getBoolean("launcher_fixlaunch")) return true
        if (prefs.getBoolean("launcher_sensorportrait")) return true
        if (prefs.getBoolean("launcher_unlockhotseat")) return true
        if (prefs.getStringAsInt("launcher_closefolders", 1) > 1) return true
        if (prefs.getInt("system_recents_blur", 100) < 100) return true
        if (prefs.getInt("controls_fsg_coverage", 60) != 60) return true
        if (prefs.getInt("controls_fsg_width", 100) > 100) return true
        if (prefs.getBoolean("controls_fsg_horiz")) return true
        if (prefs.getBoolean("system_removecleaner")) return true
        if (prefs.getBoolean("system_recents_disable_wallpaperscale") || prefs.getBoolean("launcher_disable_wallpaperscale")) return true
        if (prefs.getBoolean("system_fw_sticky")) return true
        if (prefs.getBoolean("launcher_dock_background") || prefs.getBoolean("system_recents_ios18_deck")) return true
        if (prefs.getBoolean("system_recents_hide_statusbar")) return true
        if (prefs.getBoolean("system_fw_splitscreen")) return true
        if (prefs.getBoolean("launcher_fixanim")) return true
        if (prefs.getBoolean("launcher_hideseekpoints")) return true
        if (prefs.getBoolean("launcher_privacyapps_gest") || prefs.getInt("launcher_spread_action", 1) != 1) return true
        if (prefs.getBoolean("system_hidefromrecents")) return true
        if (prefs.getBoolean("launcher_folderblur_disable") || prefs.getInt("launcher_folderblur_opacity", 0) > 0) return true
        if (prefs.getBoolean("launcher_nounlockanim")) return true
        if (prefs.getBoolean("launcher_nozoomanim")) return true
        if (prefs.getBoolean("launcher_oldlaunchanim")) return true
        if (prefs.getBoolean("launcher_closedrawer")) return true
        if (prefs.getInt("launcher_horizwidgetmargin", 0) > 0) return true
        if (prefs.getInt("controls_fsg_assist_left_action", 1) > 1 || prefs.getInt("controls_fsg_assist_right_action", 1) > 1) return true
        if (prefs.getInt("controls_fsg_swipeandstop_action", 1) > 1) return true
        if (prefs.getBoolean("system_resizablewidgets")) return true
        if (prefs.getBoolean("launcher_noclockhide")) return true
        if (prefs.getBoolean("launcher_nowidgetonly")) return true
        return false
    }

    @JvmStatic
    fun hasAnyLauncherStartupFeature(prefs: PrefMap<String, Any>): Boolean {
        return hasAnyLauncherPackageReadyFeature(prefs) || hasAnyLauncherApplicationFeature(prefs)
    }
}
