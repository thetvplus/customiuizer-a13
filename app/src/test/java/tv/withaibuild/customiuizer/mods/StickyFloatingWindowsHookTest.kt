package tv.withaibuild.customiuizer.mods

import android.app.Application
import android.util.Pair
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import com.android.server.wm.MiuiFreeFormActivityStack
import com.android.server.wm.MiuiFreeFormGestureController
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.SystemFreeformAndMultiWindowHooks.fwApps
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.PrefMap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class StickyFloatingWindowsHookTest {
    @After fun release() {
        fwApps.clear()
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
    }

    @Test fun hyperOsOnlyClearsTheReturningAppAfterASuccessfulTransition() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        val prefs = PrefMap<String, Any>()
        prefs["system_fw_sticky"] = true
        // Robolectric owns AOSP's task manager. The full MIUI contract is exercised on the JVM.
        val server = refinementRuntime(prefs).lpparam as SystemServerStartingParam
        SystemFreeformAndMultiWindowHooks.StickyFloatingWindowsHook(server)

        val context = RuntimeEnvironment.getApplication()
        val controller = MiuiFreeFormGestureController(context)
        val stack = MiuiFreeFormActivityStack("maps")
        val name = "notifyFullScreenWindowModeStart"
        fwApps["maps"] = Pair(0.7f, null)
        fwApps["notes"] = Pair(0.6f, null)
        SystemFreeformAndMultiWindowHooks.storeFwAppsInSetting(context)
        val failure = IllegalStateException("host rejected transition")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            invokeRecordedRomHook(controller, name, listOf(1, stack, false)) { throw failure }
        })
        assertTrue(fwApps.containsKey("maps"))
        invokeRecordedRomHook(controller, name, listOf(1, stack, false))
        assertEquals(setOf("notes"), fwApps.keys)
        SystemFreeformAndMultiWindowHooks.restoreFwAppsInSetting(context)
        assertEquals(setOf("notes"), fwApps.keys)
    }
}
