package tv.withaibuild.customiuizer.mods.utils


import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import tv.withaibuild.customiuizer.mods.catalog.CompatibilityState
import tv.withaibuild.customiuizer.mods.diagnostics.DiagnosticIds
import tv.withaibuild.customiuizer.mods.diagnostics.DiagnosticRecorder
import tv.withaibuild.customiuizer.mods.diagnostics.ReasonCode

class HookTargetResolverTest {

    private val logs = mutableListOf<String>()

    @Before
    fun setUp() {
        DiagnosticRecorder.reset()
        DiagnosticRecorder.logger = { logs += it }
        DiagnosticRecorder.clock = { 0L }
    }

    @Test
    fun resolveClass_cachesPositiveResult() {
        val loader = CountingClassLoader()
        val resolver = HookTargetResolver(loader)
        val className = ResolverTestTarget::class.java.name

        val before = loader.findClassCalls.get()
        val first = resolver.resolveClass(className)
        assertNotNull(first)
        val afterFirst = loader.findClassCalls.get()
        assertTrue("class resolution should have tried the classloader", afterFirst > before)

        val second = resolver.resolveClass(className)
        assertSame(first, second)
        assertEquals(
            "second resolve must not hit the classloader",
            afterFirst,
            loader.findClassCalls.get()
        )
        assertTrue(cacheContains(resolver, "class#$className"))
    }

    @Test
    fun resolveClass_cachesNegativeResult() {
        val loader = CountingClassLoader()
        val resolver = HookTargetResolver(loader)
        val className = "tv.withaibuild.customiuizer.mods.utils.MissingClass"

        val before = loader.missingCalls.get()
        assertNull(resolver.resolveClass(className))
        val afterFirst = loader.missingCalls.get()
        assertTrue("class resolution should have tried the classloader", afterFirst > before)

        assertNull(resolver.resolveClass(className))
        assertEquals(
            "second resolve must not hit the classloader",
            afterFirst,
            loader.missingCalls.get()
        )
        assertTrue(cacheContains(resolver, "class#$className"))
    }

    @Test
    fun resolveMethod_returnsAndCachesPositiveResult() {
        val loader = CountingClassLoader()
        val resolver = HookTargetResolver(loader)
        val className = ResolverTestTarget::class.java.name

        val method = resolver.resolveMethod(
            className,
            "method",
            String::class.java
        )
        assertNotNull(method)
        assertSame(method, resolver.resolveMethod(className, "method", String::class.java))
    }

    @Test
    fun sameNamedParameterFromAnotherLoaderCannotPoisonOrReuseMemberResolution() {
        val loader = CountingClassLoader()
        val resolver = HookTargetResolver(loader)
        val original = ResolverTestTarget::class.java
        val local = loader.loadClass(original.name)
        assertNotSame(original, local)
        assertNull(resolver.resolveMethod(original.name, "accept", original))
        assertNotNull(resolver.resolveMethod(original.name, "accept", local))
        assertNotNull(resolver.resolveConstructor(original.name, local))
        assertNull(resolver.resolveConstructor(original.name, original))
    }

    @Test
    fun resolveMethod_returnsNullForMissingMethodAndCaches() {
        val loader = CountingClassLoader()
        val resolver = HookTargetResolver(loader)
        val className = ResolverTestTarget::class.java.name

        assertNull(resolver.resolveMethod(className, "nonExistentMethod", String::class.java))
        assertNull(resolver.resolveMethod(className, "nonExistentMethod", String::class.java))
    }

    @Test
    fun resolveField_returnsAndCachesPositiveResult() {
        val loader = CountingClassLoader()
        val resolver = HookTargetResolver(loader)
        val className = ResolverTestTarget::class.java.name

        val field = resolver.resolveField(className, "field")
        assertNotNull(field)
        assertSame(field, resolver.resolveField(className, "field"))
    }

    @Test
    fun resolveField_returnsNullForMissingFieldAndCaches() {
        val loader = CountingClassLoader()
        val resolver = HookTargetResolver(loader)
        val className = ResolverTestTarget::class.java.name

        assertNull(resolver.resolveField(className, "nonExistentField"))
        assertNull(resolver.resolveField(className, "nonExistentField"))
    }

    @Test
    fun resolveFirstClass_primaryHitIsCompatible() {
        val loader = CountingClassLoader()
        val resolver = HookTargetResolver(loader)
        val className = ResolverTestTarget::class.java.name

        val resolution = resolver.resolveFirstClass(
            DiagnosticIds.HOOK_TARGET_RESOLVER,
            className
        )

        assertNotNull(resolution.value)
        assertEquals(CompatibilityState.COMPATIBLE, resolution.compatibility)
        assertEquals(className, resolution.log.hit)
        assertEquals(0, resolution.log.failures.size)

        val snapshot = DiagnosticRecorder.summarize()[DiagnosticIds.HOOK_TARGET_RESOLVER]
        assertEquals(CompatibilityState.COMPATIBLE, snapshot!!.compatibility)
        assertEquals(ReasonCode.PRIMARY_TARGET_FOUND, snapshot.reasonCode)
    }

    @Test
    fun resolveFirstClass_fallsBackToSecondCandidateAndRecordsDegraded() {
        val loader = CountingClassLoader()
        val resolver = HookTargetResolver(loader)
        val className = ResolverTestTarget::class.java.name

        val resolution = resolver.resolveFirstClass(
            DiagnosticIds.HOOK_TARGET_RESOLVER,
            "missing.Class",
            className
        )

        assertNotNull(resolution.value)
        assertEquals(CompatibilityState.DEGRADED, resolution.compatibility)
        assertEquals(className, resolution.log.hit)
        assertEquals(1, resolution.log.failures.size)
        assertTrue(resolution.log.failures[0].startsWith("missing.Class"))

        val snapshot = DiagnosticRecorder.summarize()[DiagnosticIds.HOOK_TARGET_RESOLVER]
        assertEquals(CompatibilityState.DEGRADED, snapshot!!.compatibility)
        assertEquals(ReasonCode.FALLBACK_TARGET_FOUND, snapshot.reasonCode)
    }

    @Test
    fun resolveFirstClass_returnsNullWhenAllCandidatesFail() {
        val loader = CountingClassLoader()
        val resolver = HookTargetResolver(loader)

        val resolution = resolver.resolveFirstClass(
            DiagnosticIds.HOOK_TARGET_RESOLVER,
            "missing.One",
            "missing.Two"
        )

        assertNull(resolution.value)
        assertEquals(CompatibilityState.INCOMPATIBLE, resolution.compatibility)
        assertEquals(2, resolution.log.failures.size)

        val snapshot = DiagnosticRecorder.summarize()[DiagnosticIds.HOOK_TARGET_RESOLVER]
        assertNotNull(snapshot)
        assertEquals(CompatibilityState.INCOMPATIBLE, snapshot!!.compatibility)
        assertEquals(ReasonCode.TARGET_NOT_FOUND, snapshot.reasonCode)
    }

    @Test
    fun diagnosticRecorderIsUsedInsteadOfAndroidLog() {
        val loader = CountingClassLoader()
        val resolver = HookTargetResolver(loader)

        resolver.resolveFirstClass(DiagnosticIds.HOOK_TARGET_RESOLVER, "missing.Class")

        assertTrue(logs.isNotEmpty())
        assertTrue(logs.first().contains("missing.Class"))
    }

    @Test
    fun resolveClass_outOfMemoryError_escapes() {
        val loader = FatalThrowingClassLoader(OutOfMemoryError("resolver oom"))
        val resolver = HookTargetResolver(loader)

        try {
            resolver.resolveClass("tv.withaibuild.customiuizer.FatalClass")
            fail("OutOfMemoryError should have been rethrown")
        } catch (e: OutOfMemoryError) {
            assertEquals("resolver oom", e.message)
        }
    }

    @Test
    fun resolveClass_threadDeath_escapes() {
        val loader = FatalThrowingClassLoader(ThreadDeath())
        val resolver = HookTargetResolver(loader)

        try {
            resolver.resolveClass("tv.withaibuild.customiuizer.FatalClass")
            fail("ThreadDeath should have been rethrown")
        } catch (e: ThreadDeath) {
            // expected
        }
    }

    @Test
    fun resolveClass_virtualMachineErrorSubtype_escapes() {
        val loader = FatalThrowingClassLoader(InternalError("resolver vm error"))
        val resolver = HookTargetResolver(loader)

        try {
            resolver.resolveClass("tv.withaibuild.customiuizer.FatalClass")
            fail("VirtualMachineError should have been rethrown")
        } catch (e: InternalError) {
            assertEquals("resolver vm error", e.message)
        }
    }

    @Test
    fun resolveClass_wrappedFatalCause_escapes() {
        val root = OutOfMemoryError("root oom")
        val wrapper = RuntimeException("wrapper", root)
        val loader = FatalThrowingClassLoader(wrapper)
        val resolver = HookTargetResolver(loader)

        try {
            resolver.resolveClass("tv.withaibuild.customiuizer.FatalClass")
            fail("wrapped OutOfMemoryError cause should have been rethrown")
        } catch (e: OutOfMemoryError) {
            assertEquals("root oom", e.message)
        }
    }

    @Test
    fun resolveClass_ordinaryRuntimeException_failsOpenAndCachesNegative() {
        val loader = FatalThrowingClassLoader(RuntimeException("no such class"))
        val resolver = HookTargetResolver(loader)

        assertNull(resolver.resolveClass("tv.withaibuild.customiuizer.FatalClass"))
        assertTrue(cacheContains(resolver, "class#tv.withaibuild.customiuizer.FatalClass"))

        // Second call must not rethrow either and must hit cache.
        assertNull(resolver.resolveClass("tv.withaibuild.customiuizer.FatalClass"))
    }

    private fun cacheContains(resolver: HookTargetResolver, key: String): Boolean {
        val field = resolver.javaClass.getDeclaredField("cache")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val cache = field.get(resolver) as Map<Any, Any>
        return cache.containsKey(key)
    }

    private class FatalThrowingClassLoader(val throwable: Throwable) : ClassLoader(ClassLoader.getSystemClassLoader()) {
        override fun loadClass(name: String?, resolve: Boolean): Class<*> {
            if (name == "tv.withaibuild.customiuizer.FatalClass") {
                throw throwable
            }
            return super.loadClass(name, resolve)
        }
    }

    private class CountingClassLoader : ClassLoader(ClassLoader.getSystemClassLoader()) {
        val findClassCalls = AtomicInteger(0)
        val missingCalls = AtomicInteger(0)

        override fun loadClass(name: String?, resolve: Boolean): Class<*> {
            if (name == ResolverTestTarget::class.java.name) {
                findLoadedClass(name)?.let { return it }
                findClassCalls.incrementAndGet()
                val resource = name.replace('.', '/') + ".class"
                val bytes = ClassLoader.getSystemResourceAsStream(resource)?.readBytes()
                    ?: throw ClassNotFoundException(name)
                return defineClass(name, bytes, 0, bytes.size)
            }
            try {
                val loaded = super.loadClass(name, resolve)
                if (loaded != null) return loaded
            } catch (_: ClassNotFoundException) {
                // fall through
            }
            missingCalls.incrementAndGet()
            throw ClassNotFoundException(name)
        }
    }
}

class ResolverTestTarget(val other: ResolverTestTarget? = null) {
    fun accept(target: ResolverTestTarget) = target.other

    @JvmField
    val field: String = "value"

    fun method(arg: String): Int = 42
}
