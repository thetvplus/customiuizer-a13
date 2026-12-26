package tv.withaibuild.customiuizer.mods.utils

import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Member

/** API 102 interceptor with before/after callbacks and an optional rewritten argument array. */
class HookerClassHelper private constructor() {
    class BeforeHookCallback internal constructor(chain: XposedInterface.Chain) {
        val member: Member = chain.executable
        val thisObject: Any? = chain.thisObject
        private val argList = chain.args
        internal var skipped = false
            private set
        internal var result: Any? = null
            private set
        internal var throwable: Throwable? = null
            private set
        internal var rewritten: Array<Any?>? = null
            private set

        /** Only a writer needs a mutable copy. Readers use getArg and the original proceed(). */
        val args: Array<Any?>
            get() = rewritten ?: (if (argList.isEmpty()) EMPTY_ARGS else argList.toTypedArray()).also { rewritten = it }

        fun getArg(index: Int): Any? {
            val copy = rewritten
            return if (copy != null) copy[index] else argList[index]
        }

        fun getArgsCount(): Int = argList.size

        fun returnAndSkip(returnValue: Any?) {
            skipped = true
            result = returnValue
            throwable = null
        }

        fun throwAndSkip(error: Throwable) {
            skipped = true
            result = null
            throwable = error
        }
    }

    class AfterHookCallback internal constructor(
        private val before: BeforeHookCallback,
        result: Any?,
        throwable: Throwable?
    ) {
        val member: Member get() = before.member
        val thisObject = before.thisObject
        val isSkipped get() = before.skipped
        val args get() = before.args
        fun getArg(index: Int) = before.getArg(index)
        fun getArgsCount() = before.getArgsCount()

        private var value = result
        private var failure = throwable
        var result: Any?
            get() = value
            set(result) {
                value = result
                failure = null
            }
        var throwable: Throwable?
            get() = failure
            set(error) {
                value = null
                failure = error
            }
    }

    open class MethodHook(@JvmField val mPriority: Int = XposedInterface.PRIORITY_DEFAULT) : XposedInterface.Hooker {
        // R8 may rename after(). Match its signature once, including inherited callbacks.
        private val hasAfter = declaresAfterCallback(javaClass)

        private fun declaresAfterCallback(type: Class<*>): Boolean {
            var current: Class<*>? = type
            while (current != null && current != MethodHook::class.java) {
                for (method in current.declaredMethods) {
                    if (method.returnType == Void.TYPE && method.parameterCount == 1 &&
                        method.parameterTypes[0] == AfterHookCallback::class.java) return true
                }
                current = current.superclass
            }
            return false
        }

        @Throws(Throwable::class)
        override fun intercept(chain: XposedInterface.Chain): Any? {
            val before = BeforeHookCallback(chain)
            beforeHook(before)
            var result = before.result
            var throwable = before.throwable
            if (before.skipped) {
                RuntimeFatality.throwIfFatal(throwable)
            } else {
                try {
                    val args = before.rewritten
                    result = if (args == null) chain.proceed() else chain.proceed(args)
                } catch (t: Throwable) {
                    RuntimeFatality.throwIfFatal(t)
                    throwable = t
                }
            }
            if (hasAfter) {
                val after = AfterHookCallback(before, result, throwable)
                afterHook(after)
                after.throwable?.let { throw it }
                return after.result
            }
            if (throwable != null) throw throwable
            return result
        }

        fun beforeHook(callback: BeforeHookCallback) {
            try {
                before(callback)
            } catch (t: Throwable) {
                RuntimeFatality.throwIfFatal(t)
                XposedHelpers.log(t)
            }
        }

        fun afterHook(callback: AfterHookCallback) {
            try {
                after(callback)
            } catch (t: Throwable) {
                RuntimeFatality.throwIfFatal(t)
                XposedHelpers.log(t)
            }
        }

        @Throws(Throwable::class)
        protected open fun before(param: BeforeHookCallback) {}

        @Throws(Throwable::class)
        protected open fun after(param: AfterHookCallback) {}
    }

    fun interface CustomMethodUnhooker {
        fun unhook()
    }

    companion object {
        private val EMPTY_ARGS = emptyArray<Any?>()
        @JvmField val DO_NOTHING = returnConstant(null)

        @JvmStatic
        fun returnConstant(result: Any?): MethodHook = returnConstant(XposedInterface.PRIORITY_HIGHEST, result)

        @JvmStatic
        fun returnConstant(priority: Int, result: Any?): MethodHook = object : MethodHook(priority) {
            override fun intercept(chain: XposedInterface.Chain): Any? {
                return result
            }
        }
    }
}
