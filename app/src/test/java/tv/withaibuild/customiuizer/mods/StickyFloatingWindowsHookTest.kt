package tv.withaibuild.customiuizer.mods

import android.app.ActivityOptions
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.util.MiuiMultiWindowAdapter
import android.util.Pair
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import com.android.server.wm.MiuiFreeFormActivityStack
import com.android.server.wm.MiuiFreeFormGestureController
import com.android.server.wm.MiuiFreeFormGesturePointerEventListener
import com.android.server.wm.MiuiFreeFormWindowController
import com.android.server.wm.MiuiFreeFormWindowMotionHelper
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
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

    @Test fun legacyEmptyBoundsRetainTheAppWithoutApplyingInvalidGeometry() {
        SystemFreeformAndMultiWindowHooks.unserializeFwApps("maps:0.7:0 0 0 0|notes:0.6:50 20 30 400")
        assertEquals(setOf("maps", "notes"), fwApps.keys)
        assertNull(fwApps.getValue("maps").second)
        assertNull(fwApps.getValue("notes").second)
    }

    private class Windows {
        val stacks = mutableMapOf(
            23 to MiuiFreeFormActivityStack("org.maps"),
            41 to MiuiFreeFormActivityStack("org.notes")
        )
        fun getMiuiFreeFormActivityStack(id: Int) = stacks[id]
    }

    private class Service(@JvmField val mContext: Context) {
        val controller = MiuiFreeFormGestureController(mContext)
        @JvmField val mGlobalLock = Any()
        @JvmField val mMiuiFreeFormManagerService = Windows()
        @JvmField val mRootWindowContainer = Root()
        fun stack(id: Int) = mMiuiFreeFormManagerService.stacks.getValue(id)
    }
    private class Task(pkg: String) {
        @JvmField val intent = Intent().setComponent(ComponentName(pkg, "Main"))
    }
    private class Root {
        val modes = mutableListOf<Int>()
        fun anyTaskForId(id: Int, mode: Int): Task {
            modes.add(mode)
            return Task(if (id == 23) "org.maps" else "org.notes")
        }
        fun anyTaskForId(id: Int, mode: Int, options: ActivityOptions, restore: Boolean) = anyTaskForId(id, mode)
    }
    private class Supervisor(context: Context) {
        @JvmField val mService = Service(context)
        @JvmField val mRootWindowContainer = Root()
    }
    private class Options(
        @JvmField val mOriginalOptions: ActivityOptions,
        @JvmField val mCallerOptions: ActivityOptions? = null
    ) {
        var validations = 0
        fun getOptions(supervisor: Supervisor): ActivityOptions {
            validations++
            return mCallerOptions ?: mOriginalOptions
        }
    }

    private fun install(): Service {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        val prefs = PrefMap<String, Any>()
        prefs["system_fw_sticky"] = true
        val server = refinementRuntime(prefs).lpparam as SystemServerStartingParam
        SystemFreeformAndMultiWindowHooks.StickyFloatingWindowsHook(server)
        return Service(RuntimeEnvironment.getApplication())
    }

    // Robolectric owns the AOSP service class. Use its actual method with a MIUI-shaped receiver.
    private fun Service.dispatch(name: String, args: List<Any?>, result: Any? = null, failure: Throwable? = null): Any? {
        val record = FakeXposedInterface.recordedHooks.single {
            it.executable.name == name && it.executable.parameterCount == args.size
        }
        val chain = FakeChain(record.executable, this, args, result, failure)
        return try {
            record.hook.intercept(chain)
        } finally {
            assertEquals(1, chain.proceedCount)
        }
    }

    private fun Service.resize(id: Int, bounds: Rect?, applied: Boolean = true, error: Throwable? = null) =
        dispatch("resizeTask", listOf(id, bounds, 0), applied, error)

    private fun Service.finish(stack: MiuiFreeFormActivityStack, split: Boolean = false) {
        invokeRecordedRomHook(controller, "notifyFullScreenWindowModeStart",
            listOf(if (split) 3 else 1, stack, split))
    }

    @Test fun rememberingWindowsLeavesTheSystemBlacklistAlone() {
        val service = install()
        fwApps["org.notes"] = Pair(0f, null)
        SystemFreeformAndMultiWindowHooks.storeFwAppsInSetting(service.mContext)
        fwApps.clear()
        val blocked = MiuiMultiWindowAdapter.FREEFORM_BLACK_LIST
        blocked.add("com.android.camera")
        try {
            service.dispatch("onSystemReady", emptyList())
            assertEquals(setOf("org.notes"), fwApps.keys)
            assertEquals(listOf("com.android.camera"), blocked)
            assertFalse(shadowOf(RuntimeEnvironment.getApplication()).registeredReceivers.any {
                it.intentFilter.hasAction("miui.intent.action_launch_fullscreen_from_freeform")
            })
        } finally {
            blocked.clear()
        }
    }

    @Test fun deniedOrFailedResizesPreserveSavedBoundsAndHostErrors() {
        val service = install()
        val original = Pair(0.6f, Rect(10, 20, 130, 240))
        fwApps["org.maps"] = original
        val request = Rect(0, 0, 1200, 1900)
        val failure = SecurityException("resize denied")
        assertSame(failure, assertThrows(SecurityException::class.java) {
            service.resize(23, request, error = failure)
        })
        assertSame(original, fwApps["org.maps"])
        assertEquals(false, service.resize(23, request, applied = false))
        assertSame(original, fwApps["org.maps"])
        service.stack(23).mTask.floating = false
        assertEquals(true, service.resize(23, service.stack(23).mTask.bounds))
        assertSame(original, fwApps["org.maps"])
    }

    @Test fun relaunchMayReturnFalseAfterApplyingBoundsAndDuplicateResizesAreIgnored() {
        val service = install()
        val stack = service.stack(23)
        fwApps["org.maps"] = Pair(0f, null)
        val request = Rect(stack.mTask.bounds)
        assertEquals(false, service.resize(23, request, applied = false))
        val saved = fwApps.getValue("org.maps")
        assertEquals(Pair(0.75f, request), saved)
        assertEquals(true, service.resize(23, request))
        assertSame(saved, fwApps["org.maps"])
        request.setEmpty()
        assertEquals(stack.mTask.bounds, saved.second)
        assertEquals(true, service.resize(23, request))
        stack.scale = Float.NaN
        assertEquals(true, service.resize(23, stack.mTask.bounds))
        assertSame(saved, fwApps["org.maps"])
        SystemFreeformAndMultiWindowHooks.restoreFwAppsInSetting(service.mContext)
        assertEquals(saved, fwApps.getValue("org.maps"))
    }

    @Test fun enteringSplitScreenDoesNotForgetTheWindow() {
        val service = install()
        fwApps["org.maps"] = Pair(0.6f, null)
        service.finish(service.stack(23), split = true)
        assertEquals(setOf("org.maps"), fwApps.keys)
        service.finish(service.stack(23))
        assertTrue(fwApps.isEmpty())
    }

    @Test fun unmatchedBroadcastCannotMaskANewManualTransition() {
        val service = install()
        val receiver = service.controller.FreeFormReceiver()
        fwApps["org.notes"] = Pair(0.6f, null)
        val other = Intent("miui.intent.action_launch_fullscreen_from_freeform")
            .putExtra("packageName", "org.missing").putExtra("userID", 0)
        if (FakeXposedInterface.findHook(receiver.javaClass.name, "onReceive") == null) {
            receiver.onReceive(service.mContext, other)
        } else {
            invokeRecordedRomHook(receiver, "onReceive", listOf(service.mContext, other))
        }
        service.finish(service.stack(41))
        assertTrue(fwApps.isEmpty())
    }

    @Test fun automaticFullscreenProtectsOnlyItsOwnStackUntilCompletion() {
        val service = install()
        val maps = service.stack(23)
        val notes = service.stack(41)
        val saved = Pair(0.6f, Rect(5, 8, 200, 240))
        fwApps["org.maps"] = saved
        fwApps["org.notes"] = Pair(0f, null)
        val pointer = MiuiFreeFormGesturePointerEventListener()
        invokeRecordedRomHook(pointer, "startFullScreenFromFreeFormAnimation", listOf(maps, "desktop")) {
            invokeRecordedRomHook(MiuiFreeFormWindowController(), "startContentAnimation",
                listOf(1, "org.maps", 3, maps))
        }
        service.resize(41, notes.mTask.bounds)
        assertEquals(notes.mTask.bounds, fwApps["org.notes"]?.second)
        service.finish(notes)
        service.resize(23, maps.mTask.bounds)
        service.finish(maps)
        assertEquals(setOf("org.maps"), fwApps.keys)
        assertSame(saved, fwApps["org.maps"])
        service.finish(maps)
        assertTrue(fwApps.isEmpty())
    }

    @Test fun miniWindowGestureProtectsSynchronousResizeButManualAndCancelledStartsDoNot() {
        val service = install()
        val maps = service.stack(23)
        val pointer = MiuiFreeFormGesturePointerEventListener()
        val motion = MiuiFreeFormWindowMotionHelper()
        val saved = Pair(0.6f, Rect(5, 8, 200, 240))
        fwApps["org.maps"] = saved
        invokeRecordedRomHook(pointer, "startFullScreenFromSmallAnimation", listOf(maps)) {
            invokeRecordedRomHook(motion, "startGestureAnimation", listOf(6, maps)) {
                service.resize(23, maps.mTask.bounds)
            }
        }
        service.finish(maps)
        assertSame(saved, fwApps["org.maps"])
        invokeRecordedRomHook(pointer, "startFullScreenFromFreeFormAnimation", listOf(maps)) { null }
        service.finish(maps)
        assertTrue(fwApps.isEmpty())

        fwApps["org.maps"] = saved
        val failure = IllegalStateException("animation failed")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            invokeRecordedRomHook(pointer, "startFullScreenFromFreeFormAnimation", listOf(maps)) {
                invokeRecordedRomHook(motion, "startGestureAnimation", listOf(15, maps)) { throw failure }
            }
        })
        service.finish(maps)
        assertTrue(fwApps.isEmpty())

        fwApps["org.maps"] = saved
        invokeRecordedRomHook(pointer, "startFullScreenFromFreeFormAnimation", listOf(maps)) {
            invokeRecordedRomHook(motion, "startGestureAnimation", listOf(15, maps))
        }
        invokeRecordedRomHook(motion, "startGestureAnimation", listOf(15, maps))
        service.finish(maps)
        assertTrue(fwApps.isEmpty())
    }

    @Test fun lookingUpRecentPackagesDoesNotRestoreTasksOrValidateOptionsTwice() {
        val service = install()
        val host = Supervisor(service.mContext)
        val record = FakeXposedInterface.recordedHooks.single {
            it.executable.name == "startActivityFromRecents" && it.executable.parameterCount == 4
        }
        fun basic() = ActivityOptions::class.java.getMethod("makeBasic").invoke(null) as ActivityOptions
        val floating = basic()
        XposedHelpers.callMethod(floating, "setLaunchWindowingMode", 5)
        fun launch(options: Options, result: Int) {
            val args = listOf(1, 1000, 23, options)
            val chain = object : FakeChain(record.executable, host, args, null, null) {
                override fun callHost(receiver: Any?, actual: List<Any?>): Any {
                    options.getOptions(host)
                    return result
                }
            }
            assertEquals(result, record.hook.intercept(chain))
            assertEquals(1, chain.proceedCount)
        }
        val options = Options(floating)
        launch(options, 102)
        assertTrue(fwApps.isEmpty())
        assertEquals(listOf(1), host.mRootWindowContainer.modes)
        assertEquals(1, options.validations)

        // A second caller supplies independent options. Leave the merge and its precedence to the host.
        val combined = Options(basic(), floating)
        launch(combined, 0)
        assertTrue(fwApps.isEmpty())
        assertEquals(listOf(1), host.mRootWindowContainer.modes)
        assertEquals(1, combined.validations)
    }

    @Test fun cancelledAndFailedRecentLaunchesDoNotMarkAnAppAsFloating() {
        install()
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
        install()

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
