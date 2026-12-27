package tv.withaibuild.customiuizer.mods

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.Window
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.lang.reflect.Modifier
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.HookScope
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers

object LauncherAnimationHooks {

    internal fun scaleStiffness(stiffness: Float, scale: Float): Float {
        if (scale == 1f || !scale.isFinite() || scale < 0f || !stiffness.isFinite() || stiffness <= 0f) return stiffness
        // Spring duration varies with the inverse square root of stiffness.
        val duration = if (scale == 0f) 0.01 else scale.toDouble()
        val adjusted = (stiffness / (duration * duration)).toFloat()
        return if (adjusted.isFinite() && adjusted > 0f) adjusted else stiffness
    }

    @JvmStatic
    fun FixAnimHook(lpparam: PackageReadyParam) {
        val loader = lpparam.classLoader
        val force = XposedHelpers.findMethodExactIfExists("com.miui.home.launcher.animate.SpringAnimator",
            loader, "getSpringForce", Float::class.javaPrimitiveType, Float::class.javaPrimitiveType, Float::class.javaPrimitiveType)
        if (force != null && Modifier.isStatic(force.modifiers) &&
            force.returnType.name == "androidx.dynamicanimation.animation.SpringForce") {
            ModuleHelper.hookMethod(force, object : MethodHook() {
                override fun intercept(chain: XposedInterface.Chain): Any? {
                    val scale = ValueAnimator.getDurationScale()
                    if (scale == 1f) return chain.proceed()
                    val original = chain.getArg(2) as Float
                    val adjusted = scaleStiffness(original, scale)
                    if (adjusted == original) return chain.proceed()
                    return chain.proceed(chain.args.toTypedArray().also { it[2] = adjusted })
                }
            })
        }

        // A13 initializes six SpringForce objects directly, outside SpringAnimator.
        val rect = XposedHelpers.findClassIfExists("com.miui.home.recents.util.RectFSpringAnim", loader) ?: return
        val init = XposedHelpers.findMethodExactIfExists(rect, "initAllAnimations")
            ?: XposedHelpers.findMethodExactIfExists(rect, "start") ?: return
        if (Modifier.isStatic(init.modifiers) || init.returnType != Void.TYPE) return
        val fields = arrayOf("mCenterXStiffness", "mCenterYStiffness", "mWidthStiffness",
            "mRadiusStiffness", "mAlphaStiffness", "mRatioStiffness").map { name ->
            val field = XposedHelpers.findFieldIfExists(rect, name)
                ?: if (name == "mRatioStiffness") XposedHelpers.findFieldIfExists(rect, "mRadioStiffness") else null
            if (field == null || field.type != Float::class.javaPrimitiveType ||
                Modifier.isStatic(field.modifiers) || Modifier.isFinal(field.modifiers)) return
            field
        }.toTypedArray()
        ModuleHelper.hookMethod(init, object : MethodHook() {
            override fun intercept(chain: XposedInterface.Chain): Any? {
                val scale = ValueAnimator.getDurationScale()
                if (scale == 1f || scale < 0f || !scale.isFinite()) return chain.proceed()
                val host = chain.thisObject
                val original = FloatArray(fields.size) { fields[it].getFloat(host) }
                try {
                    for (i in fields.indices) fields[i].setFloat(host, scaleStiffness(original[i], scale))
                    return chain.proceed()
                } finally {
                    for (i in fields.indices) fields[i].setFloat(host, original[i])
                }
            }
        })
    }

    @JvmStatic
    fun NoUnlockAnimationHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.miui.launcher.utils.MiuiSettingsUtils", lpparam.classLoader,
            "isSystemAnimationOpen", Context::class.java, Boolean::class.javaPrimitiveType, HookerClassHelper.returnConstant(false))
    }

    @JvmStatic
    fun NoZoomAnimationHook(lpparam: PackageReadyParam) {
        val utils = XposedHelpers.findClassIfExists("com.miui.home.recents.util.SpringAnimationUtils", lpparam.classLoader) ?: return
        for (method in arrayOf("startShortcutMenuLayerFadeOutAnim", "startShortcutMenuLayerFadeInAnim")) {
            ModuleHelper.findAndHookMethod(utils, method, "com.miui.home.launcher.ShortcutMenuLayer",
                "com.miui.home.recents.util.MultiAnimationEndDetector", HookerClassHelper.DO_NOTHING)
        }
    }

    @JvmStatic
    fun UseOldLaunchAnimationHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.miui.home.recents.QuickstepAppTransitionManagerImpl", lpparam.classLoader,
            "hasControlRemoteAppTransitionPermission", HookerClassHelper.returnConstant(false))
    }

    @JvmStatic
    fun ReverseLauncherPortraitHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.miui.home.launcher.Launcher", lpparam.classLoader, "onCreate", Bundle::class.java, object : MethodHook() {
            @SuppressLint("SourceLockedOrientationActivity")
            override fun after(param: AfterHookCallback) {
                if (param.isSkipped || param.throwable != null) return
                val act = param.thisObject as? Activity ?: return
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }
        })
    }

    @JvmStatic
    fun RecentsBlurRatioHook(lpparam: PackageReadyParam) {
        val loader = lpparam.classLoader
        val utils = XposedHelpers.findClassIfExists("com.miui.home.launcher.common.BlurUtils", loader) ?: return
        val launcher = XposedHelpers.findClassIfExists("com.miui.home.launcher.Launcher", loader) ?: return
        val scope = HookScope()
        val enter = object : MethodHook() {
            override fun intercept(chain: XposedInterface.Chain): Any? {
                // The launcher decides whether this gesture and blur mode need a blur at all.
                return scope.proceed(chain, (chain.getArg(0) as? Activity)?.window)
            }
        }
        if (ModuleHelper.findAndHookMethod(utils, "fastBlur", Float::class.javaPrimitiveType, Window::class.java,
                Boolean::class.javaPrimitiveType, object : MethodHook() {
                    override fun intercept(chain: XposedInterface.Chain): Any? {
                        if (chain.getArg(0) != 1f || !scope.owns(chain.getArg(1))) return chain.proceed()
                        val ratio = recentsBlurRatio()
                        if (ratio == 1f) return chain.proceed()
                        return chain.proceed(chain.args.toTypedArray().also { it[0] = ratio })
                    }
                }) != null) {
            ModuleHelper.findAndHookMethodSilently(utils, "fastBlurWhenEnterRecents", launcher,
                "com.miui.home.launcher.LauncherState", Boolean::class.javaPrimitiveType, enter)
            ModuleHelper.findAndHookMethodSilently(utils, "fastBlurWhenGestureResetTaskView", launcher,
                Boolean::class.javaPrimitiveType, enter)
        }

        // This path posts a Runnable. Scale its captured progress before dispatch.
        val folder = XposedHelpers.findMethodExactIfExists(launcher, "isFolderShowing") ?: return
        ModuleHelper.findAndHookMethodSilently(utils, "fastBlurWhenUseCompleteRecentsBlur", launcher,
            Float::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    val progress = param.getArg(1) as Float
                    if (progress <= 0f || progress > 1f || !progress.isFinite()) return
                    val ratio = recentsBlurRatio()
                    if (ratio == 1f || folder.invoke(param.getArg(0) ?: return) != false) return
                    param.args[1] = progress * ratio
                }
            })
    }

    private fun recentsBlurRatio() =
        MainModule.mPrefs.getInt("pref_key_system_recents_blur", 100).coerceIn(0, 100) / 100f

    @JvmStatic
    fun DisableUnlockWallpaperScale(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.miui.miwallpaper.manager.WallpaperServiceController", lpparam.classLoader, "noNeedDesktopWallpaperScaleAnim", HookerClassHelper.returnConstant(true))
    }

    @JvmStatic
    fun DisableLauncherWallpaperScale(lpparam: PackageReadyParam) {
        val loader = lpparam.classLoader
        if (MainModule.mPrefs.getBoolean("launcher_disable_wallpaperscale")) {
            // Keep animateWallpaperZoom's mZoomedIn bookkeeping and the ROM's ZOOM_ENABLED flag.
            ModuleHelper.findAndHookMethodSilently("com.miui.home.launcher.wallpaper.WallpaperZoomManager", loader,
                "animateZoomOutTo", Float::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, HookerClassHelper.DO_NOTHING)
            ModuleHelper.findAndHookMethod("com.miui.home.recents.DimLayer", loader, "isSupportDim", HookerClassHelper.returnConstant(false))
            return
        }
        val launcher = XposedHelpers.findClassIfExists("com.miui.home.launcher.Launcher", loader) ?: return
        val scope = HookScope()
        val zoom = ModuleHelper.findAndHookMethod(launcher, "animateWallpaperZoom", Boolean::class.javaPrimitiveType,
            object : MethodHook() {
                override fun intercept(chain: XposedInterface.Chain): Any? =
                    if (chain.getArg(0) == true && scope.owns(chain.thisObject)) null else chain.proceed()
            }) ?: return
        val enter = ModuleHelper.findAndHookMethod("com.miui.home.recents.OverviewState", loader, "onStateEnabled",
            launcher, object : MethodHook() {
                override fun intercept(chain: XposedInterface.Chain) = scope.proceed(chain, chain.getArg(0))
            })
        if (enter == null) zoom.unhook()
    }
}
