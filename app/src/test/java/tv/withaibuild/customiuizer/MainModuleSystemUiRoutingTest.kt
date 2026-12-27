package tv.withaibuild.customiuizer

import android.os.Build
import android.util.SparseIntArray
import com.android.systemui.SystemUIApplication
import io.github.libxposed.api.XposedModuleInterface
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tv.withaibuild.customiuizer.mods.utils.ResourceHooks
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeSharedPreferences
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.PrefMap
import tv.withaibuild.customiuizer.utils.PreferenceBootstrap
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap

/**
 * Integration tests for MainModule -> SystemUiInstaller startup gating.
 *
 * These tests assert gate-driven side effects on the SystemUI package:
 * - `SystemUIApplication#onCreate` hook installation
 * - resource hook registration
 * - listener registration lifecycle (PreferenceBootstrap baseline)
 * - manual execution of the onCreate callback and its `isHooked` de-duplication
 *
 * Important: `MainModule.watchPreferenceChange()` delegates to
 * `PreferenceBootstrap.ensureWatcher()`, which is a no-op when the baseline
 * listener is already registered. Therefore `onCreate` does NOT add a second
 * listener; it only runs `SystemUIStatusBarHooks.setupStatusBar()` once and
 * triggers the ensure path. The previous R1-B0 harness used
 * `failFirstRegister=true` to force a re-registration, which created the
 * illusion of a separate SystemUI watcher.
 *
 * FeatureRuntime creation is NOT verified in this harness, because the JVM
 * unit-test path returns early from the restart-time guard. The guard's
 * pure logic is tested separately in [SystemUiRestartGuardTest].
 */
class MainModuleSystemUiRoutingTest {

    private val classLoader = this.javaClass.classLoader!!
    private lateinit var fakeSharedPreferences: FakeSharedPreferences
    private var watcherAttempts = 0

    @Before
    fun setUp() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        MainModule.mPrefs = PrefMap()
        Build.VERSION.SDK_INT = Build.VERSION_CODES.TIRAMISU
        FakeXposedInterface.resetResourceHooks()
        fakeSharedPreferences = FakeSharedPreferences()
        FakeXposedInterface.remotePreferences = fakeSharedPreferences
    }

    @After
    fun tearDown() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
        Build.VERSION.SDK_INT = 0
        fakeSharedPreferences.reset()
        FakeXposedInterface.resetResourceHooks()
    }

    private fun moduleLoadedParam(process: String): XposedModuleInterface.ModuleLoadedParam =
        Proxy.newProxyInstance(
            classLoader,
            arrayOf(XposedModuleInterface.ModuleLoadedParam::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getProcessName" -> process
                "getPackageName" -> process
                else -> null
            }
        } as XposedModuleInterface.ModuleLoadedParam

    private fun packageReadyParam(pkg: String, process: String): XposedModuleInterface.PackageReadyParam =
        Proxy.newProxyInstance(
            classLoader,
            arrayOf(XposedModuleInterface.PackageReadyParam::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getPackageName" -> pkg
                "getProcessName" -> process
                "getClassLoader" -> classLoader
                "isFirstPackage" -> true
                else -> null
            }
        } as XposedModuleInterface.PackageReadyParam

    private fun moduleWithPrefs(prefs: Map<String, Any>): MainModule {
        fakeSharedPreferences.reset()
        watcherAttempts = 0
        fakeSharedPreferences.beforeRegister = {
            if (Thread.currentThread().stackTrace.any {
                it.className == PreferenceBootstrap::class.java.name && it.methodName == "ensureWatcher"
            }) watcherAttempts++
        }
        fakeSharedPreferences.setAll(prefs)
        val module = MainModule()
        module.attachFramework(FakeXposedInterface.create()) {}
        module.onModuleLoaded(moduleLoadedParam("com.android.systemui"))
        return module
    }

    private fun resourceHookCount(): Int {
        val resHooks = MainModule.getResHooks()
        val f = ResourceHooks::class.java.getDeclaredField("unresolved")
        f.isAccessible = true
        return (f.get(resHooks) as? ConcurrentHashMap<*, *>)?.size ?: 0
    }

    private fun fakesCount(): Int {
        val resHooks = MainModule.getResHooks()
        val f = ResourceHooks::class.java.getDeclaredField("fakes")
        f.isAccessible = true
        return (f.get(resHooks) as? SparseIntArray)?.size() ?: 0
    }

    private data class GateSnapshot(
        val hooks: Int,
        val resources: Int,
        val fakes: Int,
        val registerAttempts: Int,
        val registerSuccess: Int,
        val watcherAttempts: Int,
        val activeListeners: Int
    )

    private fun snapshot(): GateSnapshot {
        return GateSnapshot(
            hooks = FakeXposedInterface.recordedHooks.size,
            resources = resourceHookCount(),
            fakes = fakesCount(),
            registerAttempts = fakeSharedPreferences.registerAttemptCount,
            registerSuccess = fakeSharedPreferences.registerCount,
            watcherAttempts = watcherAttempts,
            activeListeners = fakeSharedPreferences.activeListenerCount
        )
    }

    private fun executeSystemUiOnCreate(): Any {
        val app = SystemUIApplication()
        val recorded = FakeXposedInterface.findHook("com.android.systemui.SystemUIApplication", "onCreate")
        assertNotNull("SystemUIApplication#onCreate hook must be installed", recorded)
        recorded!!.intercept(app)
        return app
    }

    private fun assertOnlyActionHook(base: GateSnapshot) {
        val hook = FakeXposedInterface.recordedHooks.drop(base.hooks).single().executable
        assertEquals("com.android.systemui.statusbar.phone.CentralSurfacesImpl", hook.declaringClass.name)
        assertEquals("start", hook.name)
    }

    @Test
    fun allOff_keepsHomeRestartWithoutOptionalHooks() {
        val module = moduleWithPrefs(emptyMap())
        val beforeLoaded = snapshot()

        // onModuleLoaded does not register the preference listener.
        assertEquals(0, beforeLoaded.registerSuccess)
        assertEquals(0, beforeLoaded.activeListeners)

        val base = snapshot()
        module.onPackageReady(packageReadyParam("com.android.systemui", "com.android.systemui"))

        assertOnlyActionHook(base)
        assertEquals(base.resources, resourceHookCount())
        assertEquals(base.fakes, fakesCount())
        // PreferenceBootstrap baseline listener registered by initPrefs().
        assertEquals(base.registerSuccess + 1, fakeSharedPreferences.registerCount)
        assertEquals(base.activeListeners + 1, fakeSharedPreferences.activeListenerCount)
        assertEquals(base.watcherAttempts, watcherAttempts)
        assertEquals(0, watcherAttempts)
    }

    @Test
    fun launcherActionInSystemUiProcess_needsOnlyActionHook() {
        val module = moduleWithPrefs(mapOf("launcher_swipedown_action" to 2))
        val base = snapshot()
        module.onPackageReady(packageReadyParam("com.android.systemui", "com.android.systemui"))

        assertOnlyActionHook(base)
        assertEquals(base.resources, resourceHookCount())
        assertEquals(base.watcherAttempts, watcherAttempts)
        assertEquals(base.registerSuccess + 1, fakeSharedPreferences.registerCount)
        assertEquals(base.activeListeners + 1, fakeSharedPreferences.activeListenerCount)
    }

    @Test
    fun unknownActionInSystemUiProcess_keepsOnlyHomeRestart() {
        val module = moduleWithPrefs(mapOf("unknown_feature_action" to 2))
        val base = snapshot()
        module.onPackageReady(packageReadyParam("com.android.systemui", "com.android.systemui"))

        assertOnlyActionHook(base)
        assertEquals(base.resources, resourceHookCount())
        assertEquals(base.watcherAttempts, watcherAttempts)
        assertEquals(base.registerSuccess + 1, fakeSharedPreferences.registerCount)
        assertEquals(base.activeListeners + 1, fakeSharedPreferences.activeListenerCount)
    }

    @Test
    fun validSystemUiAction_installsOnCreateHookAndExecutesWatchPreferencesOnce() {
        val module = moduleWithPrefs(mapOf("controls_backlong_action" to 2))
        val base = snapshot()
        module.onPackageReady(packageReadyParam("com.android.systemui", "com.android.systemui"))

        assertTrue("SystemUI onCreate hook should be installed", FakeXposedInterface.recordedHooks.size > base.hooks)
        assertEquals(base.resources, resourceHookCount())

        // After onPackageReady the baseline is active; no SystemUI watcher has
        // registered yet (and ensureWatcher will be a no-op once it is called).
        assertEquals(base.registerSuccess + 1, fakeSharedPreferences.registerCount)
        assertEquals(base.activeListeners + 1, fakeSharedPreferences.activeListenerCount)
        assertEquals(base.watcherAttempts, watcherAttempts)

        // First onCreate after-callback runs setupStatusBar and watchPreferences.
        // Because the baseline listener is already active, ensureWatcher does not
        // register a second listener; it only verifies the existing watcher.
        MainModule.getResHooks().addResource("test", 123)
        assertEquals(base.fakes + 1, fakesCount())
        executeSystemUiOnCreate()
        assertEquals(base.fakes + 2, fakesCount())
        assertEquals(base.registerSuccess + 1, fakeSharedPreferences.registerCount)
        assertEquals(base.activeListeners + 1, fakeSharedPreferences.activeListenerCount)
        assertEquals(base.watcherAttempts, watcherAttempts)

        // Second onCreate after-callback is a no-op due to isHooked.
        val beforeSecond = snapshot()
        executeSystemUiOnCreate()
        assertEquals(beforeSecond.fakes, fakesCount())
        assertEquals(beforeSecond.registerSuccess, fakeSharedPreferences.registerCount)
        assertEquals(beforeSecond.activeListeners, fakeSharedPreferences.activeListenerCount)
        assertEquals(beforeSecond.watcherAttempts, watcherAttempts)
    }

    @Test
    fun resourceOnlyFeature_isNotSkippedByGate() {
        val module = moduleWithPrefs(mapOf("system_statusbarheight" to 20))
        val base = snapshot()
        module.onPackageReady(packageReadyParam("com.android.systemui", "com.android.systemui"))

        assertTrue("Resource hooks should be installed for system_statusbarheight", resourceHookCount() > base.resources)
        assertTrue("onCreate hook should still be installed", FakeXposedInterface.recordedHooks.size > base.hooks)
        assertEquals(base.registerSuccess + 1, fakeSharedPreferences.registerCount)

        // Watcher/ensure path is only invoked after onCreate.
        assertEquals(base.watcherAttempts, watcherAttempts)
        executeSystemUiOnCreate()
        assertEquals(base.fakes + 1, fakesCount())
        assertEquals(base.registerSuccess + 1, fakeSharedPreferences.registerCount)
    }

    @Test
    fun navbarResourceOnlyFeature_isNotSkippedByGate() {
        val module = moduleWithPrefs(mapOf("controls_navbarheight" to 20))
        val base = snapshot()
        module.onPackageReady(packageReadyParam("com.android.systemui", "com.android.systemui"))

        assertTrue("Resource hooks should be installed for controls_navbarheight", resourceHookCount() > base.resources)
        assertTrue("onCreate hook should still be installed", FakeXposedInterface.recordedHooks.size > base.hooks)
        assertEquals(base.registerSuccess + 1, fakeSharedPreferences.registerCount)
    }

    @Test
    fun nonSystemUiPackage_doesNotInstallSystemUiHooks() {
        val module = moduleWithPrefs(mapOf("controls_backlong_action" to 2))
        val base = snapshot()
        module.onPackageReady(packageReadyParam("com.some.other.app", "com.some.other.app"))

        assertEquals(base.hooks, FakeXposedInterface.recordedHooks.size)
        assertEquals(base.watcherAttempts, watcherAttempts)
        assertEquals(base.registerSuccess, fakeSharedPreferences.registerCount)
        assertEquals(0, fakeSharedPreferences.registerCount)
    }

    @Test
    fun consecutiveRunsAreIsolated() {
        // First run: full valid SystemUI lifecycle.
        val first = moduleWithPrefs(mapOf("controls_backlong_action" to 2))
        first.onPackageReady(packageReadyParam("com.android.systemui", "com.android.systemui"))
        executeSystemUiOnCreate()
        val afterFirst = snapshot()

        // Simulate tearDown / setUp reset manually.
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        MainModule.mPrefs = PrefMap()
        fakeSharedPreferences.reset()
        FakeXposedInterface.resetResourceHooks()
        FakeXposedInterface.remotePreferences = fakeSharedPreferences

        // Second run: all-off. No previous watcher should leak.
        val second = moduleWithPrefs(emptyMap())
        val beforeSecond = snapshot()
        second.onPackageReady(packageReadyParam("com.android.systemui", "com.android.systemui"))

        assertEquals("second run starts with no hooks", 0, beforeSecond.hooks)
        assertEquals("second run starts with no active listeners", 0, beforeSecond.activeListeners)
        assertEquals("second run starts with no register attempts", 0, beforeSecond.registerAttempts)

        assertOnlyActionHook(beforeSecond)
        assertEquals(0, watcherAttempts)
        assertEquals(1, fakeSharedPreferences.registerCount)
        assertEquals(1, fakeSharedPreferences.activeListenerCount)

        // Original first-run state should not be confused with the second.
        assertTrue("first run had more hooks", afterFirst.hooks > 0)
        assertTrue("first run had baseline listener", afterFirst.registerSuccess > 0)
    }
}
