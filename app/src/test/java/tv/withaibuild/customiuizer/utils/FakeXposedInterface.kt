package tv.withaibuild.customiuizer.utils

import android.content.SharedPreferences
import android.util.SparseArray
import android.util.SparseIntArray
import io.github.libxposed.api.XposedInterface
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper
import tv.withaibuild.customiuizer.mods.utils.ResourceHooks
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * A no-op [XposedInterface] suitable for unit tests.
 *
 * The library's [XposedHelpers.moduleInst] must be non-null for
 * [XposedHelpers.doHookMethod] to avoid NPE. This fake returns proxy
 * builders/handles so the catalog can record that a hook was installed
 * without requiring a real Xposed runtime.
 */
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
        val executable: java.lang.reflect.Executable,
        val hook: tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
    )

    @JvmField
    val recordedHooks = mutableListOf<RecordedHook>()

    @JvmField
    val interceptedExecutables = mutableListOf<java.lang.reflect.Executable>()

    @JvmField
    val deoptimizedExecutables = mutableListOf<java.lang.reflect.Executable>()

    @JvmField
    var deoptimizationResult = true

    @JvmField
    var failedHookName: String? = null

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
        (field("installedMask") as AtomicInteger).set(0)
        (field("fakes") as SparseIntArray).clear()
        (field("unresolved") as MutableMap<*, *>).clear()
        ((field("active") as AtomicReference<*>).get() as SparseArray<*>).clear()
    }

    @JvmStatic
    fun reset() {
        recordedHooks.clear()
        interceptedExecutables.clear()
        deoptimizedExecutables.clear()
        deoptimizationResult = true
        failedHookName = null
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

    /**
     * Invoke [HookerClassHelper.MethodHook.intercept] with a synthetic chain so
     * tests can exercise before-callbacks, including argument rewrite and skip.
     */
    @JvmStatic
    fun executeBefore(recorded: RecordedHook, thisObject: Any?, vararg args: Any?): Any? {
        val executable = recorded.executable
        val argList = args.toList()
        val chain = Proxy.newProxyInstance(
            executable.declaringClass.classLoader ?: FakeXposedInterface::class.java.classLoader!!,
            arrayOf(XposedInterface.Chain::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getExecutable" -> executable
                "getThisObject" -> thisObject
                "getArgs" -> argList
                "proceed" -> null
                else -> null
            }
        } as XposedInterface.Chain
        return recorded.hook.intercept(chain)
    }

    /**
     * Manually invoke the after-callback of a recorded hook with a fake Xposed
     * [XposedInterface.Chain]. This lets unit tests exercise the `isHooked`
     * gating in SystemUiInstaller without a real runtime.
     */
    @JvmStatic
    fun executeAfter(recorded: RecordedHook, thisObject: Any?) {
        val executable = recorded.executable
        val chain = Proxy.newProxyInstance(
            executable.declaringClass.classLoader,
            arrayOf(XposedInterface.Chain::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getExecutable" -> executable
                "getThisObject" -> thisObject
                "getArgs" -> emptyList<Any?>()
                "proceed" -> null
                else -> null
            }
        } as XposedInterface.Chain

        val beforeCtor = HookerClassHelper.BeforeHookCallback::class.java.getDeclaredConstructor(XposedInterface.Chain::class.java)
        beforeCtor.isAccessible = true
        val before = beforeCtor.newInstance(chain)

        val afterCtor = HookerClassHelper.AfterHookCallback::class.java.getDeclaredConstructor(
            HookerClassHelper.BeforeHookCallback::class.java,
            Any::class.java,
            Throwable::class.java
        )
        afterCtor.isAccessible = true
        val after = afterCtor.newInstance(before, null, null)

        recorded.hook.afterHook(after)
    }

    private class RootHandler(private val classLoader: ClassLoader) : InvocationHandler {
        override fun invoke(proxy: Any, method: Method, args: Array<out Any>?): Any? {
            return when (method.name) {
                "hook", "hookClassInitializer" -> {
                    val executable = args?.firstOrNull() as? java.lang.reflect.Executable
                    if (executable != null && executable.name == failedHookName) throw IllegalStateException("synthetic hook failure")
                    if (executable != null) interceptedExecutables.add(executable)
                    BuilderProxy.create(classLoader)
                }
                "getApiVersion" -> 102
                "getFrameworkName" -> "fake"
                "getFrameworkVersion" -> "0"
                "getFrameworkVersionCode" -> 0L
                "getFrameworkProperties" -> 0L
                "deoptimize" -> {
                    (args?.firstOrNull() as? java.lang.reflect.Executable)?.let { deoptimizedExecutables.add(it) }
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

    private object BuilderHandler : InvocationHandler {
        override fun invoke(proxy: Any, method: Method, args: Array<out Any>?): Any? {
            return when (method.name) {
                "setPriority", "setExceptionMode", "setId" -> proxy
                "intercept" -> {
                    val executable = interceptedExecutables.removeLastOrNull()
                    val hook = args?.firstOrNull() as? tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
                    val record = if (executable != null && hook != null) RecordedHook(executable, hook) else null
                    if (record != null) recordedHooks.add(record)
                    HookHandleProxy.create(proxy.javaClass.classLoader!!, record)
                }
                else -> null
            }
        }
    }

    private object BuilderProxy {
        fun create(classLoader: ClassLoader): XposedInterface.HookBuilder {
            return Proxy.newProxyInstance(
                classLoader,
                arrayOf(XposedInterface.HookBuilder::class.java),
                BuilderHandler
            ) as XposedInterface.HookBuilder
        }
    }

    private class HookHandleHandler(private val record: RecordedHook?) : InvocationHandler {
        override fun invoke(proxy: Any, method: Method, args: Array<out Any>?): Any? {
            return when (method.name) {
                "getExecutable" -> null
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
