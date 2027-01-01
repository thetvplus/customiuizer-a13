package tv.withaibuild.customiuizer.mods

import android.animation.ObjectAnimator
import android.app.KeyguardManager
import android.content.Context
import android.content.res.Resources
import android.os.Bundle
import android.os.Handler
import android.view.MotionEvent
import android.view.View
import android.view.animation.AlphaAnimation
import android.view.animation.Animation
import android.view.animation.Interpolator
import tv.withaibuild.customiuizer.utils.HookUtils
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.RuntimeFatality
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers

object SystemDisplayAndWindowHooks {

    @JvmStatic
    fun ScreenAnimHook(lpparam: SystemServerStartingParam) {
        val controllerClass = XposedHelpers.findClass("com.android.server.display.DisplayPowerController", lpparam.classLoader)
        val fadeEnabled = XposedHelpers.findField(controllerClass, "mColorFadeEnabled")
        val fadeConfig = XposedHelpers.findField(controllerClass, "mColorFadeFadesConfig")
        val offAnimator = XposedHelpers.findField(controllerClass, "mColorFadeOffAnimator")
        val initialize = XposedHelpers.findMethodExact(controllerClass, "initialize", Int::class.javaPrimitiveType)
        // Resolve the complete A13 bundle before installing any callback.
        check(fadeEnabled.type == Boolean::class.javaPrimitiveType && fadeConfig.type == Boolean::class.javaPrimitiveType)
        check(offAnimator.type == ObjectAnimator::class.java && initialize.returnType == Void.TYPE)

        ModuleHelper.findAndHookMethod(controllerClass, "initialize", Int::class.javaPrimitiveType, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                fadeEnabled.setBoolean(param.thisObject, true)
                fadeConfig.setBoolean(param.thisObject, true)
            }

            override fun after(param: AfterHookCallback) {
                if (param.throwable != null) return
                val mColorFadeOffAnimator = offAnimator.get(param.thisObject) as? ObjectAnimator
                if (mColorFadeOffAnimator != null) {
                    var duration = MainModule.mPrefs.getInt("system_screenanim_duration", 0)
                    if (duration == 0) duration = 250
                    mColorFadeOffAnimator.duration = duration.toLong()
                }
                ModuleHelper.observeOwnedPreferenceChange("system.screenAnimation", param.thisObject) { owner, key ->
                    if (key == null || key.contains("system_screenanim_duration")) {
                        val animator =
                            offAnimator.get(owner) as? ObjectAnimator
                                ?: return@observeOwnedPreferenceChange
                        var duration = MainModule.mPrefs.getInt("system_screenanim_duration", 0)
                        if (duration == 0) duration = 250
                        animator.duration = duration.toLong()
                    }
                }
            }
        })
    }

    @JvmStatic
    fun createNoAccessDeviceLogsHook(): MethodHook = object : MethodHook() {
        override fun before(param: BeforeHookCallback) {
            XposedHelpers.callMethod(param.thisObject, "declineRequest", param.getArg(0))
            param.returnAndSkip(null)
        }
    }

    @JvmStatic
    fun NoAccessDeviceLogsRequest(lpparam: SystemServerStartingParam) {
        ModuleHelper.hookAllMethods("com.android.server.logcat.LogcatManagerService", lpparam.classLoader, "onLogAccessRequested", createNoAccessDeviceLogsHook())
    }

    @JvmStatic
    fun NoLightUpOnChargeHook(lpparam: SystemServerStartingParam) {
        val service = XposedHelpers.findClass("com.android.server.power.PowerManagerService", lpparam.classLoader)
        val methodName = "wakePowerGroupLocked"
        val target = service.declaredMethods.singleOrNull { it.name == methodName }
        require(target != null && target.returnType == Void.TYPE &&
            target.parameterTypes.map { it.name } == listOf(
                "com.android.server.power.PowerGroup", "long", "int", "java.lang.String",
                "int", "java.lang.String", "int"
            )) { "Unsupported A13 wakePowerGroupLocked target" }

        ModuleHelper.hookAllMethods(service, methodName, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val reason = param.getArg(3) as? String ?: return
                val option = MainModule.mPrefs.getStringAsInt("system_nolightuponcharges", 1)
                if (option != 2 && option != 3) return
                if (reason == "android.server.power:POWER" ||
                    reason.startsWith("android.server.power:PLUGGED") ||
                    (option == 2 && (
                        reason == "com.android.systemui:RAPID_CHARGE" ||
                        reason == "com.android.systemui:WIRELESS_CHARGE" ||
                        reason == "com.android.systemui:WIRELESS_RAPID_CHARGE"
                    ))
                ) {
                    param.returnAndSkip(null)
                }
            }
        })
    }

    @JvmStatic
    fun DoubleTapToSleepHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.android.systemui.statusbar.phone.NotificationsQuickSettingsContainer", lpparam.classLoader, "onFinishInflate", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable == null) (param.thisObject as? View)?.setOnTouchListener(SleepOnDoubleTap())
            }
        })
    }

    internal class SleepOnDoubleTap : View.OnTouchListener {
        private var lastDown = -1L
        private var x = 0f
        private var y = 0f

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> lastDown = -1L
                MotionEvent.ACTION_DOWN -> {
                    val now = event.eventTime
                    if (lastDown >= 0L && now - lastDown in 0L until 250L &&
                        kotlin.math.abs(event.x - x) < 100f && kotlin.math.abs(event.y - y) < 100f) {
                        lastDown = -1L
                        ModuleHelper.guarded {
                            val context = view.context
                            if (context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) {
                                GlobalActions.commonSendAction(context, "GoToSleep")
                            }
                        }
                    } else {
                        lastDown = now
                        x = event.x
                        y = event.y
                    }
                }
            }
            return false
        }
    }

    @JvmStatic
    fun DrawerBlurRatioHook(lpparam: PackageReadyParam) {
        val loader = lpparam.classLoader
        XposedHelpers.findClassIfExists("com.android.systemui.statusbar.NotificationShadeDepthController\$updateBlurCallback\$1",
            loader)?.let(DrawerBlur::installShade)
        XposedHelpers.findClassIfExists("com.android.systemui.controlcenter.phone.ControlPanelWindowManager",
            loader)?.let(DrawerBlur::installPanel)
    }

    @JvmStatic
    fun ChargeAnimationHook(lpparam: PackageReadyParam) {
        val ccCls = try {
            XposedHelpers.findClass("com.android.keyguard.charge.MiuiWirelessChargeController", lpparam.classLoader)
        } catch (t1: Throwable) {
            RuntimeFatality.throwIfFatal(t1)
            try {
                XposedHelpers.findClass("com.android.keyguard.charge.MiuiChargeController", lpparam.classLoader)
            } catch (t2: Throwable) {
                RuntimeFatality.throwIfFatal(t2)
                XposedHelpers.log(t1)
                XposedHelpers.log(t2)
                return
            }
        }

        val hook = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val mContext = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context ?: return
                val mHandler = XposedHelpers.getObjectField(param.thisObject, "mHandler") as? Handler ?: return
                val mScreenOffRunnable = XposedHelpers.getObjectField(param.thisObject, "mScreenOffRunnable") as? Runnable ?: return
                val mScreenOnWakeLock = XposedHelpers.getObjectField(param.thisObject, "mScreenOnWakeLock") as? android.os.PowerManager.WakeLock ?: return

                if (mScreenOnWakeLock.isHeld) {
                    val timeout = MainModule.mPrefs.getInt("system_chargeanimtime", 20) * 1000
                    val oldReleaseRunnable = XposedHelpers.getAdditionalInstanceField(param.thisObject, "mScreenOnWakeLockReleaseRunnable") as? Runnable
                    if (oldReleaseRunnable != null) mHandler.removeCallbacks(oldReleaseRunnable)
                    val releaseRunnable = Runnable { ModuleHelper.guarded { mScreenOnWakeLock.release() } }
                    mHandler.postDelayed(releaseRunnable, timeout.toLong())
                    XposedHelpers.setAdditionalInstanceField(param.thisObject, "mScreenOnWakeLockReleaseRunnable", releaseRunnable)
                    mHandler.removeCallbacks(mScreenOffRunnable)
                    mHandler.postDelayed(mScreenOffRunnable, timeout.toLong())
                }
            }
        }

        ModuleHelper.findAndHookMethodSilently(ccCls, "showWirelessChargeAnimation", hook)
        ModuleHelper.findAndHookMethodSilently(ccCls, "showRapidChargeAnimation", hook)
        ModuleHelper.findAndHookMethodSilently(ccCls, "showWirelessRapidChargeAnimation", hook)
    }

    internal class BrightnessClamp : MethodHook() {
        private class Range(val level: Int, val min: Float, val max: Float) {
            fun linear(percent: Int) = HookUtils.convertGammaToLinearFloat(percent / 100f * level, level, min, max)
        }

        @Volatile private var range: Range? = null

        fun loadRange(res: Resources): Boolean {
            val next = try {
                readRange(res)
            } catch (_: Resources.NotFoundException) {
                null
            }
            range = next
            return next != null
        }

        private fun readRange(res: Resources): Range? {
            fun integer(name: String, pkg: String): Int? {
                val id = res.getIdentifier(name, "integer", pkg)
                return if (id == 0) null else res.getInteger(id)
            }
            val bits = integer("config_backlightBit", "android.miui") ?: return null
            if (bits !in 2..30) return null
            val level = (1 shl bits) - 1
            val min = integer("config_screenBrightnessSettingMinimum", "android") ?: return null
            val max = integer("config_screenBrightnessSettingMaximum", "android") ?: return null
            if (min < 1 || min >= max || max > level) return null
            val span = (level - 1).toFloat()
            return Range(level, (min - 1) / span, (max - 1) / span)
        }

        override fun after(param: AfterHookCallback) {
            val bounds = range ?: return
            if (param.throwable != null || param.isSkipped) return
            val result = param.result as? Float ?: return
            if (!result.isFinite() || result < 0) return
            val prefs = MainModule.mPrefs
            var value = result.coerceAtMost(1f)
            if (prefs.getBoolean("system_autobrightness_limitmin")) {
                value = value.coerceAtLeast(bounds.linear(prefs.getInt("system_autobrightness_min", 25)))
            }
            if (prefs.getBoolean("system_autobrightness_limitmax")) {
                value = value.coerceAtMost(bounds.linear(prefs.getInt("system_autobrightness_max", 75)))
            }
            param.result = value
        }
    }

    enum class AutoBrightnessVariant {
        AUTOMATIC_BRIGHTNESS_CONTROLLER,
        DISPLAY_POWER_CONTROLLER
    }

    internal interface AutoBrightnessInstaller {
        fun loadBacklightRange()
        fun installExactMethod(
            className: String,
            methodName: String,
            parameterType: Class<*>,
            hook: MethodHook
        )
        fun installAllConstructors(className: String, hook: MethodHook)
    }

    /** Test seam. Production defaults to null so real [ModuleHelper] calls are used. */
    @JvmField
    internal var autoBrightnessInstallerForTest: AutoBrightnessInstaller? = null

    @JvmStatic
    @JvmOverloads
    fun AutoBrightnessRangeHook(
        lpparam: SystemServerStartingParam,
        variant: AutoBrightnessVariant = AutoBrightnessVariant.AUTOMATIC_BRIGHTNESS_CONTROLLER
    ) {
        val clampHook = BrightnessClamp()
        val installer = autoBrightnessInstallerForTest
        when (variant) {
            AutoBrightnessVariant.AUTOMATIC_BRIGHTNESS_CONTROLLER ->
                installAutomaticBrightness(lpparam, clampHook, installer)
            AutoBrightnessVariant.DISPLAY_POWER_CONTROLLER ->
                installDisplayPowerController(lpparam, clampHook, installer)
        }
    }

    private fun installAutomaticBrightness(
        lpparam: SystemServerStartingParam,
        clampHook: BrightnessClamp,
        seam: AutoBrightnessInstaller?
    ) {
        if (seam != null) {
            seam.loadBacklightRange()
        } else if (!clampHook.loadRange(Resources.getSystem())) return
        val constructorHook = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                XposedHelpers.setLongField(param.thisObject, "mBrighteningLightDebounceConfig", 1000L)
                XposedHelpers.setLongField(param.thisObject, "mDarkeningLightDebounceConfig", 1200L)
            }
        }
        val abc = "com.android.server.display.AutomaticBrightnessController"
        if (seam != null) {
            seam.installExactMethod(abc, "clampScreenBrightness", Float::class.javaPrimitiveType!!, clampHook)
            seam.installAllConstructors(abc, constructorHook)
        } else {
            ModuleHelper.findAndHookMethod(abc, lpparam.classLoader, "clampScreenBrightness", Float::class.javaPrimitiveType, clampHook)
            ModuleHelper.hookAllConstructors(abc, lpparam.classLoader, constructorHook)
        }
    }

    private fun installDisplayPowerController(
        lpparam: SystemServerStartingParam,
        clampHook: BrightnessClamp,
        seam: AutoBrightnessInstaller?
    ) {
        val constructorHook = object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                clampHook.loadRange(Resources.getSystem())
            }
        }
        val dpc = "com.android.server.display.DisplayPowerController"
        if (seam != null) {
            seam.installExactMethod(dpc, "clampScreenBrightness", Float::class.javaPrimitiveType!!, clampHook)
            seam.installAllConstructors(dpc, constructorHook)
        } else {
            ModuleHelper.findAndHookMethod(dpc, lpparam.classLoader, "clampScreenBrightness", Float::class.javaPrimitiveType, clampHook)
            ModuleHelper.hookAllConstructors(dpc, lpparam.classLoader, constructorHook)
        }
    }

    @JvmStatic
    fun HideProximityWarningHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.android.server.policy.MiuiScreenOnProximityLock", lpparam.classLoader, "showHint", HookerClassHelper.DO_NOTHING)
        ModuleHelper.findAndHookMethod("com.android.server.policy.MiuiScreenOnProximityLock", lpparam.classLoader, "prepareHintWindow", HookerClassHelper.DO_NOTHING)
    }

    @JvmStatic
    fun RotationAnimationRes() {
        val opt = MainModule.mPrefs.getString("system_rotateanim", "1").toInt()
        val enter: Int
        val exit: Int
        if (opt == 2) {
            enter = R.anim.no_enter
            exit = R.anim.no_exit
        } else if (opt == 3) {
            enter = R.anim.xfade_enter
            exit = R.anim.xfade_exit
        } else {
            enter = 0
            exit = 0
        }

        MainModule.getResHooks().setResReplacement("android", "anim", "screen_rotate_0_enter", enter)
        MainModule.getResHooks().setResReplacement("android", "anim", "screen_rotate_0_exit", exit)
        MainModule.getResHooks().setResReplacement("android", "anim", "screen_rotate_180_enter", enter)
        MainModule.getResHooks().setResReplacement("android", "anim", "screen_rotate_180_exit", exit)
        MainModule.getResHooks().setResReplacement("android", "anim", "screen_rotate_minus_90_enter", enter)
        MainModule.getResHooks().setResReplacement("android", "anim", "screen_rotate_minus_90_exit", exit)
        MainModule.getResHooks().setResReplacement("android", "anim", "screen_rotate_plus_90_enter", enter)
        MainModule.getResHooks().setResReplacement("android", "anim", "screen_rotate_plus_90_exit", exit)
    }

    @JvmStatic
    fun RotationAnimationHook(lpparam: SystemServerStartingParam) {
        val loader = lpparam.classLoader
        val factory = XposedHelpers.findClass("com.android.server.wm.ScreenRotationAnimationImpl", loader)
        val quarterTurnArgs = Array(4) { Int::class.javaPrimitiveType!! }
        val factories = listOf(
            factory.getDeclaredMethod("createRotation180Enter"),
            factory.getDeclaredMethod("createRotation180Exit"),
            factory.getDeclaredMethod("createRotationEnterAnimation", *quarterTurnArgs),
            factory.getDeclaredMethod("createRotationExitAnimation", *quarterTurnArgs)
        )
        require(factories.all { it.returnType == Animation::class.java }) { "Unsupported A13 rotation animation factories" }

        val interpolator = XposedHelpers.findClassIfExists("com.android.server.wm.AppTransitionInjector", loader)?.let {
            ModuleHelper.getStaticObjectFieldSilently(it, "QUART_EASE_OUT_INTERPOLATOR") as? Interpolator
        }
        fun adjustAnimation(finalAlpha: Float) = object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped) return
                val native = param.result as? Animation ?: return
                when (MainModule.mPrefs.getStringAsInt("system_rotateanim", 1)) {
                    2 -> native.duration = 0
                    3 -> {
                        if (interpolator == null) return
                        val fade = AlphaAnimation(1.0f, finalAlpha)
                        fade.interpolator = interpolator
                        fade.duration = 300
                        fade.fillAfter = true
                        fade.fillBefore = true
                        fade.isFillEnabled = true
                        param.result = fade
                    }
                }
            }
        }

        val enter = adjustAnimation(1.0f)
        val exit = adjustAnimation(0.0f)
        for (method in factories) {
            val hook = if ("Enter" in method.name) enter else exit
            ModuleHelper.findAndHookMethod(factory, method.name, *method.parameterTypes, hook)
        }
    }
}
