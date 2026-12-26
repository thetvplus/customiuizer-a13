package tv.withaibuild.customiuizer.installers

import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.Controls
import tv.withaibuild.customiuizer.mods.SystemDisplayAndWindowHooks
import tv.withaibuild.customiuizer.mods.SystemStatusBarAndClockHooks
import tv.withaibuild.customiuizer.mods.catalog.FeatureDispatcher
import tv.withaibuild.customiuizer.mods.catalog.FeatureRuntime
import tv.withaibuild.customiuizer.utils.PrefMap

object AndroidPackageInstaller {

    /**
     * Returns true if any android-package feature is enabled.
     *
     * This is an intentionally plain OR of the relevant preferences. It lets the
     * installer return early when no feature is enabled, avoiding FeatureRuntime,
     * FeatureDispatcher and the global preference listener.
     */
    @JvmStatic
    fun isAnyFeatureEnabled(prefs: PrefMap<String, Any>): Boolean {
        return SystemStatusBarAndClockHooks.hasCustomStatusBarHeight(prefs)
            || prefs.getInt("controls_navbarheight", 19) > 19
            || prefs.getStringAsInt("system_allrotations2", 1) > 1
            || prefs.getStringAsInt("system_rotateanim", 1) > 1
            || prefs.getBoolean("system_cleanshare")
            || prefs.getBoolean("system_cleanopenwith")
    }

    @JvmStatic
    fun install(lpparam: PackageReadyParam, watchPreferences: Runnable) {
        val prefs = MainModule.mPrefs
        val pkg = lpparam.packageName
        if (pkg != "android") return

        if (!isAnyFeatureEnabled(prefs)) {
            return
        }

        if (SystemStatusBarAndClockHooks.hasCustomStatusBarHeight(prefs)) SystemStatusBarAndClockHooks.StatusBarHeightRes()
        if (prefs.getInt("controls_navbarheight", 19) > 19) Controls.NavbarHeightRes()

        var listenerNeeded = false

        if (prefs.getBoolean("system_cleanshare") || prefs.getBoolean("system_cleanopenwith")) {
            val androidRuntime = FeatureDispatcher.createRuntime(pkg, lpparam, lpparam.classLoader, prefs)

            if (prefs.getBoolean("system_cleanshare")) {
                if (FeatureDispatcher.installById("cleanShareMenu", androidRuntime)) {
                    listenerNeeded = true
                }
            }
            if (prefs.getBoolean("system_cleanopenwith")) {
                if (FeatureDispatcher.installById("cleanOpenWithMenu", androidRuntime)) {
                    listenerNeeded = true
                }
            }
        }

        if (prefs.getStringAsInt("system_allrotations2", 1) > 1) {
            MainModule.getResHooks().setObjectReplacement("android", "bool", "config_allowAllRotations", prefs.getStringAsInt("system_allrotations2", 1) == 2)
        }
        if (prefs.getStringAsInt("system_rotateanim", 1) > 1) SystemDisplayAndWindowHooks.RotationAnimationRes()

        if (listenerNeeded) watchPreferences.run()
    }
}
