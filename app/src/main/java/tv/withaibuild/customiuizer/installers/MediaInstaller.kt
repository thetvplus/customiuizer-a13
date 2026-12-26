package tv.withaibuild.customiuizer.installers

import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.ScreenshotConfig
import tv.withaibuild.customiuizer.mods.SystemAudioAndVisualAndMoreHooks

/**
 * Installer for media packages (screenshot, gallery).
 */
object MediaInstaller {

    @JvmStatic
    fun install(lpparam: PackageReadyParam, pkg: String) {
        val prefs = MainModule.mPrefs
        if (pkg == "com.miui.screenshot") {
            if (prefs.getBoolean("system_screenshot")) {
                ScreenshotConfig.install(lpparam.classLoader)
            }
            val floatTime = prefs.getInt("system_screenshot_floattime", 0)
            if (floatTime > 0) {
                SystemAudioAndVisualAndMoreHooks.ScreenshotFloatTimeHook(lpparam)
            }
        } else if (pkg == "com.miui.gallery") {
            val folder = prefs.getStringAsInt("system_gallery_screenshots_path", 1)
            if (folder > 1) {
                SystemAudioAndVisualAndMoreHooks.GalleryScreenshotPathHook(lpparam)
            }
        }
    }
}
