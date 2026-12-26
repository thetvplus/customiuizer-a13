package tv.withaibuild.customiuizer.installers

import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.Controls
import tv.withaibuild.customiuizer.mods.Various

/**
 * Installer for input method packages.
 *
 * This installer replaces the inline package-name checks in {@link MainModule}
 * with one place responsible for all input method hooks.
 */
object InputMethodInstaller {

    @JvmStatic
    fun install(lpparam: PackageReadyParam, pkg: String) {
        val prefs = MainModule.mPrefs
        if (prefs.getBoolean("controls_volumecursor")) {
            Controls.VolumeCursorHook(lpparam)
        }

        if (prefs.getBoolean("controls_nonavbar_fix_inputmethod")
                && prefs.getBoolean("controls_nonavbar")) {
            Various.FixInputMethodBottomMarginHook(lpparam)
        }

        if (pkg.startsWith("com.google.android.inputmethod")) {
            if (prefs.getInt("various_gboardpadding_port", 0) > 0
                    || prefs.getInt("various_gboardpadding_land", 0) > 0) {
                Various.GboardPaddingHook(lpparam)
            }
        }
    }
}
