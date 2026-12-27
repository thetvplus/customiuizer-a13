package tv.withaibuild.customiuizer.mods.utils

import io.github.libxposed.api.XposedInterface

/** One synchronous host call. Nested calls restore their caller, including on failure. */
internal class HookScope {
    private val current = ThreadLocal<Any?>()

    fun owns(target: Any?): Boolean = target != null && current.get() === target

    fun proceed(chain: XposedInterface.Chain, target: Any?): Any? {
        val previous = current.get()
        current.set(target)
        return try {
            chain.proceed()
        } finally {
            current.set(previous)
        }
    }
}
