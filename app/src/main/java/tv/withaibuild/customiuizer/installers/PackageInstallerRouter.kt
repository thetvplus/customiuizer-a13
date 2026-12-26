package tv.withaibuild.customiuizer.installers

import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.Various

/**
 * Installer for the MIUI package installer package.
 */
object PackageInstallerRouter {

    @JvmStatic
    fun install(lpparam: PackageReadyParam) {
        val prefs = MainModule.mPrefs
        val pkg = lpparam.packageName
        if (pkg == "com.miui.packageinstaller") {
            if (prefs.getBoolean("various_miuiinstaller")) Various.MiuiPackageInstallerHook(lpparam)
            if (prefs.getBoolean("various_installappinfo")) Various.AppInfoDuringMiuiInstallHook(lpparam)
            if (prefs.getBoolean("various_installer_purify")) Various.PurePackageInstallerHook(lpparam)
        }
    }
}
