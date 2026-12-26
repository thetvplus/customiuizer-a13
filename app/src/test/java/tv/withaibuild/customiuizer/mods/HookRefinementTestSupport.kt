package tv.withaibuild.customiuizer.mods

import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.catalog.FeatureDispatcher
import tv.withaibuild.customiuizer.mods.catalog.FeatureRuntime
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy

internal fun refinementRuntime(prefs: PrefMap<String, Any>): FeatureRuntime {
    MainModule.mPrefs = prefs
    val loader = FakeXposedInterface::class.java.classLoader!!
    val param = Proxy.newProxyInstance(loader, arrayOf(SystemServerStartingParam::class.java)) { _, method, _ ->
        when (method.name) {
            "getClassLoader" -> loader
            "getProcessName" -> "android"
            else -> null
        }
    } as SystemServerStartingParam
    return FeatureDispatcher.createRuntime("android", param, loader, prefs)
}

/** Explicitly dispatch nested synthetic calls; the JVM does not install real ART hooks. */
internal fun invokeRecordedRomHook(owner: Any, name: String, args: List<Any?>,
    proceed: ((List<Any?>) -> Any?)? = null): Any? {
    val record = FakeXposedInterface.recordedHooks.singleOrNull {
        val target = it.executable
        target.declaringClass === owner.javaClass && target.name == name && target.parameterCount == args.size
    } ?: error("Expected one hook for ${owner.javaClass.name}#$name with ${args.size} arguments")
    return record.hook.intercept(object : FakeChain(record.executable, owner, args, null, null) {
        override fun callHost(receiver: Any?, actual: List<Any?>): Any? {
            if (proceed != null) return proceed(actual)
            val method = record.executable as Method
            method.isAccessible = true
            return try {
                method.invoke(receiver, *actual.toTypedArray())
            } catch (wrapped: InvocationTargetException) {
                throw wrapped.targetException
            }
        }
    })
}
