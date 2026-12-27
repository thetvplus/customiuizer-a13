package tv.withaibuild.customiuizer.installers

import android.app.Application
import android.content.Context
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.Controls
import tv.withaibuild.customiuizer.mods.SystemAudioAndVisualAndMoreHooks
import tv.withaibuild.customiuizer.mods.SystemStatusBarAndClockHooks
import tv.withaibuild.customiuizer.mods.Various
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.volumeMediaPlayers
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Installer for generic applications that are not part of a dedicated process scope.
 */
object GenericAppInstaller {

    @JvmStatic
    fun install(lpparam: PackageReadyParam, pkg: String) {
        val prefs = MainModule.mPrefs
        if (pkg == "com.lbe.security.miui") {
            if (prefs.getStringAsInt("various_clipboard_defaultaction", 1) > 1) {
                Various.SmartClipboardActionHook(lpparam)
            }
        }

        if (prefs.getBoolean("various_alarmcompat")
                && prefs.getStringSet("various_alarmcompat_apps").contains(pkg)) {
            Various.AlarmCompatHook(pkg)
        }

        val isStatusBarColor = prefs.getBoolean("system_statusbarcolor") && prefs.getStringSet("system_statusbarcolor_apps").contains(pkg)
        val isNoOverscroll = prefs.getBoolean("system_nooverscroll") && prefs.getStringSet("system_nooverscroll_apps").contains(pkg)
        val controlMedia = pkg in volumeMediaPlayers(prefs)

        if (isStatusBarColor || isNoOverscroll || controlMedia) {
            ModuleHelper.findAndHookMethodWithId(Application::class.java, "attach", XposedHelpers.HOOK_ID_APPLICATION_ATTACH, Context::class.java, object : MethodHook() {
                private val installed = AtomicBoolean()

                override fun after(param: AfterHookCallback) {
                    if (param.isSkipped || param.throwable != null || installed.get()) return
                    if (!isTargetPackage(param.thisObject, lpparam) || !installed.compareAndSet(false, true)) return
                    if (isStatusBarColor) {
                        SystemStatusBarAndClockHooks.StatusBarBackgroundCompatHook(lpparam)
                        SystemStatusBarAndClockHooks.StatusBarBackgroundHook(lpparam)
                    }
                    if (isNoOverscroll) SystemAudioAndVisualAndMoreHooks.NoOverscrollAppHook(lpparam)
                    if (controlMedia) Controls.VolumeMediaPlayerHook(lpparam)
                }
            })
        }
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
}
