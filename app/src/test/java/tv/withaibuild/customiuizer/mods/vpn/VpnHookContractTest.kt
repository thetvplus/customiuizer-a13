package tv.withaibuild.customiuizer.mods.vpn

import org.junit.Assert.*
import tv.withaibuild.customiuizer.mods.FakeChain
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URLClassLoader
import javax.tools.ToolProvider

class VpnHookContractTest {
    @get:Rule val temporary = TemporaryFolder()
    private val installer = VpnAutoSwitchHooks()

    private fun fixture(state: String, block: (ClassLoader) -> Unit) {
        val directory = temporary.newFolder()
        val files = listOf(
            "ActivityRecord" to "package com.android.server.wm; public class ActivityRecord { $state }",
            "Task" to """package com.android.server.wm;
                public class Task { int mTaskId, mUserId; void removedFromRecents() {} }""",
            "NetworkInfo" to "package android.net; public class NetworkInfo { public enum DetailedState { CONNECTED } }",
            "Vpn" to """package com.android.server.connectivity;
                public class Vpn { int mUserId; void updateState(android.net.NetworkInfo.DetailedState state, String reason) {} }""",
            "VpnManagerService" to """package com.android.server;
                public class VpnManagerService { Object mContext, mHandler; void systemReady() {} }""",
        ).map { (name, body) -> directory.resolve("$name.java").apply { writeText(body) } }
        assertEquals(0, checkNotNull(ToolProvider.getSystemJavaCompiler()).run(null, null, null,
            "-proc:none", "-d", directory.path, *files.map { it.path }.toTypedArray()))
        object : URLClassLoader(arrayOf(directory.toURI().toURL()), javaClass.classLoader) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> {
                if (!name.startsWith("com.android.server.") && !name.startsWith("android.net.NetworkInfo"))
                    return super.loadClass(name, resolve)
                synchronized(this) {
                    val type = findLoadedClass(name) ?: findClass(name)
                    if (resolve) resolveClass(type)
                    return type
                }
            }
        }.use(block)
    }

    private fun rejects(state: String, message: String) = fixture(state) { loader ->
        val status = installer.status
        val failure = assertThrows(IllegalStateException::class.java) { installer.install(loader) }
        assertEquals(message, failure.message)
        assertEquals(status, installer.status)
    }

    @Test fun nonEnumIsRejectedBeforeResolvingOrInstallingHooks() =
        rejects("public static class State {}", "ActivityRecord.State is not an enum")

    @Test fun emptyEnumIsRejectedBeforeResolvingOrInstallingHooks() =
        rejects("public enum State {}", "ActivityRecord.State is missing RESUMED")

    @Test fun missingResumedIsRejectedBeforeResolvingOrInstallingHooks() =
        rejects("public enum State { PAUSED }", "ActivityRecord.State is missing RESUMED")

    @Test fun installIsAtomicAndEachInterceptorPreservesTheOriginalCall() = fixture("""
        public enum State { RESUMED; public String toString() { return "display label"; } }
        String packageName;
        int mUserId;
        State mState;
        Task getTask() { return null; }
        void setState(State state, String reason) {}
    """) { loader ->
        val original = XposedHelpers.moduleInst
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        try {
            FakeXposedInterface.failHook("systemReady")
            assertThrows(IllegalStateException::class.java) { installer.install(loader) }
            assertTrue(FakeXposedInterface.recordedHooks.isEmpty())
            FakeXposedInterface.reset()
            installer.install(loader)
            val hooks = FakeXposedInterface.recordedHooks
            assertEquals(listOf("setState", "removedFromRecents", "updateState", "systemReady"),
                hooks.map { it.executable.name })
            for (hook in hooks) {
                val result = Any()
                val chain = FakeChain(hook.executable, null, null, result, null)
                assertSame(result, hook.hook.intercept(chain))
                assertEquals(1, chain.proceedCount)
                assertNull(chain.proceedArgs)
                val error = IllegalStateException("host failure")
                val failure = FakeChain(hook.executable, null, null, null, error)
                assertSame(error, assertThrows(IllegalStateException::class.java) { hook.hook.intercept(failure) })
                assertEquals(1, failure.proceedCount)
            }
        } finally {
            FakeXposedInterface.reset()
            XposedHelpers.moduleInst = original
        }
    }
}
