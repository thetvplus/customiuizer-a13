package tv.withaibuild.customiuizer.installers

import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.Various

/**
 * Installer for the in-call UI package.
 */
object PhoneInstaller {

    @JvmStatic
    fun install(lpparam: PackageReadyParam) {
        val prefs = MainModule.mPrefs
        if (prefs.getStringAsInt("various_showcallui", 0) > 0) {
            Various.ShowCallUIHook(lpparam)
        }
        if (prefs.getBoolean("various_calluibright")) {
            Various.InCallBrightnessHook(lpparam)
        }
        if (prefs.getBoolean("various_answerinheadup")) {
            Various.AnswerCallInHeadUpHook(lpparam)
        }
    }
}
