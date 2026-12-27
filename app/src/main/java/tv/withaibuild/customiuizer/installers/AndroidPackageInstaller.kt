package tv.withaibuild.customiuizer.installers

import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.Controls
import tv.withaibuild.customiuizer.mods.SystemDisplayAndWindowHooks
import tv.withaibuild.customiuizer.mods.SystemStatusBarAndClockHooks
import tv.withaibuild.customiuizer.mods.catalog.FeatureDispatcher
import tv.withaibuild.customiuizer.utils.PrefMap

object AndroidPackageInstaller {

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
    fun install(lpparam: PackageReadyParam) {
        val prefs = MainModule.mPrefs
        val pkg = lpparam.packageName
        if (pkg != "android") return

        if (!isAnyFeatureEnabled(prefs)) {
            return
        }

        if (SystemStatusBarAndClockHooks.hasCustomStatusBarHeight(prefs)) SystemStatusBarAndClockHooks.StatusBarHeightRes()
        if (prefs.getInt("controls_navbarheight", 19) > 19) Controls.NavbarHeightRes()

        if (prefs.getBoolean("system_cleanshare") || prefs.getBoolean("system_cleanopenwith")) {
            val androidRuntime = FeatureDispatcher.createRuntime(pkg, lpparam, lpparam.classLoader, prefs)

            if (prefs.getBoolean("system_cleanshare")) {
                FeatureDispatcher.installById("cleanShareMenu", androidRuntime)
            }
            if (prefs.getBoolean("system_cleanopenwith")) {
                FeatureDispatcher.installById("cleanOpenWithMenu", androidRuntime)
            }
        }

        if (prefs.getStringAsInt("system_allrotations2", 1) > 1) {
            MainModule.getResHooks().setObjectReplacement("android", "bool", "config_allowAllRotations", prefs.getStringAsInt("system_allrotations2", 1) == 2)
        }
        if (prefs.getStringAsInt("system_rotateanim", 1) > 1) SystemDisplayAndWindowHooks.RotationAnimationRes()
    }
}
