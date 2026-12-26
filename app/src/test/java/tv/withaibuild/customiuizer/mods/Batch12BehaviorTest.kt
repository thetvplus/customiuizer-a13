package tv.withaibuild.customiuizer.mods

import com.android.server.policy.MiuiKeyShortcutManager
import com.miui.server.input.util.ShortCutActionsUtils
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.catalog.FeatureDispatcher
import tv.withaibuild.customiuizer.mods.catalog.FeatureInstallRegistry
import tv.withaibuild.customiuizer.mods.catalog.FeatureRuntime
import tv.withaibuild.customiuizer.mods.diagnostics.DiagnosticRecorder
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy

/**
 * Behavior tests for catalog expansion batch 12 (continued) screenshot overlay hook.
 */
class Batch12BehaviorTest {

    private val logMessages = mutableListOf<String>()

    @Before
    fun setUp() {
        DiagnosticRecorder.reset()
        FeatureInstallRegistry.clearStatesForTesting()
        FakeXposedInterface.reset()
        logMessages.clear()
        DiagnosticRecorder.clock = { 0L }
        DiagnosticRecorder.logger = { line ->
            if (!line.startsWith("Diagnostic[rom.environment]")) logMessages += line
        }
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        MainModule.mPrefs = PrefMap()
    }

    @After
    fun tearDown() {
        DiagnosticRecorder.reset()
        FeatureInstallRegistry.clearStatesForTesting()
        FakeXposedInterface.reset()
        MainModule.mPrefs = PrefMap()
        XposedHelpers.moduleInst = null
    }

    private fun runtime(prefs: PrefMap<String, Any>): FeatureRuntime {
        @Suppress("UNCHECKED_CAST")
        MainModule.mPrefs = prefs
        val classLoader = this.javaClass.classLoader!!
        val lpparam = Proxy.newProxyInstance(
            classLoader,
            arrayOf(io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam::class.java),
            InvocationHandler { _, m, _ ->
                when (m.name) {
                    "getClassLoader" -> classLoader
                    "getProcessName" -> "android"
                    else -> null
                }
            }
        ) as io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
        return FeatureDispatcher.createRuntime("android", lpparam, classLoader, prefs)
    }

    @Test
    fun tempHideOverlayApp_disabledPathDoesNotExecuteInstaller() {
        val prefs = PrefMap<String, Any>()
        val server = runtime(prefs)

        assertFalse("tempHideOverlayApp disabled", FeatureDispatcher.installById("tempHideOverlayApp", server))
    }

    @Test
    fun tempHideOverlayApp_installsWhenEnabled() {
        val prefs = PrefMap<String, Any>()
        prefs["system_screenshot_overlay"] = true
        val server = runtime(prefs)

        assertTrue("tempHideOverlayApp first install", FeatureDispatcher.installById("tempHideOverlayApp", server))
        assertTrue("tempHideOverlayApp second install is AlreadyInstalled", FeatureDispatcher.installById("tempHideOverlayApp", server))
    }

    @Test
    fun openAppInFreeForm_disabledPathDoesNotExecuteInstaller() {
        val prefs = PrefMap<String, Any>()
        val server = runtime(prefs)

        assertFalse("openAppInFreeForm disabled", FeatureDispatcher.installById("openAppInFreeForm", server))
    }

    @Test
    fun openAppInFreeForm_onlySharesNeedTheServerHook() {
        val prefs = PrefMap<String, Any>()
        prefs["system_notify_openinfw"] = true
        val server = runtime(prefs)

        assertFalse("notification clicks stay in SystemUI", FeatureDispatcher.installById("openAppInFreeForm", server))
        prefs["system_fw_forcein_actionsend"] = true
        assertTrue("openAppInFreeForm first install", FeatureDispatcher.installById("openAppInFreeForm", server))
        assertTrue("openAppInFreeForm second install is AlreadyInstalled", FeatureDispatcher.installById("openAppInFreeForm", server))
    }

    @Test
    fun selectiveToasts_disabledPathDoesNotExecuteInstaller() {
        val prefs = PrefMap<String, Any>()
        val server = runtime(prefs)

        assertFalse("selectiveToasts disabled", FeatureDispatcher.installById("selectiveToasts", server))
    }

    @Test
    fun selectiveToasts_installsWhenEnabled() {
        val prefs = PrefMap<String, Any>()
        prefs["system_blocktoasts"] = "2"
        val server = runtime(prefs)

        assertTrue("selectiveToasts first install", FeatureDispatcher.installById("selectiveToasts", server))
        assertTrue("selectiveToasts second install is AlreadyInstalled", FeatureDispatcher.installById("selectiveToasts", server))
    }

    @Test
    fun navBarActions_disabledPathDoesNotExecuteInstaller() {
        val prefs = PrefMap<String, Any>()
        val server = runtime(prefs)

        assertFalse("navBarActions disabled", FeatureDispatcher.installById("navBarActions", server))
    }

    @Test
    fun navBarActions_installsWhenAnyPreferenceEnabled() {
        val prefs = PrefMap<String, Any>()
        prefs["controls_backlong_action"] = 2
        val server = runtime(prefs)

        assertTrue("navBarActions first install (controls_backlong_action)", FeatureDispatcher.installById("navBarActions", server))
        assertTrue("navBarActions second install is AlreadyInstalled", FeatureDispatcher.installById("navBarActions", server))
    }

    @Test
    fun powerDoubleTapAction_disabledPathDoesNotExecuteInstaller() {
        val prefs = PrefMap<String, Any>()
        val server = runtime(prefs)

        assertFalse("powerDoubleTapAction disabled", FeatureDispatcher.installById("powerDoubleTapAction", server))
    }

    @Test
    fun powerDoubleTapAction_installsWhenPowerDtEnabled() {
        val prefs = PrefMap<String, Any>()
        prefs["controls_powerdt_action"] = 2
        val server = runtime(prefs)

        assertTrue("powerDoubleTapAction first install (controls_powerdt_action)", FeatureDispatcher.installById("powerDoubleTapAction", server))
        assertTrue("powerDoubleTapAction second install is AlreadyInstalled", FeatureDispatcher.installById("powerDoubleTapAction", server))
    }

    @Test
    fun powerDoubleTapAction_installsWhenVolumeDownTorchEnabled() {
        val prefs = PrefMap<String, Any>()
        prefs["controls_volumedowndt_torch"] = true
        val server = runtime(prefs)

        assertTrue("powerDoubleTapAction first install (controls_volumedowndt_torch)", FeatureDispatcher.installById("powerDoubleTapAction", server))
        assertTrue("powerDoubleTapAction second install is AlreadyInstalled", FeatureDispatcher.installById("powerDoubleTapAction", server))
    }

    @Test
    fun stickyWindowsAcceptTheHyperOsFullscreenCallback() {
        val prefs = PrefMap<String, Any>()
        prefs["system_fw_sticky"] = true
        assertTrue(FeatureDispatcher.installById("stickyFloatingWindows", runtime(prefs)))
        assertTrue(FakeXposedInterface.recordedHooks.any {
            it.executable.name == "notifyFullScreenWindowModeStart" && it.executable.parameterCount == 3
        })
    }

    @Test
    fun volumeDownAndPowerDoubleTapDispatchIndependently() {
        val prefs = PrefMap<String, Any>()
        prefs["controls_volumedowndt_torch"] = true
        prefs["controls_powerdt_action"] = 2
        assertTrue(FeatureDispatcher.installById("powerDoubleTapAction", runtime(prefs)))
        val manager = MiuiKeyShortcutManager()
        assertEquals(true, invokeRecordedRomHook(manager, "isEnableVolumeDownKeyLaunchCamera", emptyList()))
        assertNull(FakeXposedInterface.findHook(manager.javaClass.name, "getVolumeDownKeyLaunchCamera"))
        val context = FakeContext()
        val shortcuts = ShortCutActionsUtils().apply { mContext = context }
        val forwarded = mutableListOf<List<Any?>>()
        fun trigger(reason: String) = invokeRecordedRomHook(shortcuts, "triggerFunction",
            listOf("launch_camera", reason, null, true)) { args ->
            forwarded.add(args)
            false
        }
        assertEquals(false, trigger("double_click_volume_down"))
        assertEquals(true, trigger("double_click_power"))
        assertEquals(GlobalActions.ACTION_PREFIX + "ExpandNotifications", context.sentBroadcasts.single().action)
        prefs["controls_powerdt_action"] = 1
        assertEquals(false, trigger("double_click_power"))
        assertEquals(false, trigger("long_press_volume_down"))
        prefs["controls_volumedowndt_torch"] = false
        assertEquals(false, invokeRecordedRomHook(manager, "isEnableVolumeDownKeyLaunchCamera", emptyList()))
        assertEquals(listOf(
            listOf("turn_on_torch", "double_click_volume_down", null, true),
            listOf("launch_camera", "double_click_power", null, true),
            listOf("launch_camera", "long_press_volume_down", null, true)
        ), forwarded)
    }

    @Test
    fun failedShortcutRedirectDoesNotEnableTheSystemCameraGesture() {
        val prefs = PrefMap<String, Any>()
        prefs["controls_volumedowndt_torch"] = true
        FakeXposedInterface.failHook("triggerFunction")
        FeatureDispatcher.installById("powerDoubleTapAction", runtime(prefs))
        assertFalse(FakeXposedInterface.recordedHooks.any { it.executable.declaringClass == MiuiKeyShortcutManager::class.java })
    }

    @Test
    fun multiWindowPlus_disabledPathDoesNotExecuteInstaller() {
        val prefs = PrefMap<String, Any>()
        val server = runtime(prefs)

        assertFalse("multiWindowPlus disabled", FeatureDispatcher.installById("multiWindowPlus", server))
    }

    @Test
    fun multiWindowPlus_installsWhenEnabled() {
        val prefs = PrefMap<String, Any>()
        prefs["system_fw_splitscreen"] = true
        val server = runtime(prefs)

        assertTrue("multiWindowPlus first install", FeatureDispatcher.installById("multiWindowPlus", server))
        assertTrue("multiWindowPlus second install is AlreadyInstalled", FeatureDispatcher.installById("multiWindowPlus", server))
    }

    @Test
    fun noFloatingWindowBlacklist_disabledPathDoesNotExecuteInstaller() {
        val prefs = PrefMap<String, Any>()
        val server = runtime(prefs)

        assertFalse("noFloatingWindowBlacklist disabled", FeatureDispatcher.installById("noFloatingWindowBlacklist", server))
    }

    @Test
    fun noFloatingWindowBlacklist_installsWhenEnabled() {
        val prefs = PrefMap<String, Any>()
        prefs["system_fw_noblacklist"] = true
        val server = runtime(prefs)

        assertTrue("noFloatingWindowBlacklist first install", FeatureDispatcher.installById("noFloatingWindowBlacklist", server))
        assertTrue("noFloatingWindowBlacklist second install is AlreadyInstalled", FeatureDispatcher.installById("noFloatingWindowBlacklist", server))

        val adapter = FakeXposedInterface.recordedHooks.filter {
            it.executable.declaringClass == android.util.MiuiMultiWindowAdapter::class.java
        }
        assertFalse(adapter.any { it.executable.name == "getListFromCloudData" })
        val getter = adapter.single { it.executable.name == "getFreeformBlackList" }
        assertEquals(0, getter.executable.parameterCount)
        val shared = arrayListOf("one", "two")
        val chain = FakeChain(getter.executable, null, emptyList(), shared, null)
        assertEquals(listOf("com.android.camera"), getter.hook.intercept(chain))
        assertEquals(1, chain.proceedCount)
        assertEquals(listOf("one", "two"), shared)
        val failure = IllegalStateException("cloud unavailable")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            getter.hook.intercept(FakeChain(getter.executable, null, emptyList(), null, failure))
        })
        val setter = adapter.single { it.executable.name == "setFreeformBlackList" }
        val update = FakeChain(setter.executable, null, listOf(shared), null, null)
        setter.hook.intercept(update)
        assertEquals(1, update.proceedCount)
        assertEquals(listOf("com.android.camera"), update.proceedArgs.single())
    }
}
