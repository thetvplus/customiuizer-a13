package tv.withaibuild.customiuizer.mods

import android.app.ActivityOptions
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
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

    @Test fun malformedRememberedWindowsDoNotDiscardOtherPackages() {
        SystemFreeformAndMultiWindowHooks.unserializeFwApps(
            "maps:0.7:1 2 300 400|damaged|badScale:NaN:-|negative:-1:-|badRect:0.4:x|:1:-|notes:0.0:-")
        assertEquals(setOf("maps", "notes"), fwApps.keys)
        assertEquals("1 2 300 400", fwApps.getValue("maps").second?.flattenToString())
        assertNull(fwApps.getValue("notes").second)
        val saved = SystemFreeformAndMultiWindowHooks.serializeFwApps()
        SystemFreeformAndMultiWindowHooks.unserializeFwApps(saved)
        assertEquals(setOf("maps", "notes"), fwApps.keys)
    }

    private class Service(@JvmField val mContext: Context)
    private class Task(pkg: String) {
        @JvmField val intent = Intent().setComponent(ComponentName(pkg, "Main"))
    }
    private class Root {
        fun anyTaskForId(id: Int, mode: Int, options: ActivityOptions, restore: Boolean) = Task("org.maps")
    }
    private class Supervisor(context: Context) {
        @JvmField val mService = Service(context)
        @JvmField val mRootWindowContainer = Root()
    }
    private class Options(private val value: ActivityOptions) {
        fun getOptions(supervisor: Supervisor): ActivityOptions = value
    }

    @Test fun cancelledAndFailedRecentLaunchesDoNotMarkAnAppAsFloating() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        val prefs = PrefMap<String, Any>()
        prefs["system_fw_sticky"] = true
        val server = refinementRuntime(prefs).lpparam as SystemServerStartingParam
        SystemFreeformAndMultiWindowHooks.StickyFloatingWindowsHook(server)
        val record = FakeXposedInterface.recordedHooks.single {
            it.executable.name == "startActivityFromRecents" && it.executable.parameterCount == 4
        }
        val host = Supervisor(RuntimeEnvironment.getApplication())
        val options = ActivityOptions::class.java.getMethod("makeBasic").invoke(null) as ActivityOptions
        XposedHelpers.callMethod(options, "setLaunchWindowingMode", 5)
        val args = listOf(1, 1000, 23, Options(options))
        fun launch(result: Int, error: Throwable? = null) =
            record.hook.intercept(FakeChain(record.executable, host, args, result, error))
        assertEquals(-96, launch(-96))
        val failure = IllegalStateException("start")
        assertSame(failure, assertThrows(IllegalStateException::class.java) { launch(0, failure) })
        assertTrue(fwApps.isEmpty())
        for (result in listOf(100, 102)) {
            assertEquals(result, launch(result))
            assertTrue(fwApps.isEmpty())
        }
        for (result in listOf(0, 2, 99)) {
            assertEquals(result, launch(result))
            assertEquals(setOf("org.maps"), fwApps.keys)
            fwApps.clear()
        }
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
