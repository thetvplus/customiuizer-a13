package tv.withaibuild.customiuizer.utils

import android.content.SharedPreferences
import android.util.SparseArray
import android.util.SparseIntArray
import io.github.libxposed.api.XposedInterface
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.FakeChain
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ResourceHooks
import java.lang.reflect.Executable
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.concurrent.atomic.AtomicReference

/** Records registrations and drives the real interceptors without an ART runtime. */
object FakeXposedInterface {

    fun create(): XposedInterface {
        val classLoader = FakeXposedInterface::class.java.classLoader!!
        return Proxy.newProxyInstance(
            classLoader,
            arrayOf(XposedInterface::class.java),
            RootHandler(classLoader)
        ) as XposedInterface
    }

    data class RecordedHook(
        val executable: Executable,
        val hook: MethodHook
    ) {
        fun intercept(owner: Any?, vararg args: Any?): Any? =
            hook.intercept(FakeChain(executable, owner, args.asList(), null, null))
    }

    @JvmField
    val recordedHooks = Collections.synchronizedList(mutableListOf<RecordedHook>())

    @JvmField
    val deoptimizedExecutables = mutableListOf<Executable>()

    @JvmField
    var deoptimizationResult = true

    var hookFailure: Pair<String, Throwable>? = null

    fun failHook(name: String, error: Throwable = IllegalStateException("synthetic hook failure")) {
        hookFailure = name to error
    }

    @JvmField
    var remotePreferences: SharedPreferences? = null

    // Only routing tests touch the process-wide resource hooks. Keep other fixtures independent.
    fun resetResourceHooks() {
        val hooks = MainModule.getResHooks()
        fun field(name: String) = ResourceHooks::class.java.getDeclaredField(name).apply { isAccessible = true }.get(hooks)
        // InstallState is private. Use the enum type already held by this instance.
        @Suppress("UNCHECKED_CAST")
        val state = field("installState") as AtomicReference<Enum<*>>
        state.set(state.get().javaClass.enumConstants!!.single { it.name == "UNINSTALLED" })
        ResourceHooks::class.java.getDeclaredField("installedMask").apply { isAccessible = true }.setInt(hooks, 0)
        (field("fakes") as SparseIntArray).clear()
        (field("unresolved") as MutableMap<*, *>).clear()
        ((field("active") as AtomicReference<*>).get() as SparseArray<*>).clear()
    }

    @JvmStatic
    fun reset() {
        recordedHooks.clear()
        deoptimizedExecutables.clear()
        deoptimizationResult = true
        hookFailure = null
        remotePreferences = null
    }

    /** Find the recorded hook for a given declaring class and method name. */
    @JvmStatic
    fun findHook(declaringClassName: String, methodName: String): RecordedHook? {
        return recordedHooks.find { record ->
            val member = record.executable
            member.declaringClass.name == declaringClassName && member.name == methodName
        }
    }

    private class RootHandler(private val classLoader: ClassLoader) : InvocationHandler {
        override fun invoke(proxy: Any, method: Method, args: Array<out Any>?): Any? {
            return when (method.name) {
                "hook", "hookClassInitializer" -> {
                    val executable = args?.firstOrNull() as? Executable
                    hookFailure?.let { (name, error) -> if (executable?.name == name) throw error }
                    Proxy.newProxyInstance(classLoader, arrayOf(XposedInterface.HookBuilder::class.java), BuilderHandler(executable))
                }
                "getApiVersion" -> 102
                "getFrameworkName" -> "fake"
                "getFrameworkVersion" -> "0"
                "getFrameworkVersionCode" -> 0L
                "getFrameworkProperties" -> 0L
                "deoptimize" -> {
                    (args?.firstOrNull() as? Executable)?.let { deoptimizedExecutables.add(it) }
                    deoptimizationResult
                }
                "getInvoker" -> null
                "log" -> null
                "getModuleApplicationInfo" -> null
                "getRemotePreferences" -> remotePreferences
                "listRemoteFiles" -> emptyArray<String>()
                "openRemoteFile" -> null
                else -> null
            }
        }
    }

    private class BuilderHandler(private val executable: Executable?) : InvocationHandler {
        override fun invoke(proxy: Any, method: Method, args: Array<out Any>?): Any? {
            return when (method.name) {
                "setPriority", "setExceptionMode", "setId" -> proxy
                "intercept" -> {
                    val hook = args?.firstOrNull() as? MethodHook
                    val record = if (executable != null && hook != null) RecordedHook(executable, hook) else null
                    if (record != null) recordedHooks.add(record)
                    HookHandleProxy.create(proxy.javaClass.classLoader!!, record)
                }
                else -> null
            }
        }
    }

    private class HookHandleHandler(private val record: RecordedHook?) : InvocationHandler {
        override fun invoke(proxy: Any, method: Method, args: Array<out Any>?): Any? {
            return when (method.name) {
                "getExecutable" -> record?.executable
                "unhook" -> { recordedHooks.remove(record); null }
                "getId" -> "fake"
                "replaceHook" -> proxy
                else -> null
            }
        }
    }

    private object HookHandleProxy {
        fun create(classLoader: ClassLoader, record: RecordedHook?): XposedInterface.HookHandle {
            return Proxy.newProxyInstance(
                classLoader,
                arrayOf(XposedInterface.HookHandle::class.java),
                HookHandleHandler(record)
            ) as XposedInterface.HookHandle
        }
    }
}
