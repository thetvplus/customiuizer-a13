package tv.withaibuild.customiuizer.mods

import android.view.View
import io.github.libxposed.api.XposedInterface
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.HookScope
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers

internal object DrawerBlur {
    private val ratio: Float
        get() = MainModule.mPrefs.getInt("pref_key_system_drawer_blur", 100).coerceIn(0, 100) / 100f

    fun installShade(frame: Class<*>) {
        val outer = XposedHelpers.findFieldIfExists(frame, "this\$0") ?: return
        val base = XposedHelpers.findFieldIfExists(outer.type, "blurUtils") ?: return
        val minimum = XposedHelpers.findFieldIfExists(base.type, "minBlurRadius") ?: return
        if (minimum.type != Int::class.javaPrimitiveType) return
        val ext = XposedHelpers.findFieldIfExists(outer.type, "blurUtilsExt")
        val target = if (ext == null) {
            XposedHelpers.findMethodExactIfExists(base.type, "applyBlur", "android.view.ViewRootImpl",
                Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
        } else {
            XposedHelpers.findMethodExactIfExists(ext.type, "applyBlurByRadius", View::class.java,
                Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
                ?: XposedHelpers.findMethodExactIfExists(ext.type, "applyBlurByRadius", View::class.java, Int::class.javaPrimitiveType)
        } ?: return
        val utils = ext?.let { XposedHelpers.findFieldIfExists(it.type, "blurUtils") ?: return }
        if (utils != null && utils.type != base.type) return
        val scope = HookScope()
        val handle = ModuleHelper.hookMethod(target, object : MethodHook() {
            override fun intercept(chain: XposedInterface.Chain): Any? {
                if (!scope.owns(chain.thisObject)) return chain.proceed()
                val radius = chain.getArg(1) as Int
                if (radius <= 0) return chain.proceed()
                val factor = ratio
                if (factor == 1f) return chain.proceed()
                val blur = if (utils == null) chain.thisObject else utils.get(chain.thisObject) ?: return chain.proceed()
                // A13 maps zero separately. Positive ratios interpolate from minBlurRadius.
                val min = minimum.getInt(blur)
                val scaled = if (factor == 0f) 0 else Math.round(min + (radius - min) * factor).coerceAtMost(radius)
                if (scaled == radius) return chain.proceed()
                return chain.proceed(chain.args.toTypedArray().also { it[1] = scaled })
            }
        }) ?: return
        val owner = ext ?: base
        if (ModuleHelper.findAndHookMethod(frame, "doFrame", Long::class.javaPrimitiveType, object : MethodHook() {
                override fun intercept(chain: XposedInterface.Chain): Any? {
                    val controller = outer.get(chain.thisObject)
                    return scope.proceed(chain, controller?.let { owner.get(it) })
                }
            }) == null) handle.unhook()
    }

    fun installPanel(panel: Class<*>) {
        // setBlurRatio also drives panel transitions and listeners. Only change the renderer.
        val direct = XposedHelpers.findMethodExactIfExists(panel, "applyBlurRatio", Float::class.javaPrimitiveType)
        if (direct != null) {
            ModuleHelper.hookMethod(direct, scaleProgress(0, null))
            return
        }
        val utils = XposedHelpers.findFieldIfExists(panel, "mBlurUtils") ?: return
        val apply = XposedHelpers.findMethodExactIfExists(utils.type, "applyBlur", View::class.java,
            Float::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
            ?: XposedHelpers.findMethodExactIfExists(utils.type, "applyBlur", View::class.java, Float::class.javaPrimitiveType)
            ?: return
        val scope = HookScope()
        val handle = ModuleHelper.hookMethod(apply, scaleProgress(1, scope)) ?: return
        if (ModuleHelper.findAndHookMethod(panel, "setBlurRatio", Float::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType, object : MethodHook() {
                    override fun intercept(chain: XposedInterface.Chain) = scope.proceed(chain, utils.get(chain.thisObject))
                }) == null) handle.unhook()
    }

    private fun scaleProgress(index: Int, scope: HookScope?) = object : MethodHook() {
        override fun intercept(chain: XposedInterface.Chain): Any? {
            if (scope != null && !scope.owns(chain.thisObject)) return chain.proceed()
            val value = chain.getArg(index) as Float
            if (value <= 0f || value > 1f || !value.isFinite()) return chain.proceed()
            val factor = ratio
            if (factor == 1f) return chain.proceed()
            return chain.proceed(chain.args.toTypedArray().also { it[index] = value * factor })
        }
    }
}
