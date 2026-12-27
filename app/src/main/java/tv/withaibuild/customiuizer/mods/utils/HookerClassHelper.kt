package tv.withaibuild.customiuizer.mods.utils

import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Member

/** API 102 interceptor with before/after callbacks and an optional rewritten argument array. */
class HookerClassHelper private constructor() {
    interface HookCallback {
        val isSkipped: Boolean
        val member: Member
        val thisObject: Any?
        val args: Array<Any?>
        fun getArg(index: Int): Any?
        fun getArgsCount(): Int
    }

    interface BeforeHookCallback : HookCallback {
        fun returnAndSkip(returnValue: Any?)
        fun throwAndSkip(error: Throwable)
    }

    interface AfterHookCallback : HookCallback {
        var result: Any?
        var throwable: Throwable?
    }

    // One invocation owns both phases. Never retain the live framework chain.
    internal class Callback(chain: XposedInterface.Chain) : BeforeHookCallback, AfterHookCallback {
        override val member: Member = chain.executable
        override val thisObject: Any? = chain.thisObject
        private val argList = chain.args
        var rewritten: Array<Any?>? = null
            private set
        override var isSkipped = false
            private set

        override val args: Array<Any?>
            get() = rewritten ?: (if (argList.isEmpty()) EMPTY_ARGS else argList.toTypedArray()).also { rewritten = it }

        override fun getArg(index: Int): Any? {
            val copy = rewritten
            return if (copy != null) copy[index] else argList[index]
        }

        override fun getArgsCount(): Int = argList.size

        private var value: Any? = null
        private var failure: Throwable? = null
        override var result: Any?
            get() = value
            set(result) {
                value = result
                failure = null
            }
        override var throwable: Throwable?
            get() = failure
            set(error) {
                value = null
                failure = error
            }

        override fun returnAndSkip(returnValue: Any?) {
            isSkipped = true
            result = returnValue
        }

        override fun throwAndSkip(error: Throwable) {
            isSkipped = true
            throwable = error
        }
    }

    open class MethodHook(@JvmField val mPriority: Int = XposedInterface.PRIORITY_DEFAULT) : XposedInterface.Hooker {
        @Throws(Throwable::class)
        override fun intercept(chain: XposedInterface.Chain): Any? {
            val callback = Callback(chain)
            beforeHook(callback)
            if (callback.isSkipped) {
                RuntimeFatality.throwIfFatal(callback.throwable)
            } else {
                try {
                    val args = callback.rewritten
                    callback.result = if (args == null) chain.proceed() else chain.proceed(args)
                } catch (t: Throwable) {
                    RuntimeFatality.throwIfFatal(t)
                    callback.throwable = t
                }
            }
            afterHook(callback)
            callback.throwable?.let { throw it }
            return callback.result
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
