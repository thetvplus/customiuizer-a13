package tv.withaibuild.customiuizer.mods

import android.view.WindowManager.LayoutParams.TYPE_APPLICATION
import android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
import com.android.server.wm.WindowSurfaceController
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.catalog.FeatureDispatcher
import tv.withaibuild.customiuizer.mods.catalog.FeatureInstallRegistry
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.Executable

class WindowSurfaceCallbackTest {
    private val controller = WindowSurfaceController::class.java
    private val constructor = controller.getDeclaredConstructor(
        Any::class.java, Any::class.java, Integer.TYPE, Any::class.java, Integer.TYPE
    )
    private val previousModule = XposedHelpers.moduleInst
    private val previousPrefs = MainModule.mPrefs

    @Before fun setUp() {
        FeatureInstallRegistry.clearStatesForTesting()
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
    }

    @After fun tearDown() {
        FakeXposedInterface.reset()
        FeatureInstallRegistry.clearStatesForTesting()
        XposedHelpers.moduleInst = previousModule
        MainModule.mPrefs = previousPrefs
    }

    private fun install(id: String, key: String) {
        val prefs = PrefMap<String, Any>().apply { put(key, true) }
        assertTrue(FeatureDispatcher.installById(id, refinementRuntime(prefs)))
    }

    private fun assertForwarded(target: Executable, args: List<Any?>, expected: List<Any?> = args) {
        val record = FakeXposedInterface.recordedHooks.single { it.executable == target }
        val original = args.toList()
        val chain = FakeChain(target, WindowSurfaceController(), args, null, null)
        assertNull(record.hook.intercept(chain))
        assertEquals(1, chain.proceedCount)
        assertEquals(expected, chain.proceedArgs?.asList() ?: chain.args)
        assertEquals("caller input", original, args)
    }

    @Test fun overlayOnlyChangesTheSkipBitOnOverlayWindows() {
        install("tempHideOverlayApp", "system_screenshot_overlay")
        val ordinary = listOf(Any(), Any(), 3, Any(), TYPE_APPLICATION)
        assertForwarded(constructor, ordinary)
        val overlay = listOf(Any(), Any(), 3, Any(), TYPE_APPLICATION_OVERLAY)
        val marked = overlay.toMutableList().apply { this[2] = 3 or 64 }
        assertForwarded(constructor, overlay, marked)
        assertForwarded(constructor, marked)
    }

    @Test fun overlayForwardsShortOrMalformedArgumentsUnchanged() {
        install("tempHideOverlayApp", "system_screenshot_overlay")
        assertForwarded(controller.getDeclaredConstructor(), emptyList())
        val args = listOf(Any(), Any(), 7, Any(), TYPE_APPLICATION_OVERLAY)
        assertForwarded(constructor, args.take(2))
        assertForwarded(constructor, args.take(4))
        assertForwarded(constructor, args.take(4) + "invalid")
        assertForwarded(constructor, listOf(Any(), Any(), "invalid", Any(), TYPE_APPLICATION_OVERLAY))
    }

    @Test fun removeSecurePreservesOtherFlagsAndAllUnrelatedArguments() {
        install("removeSecure", "system_removesecure")
        val args = listOf(Any(), Any(), 0x81, Any(), TYPE_APPLICATION)
        val cleared = args.toMutableList().apply { this[2] = 1 }
        assertForwarded(constructor, args, cleared)
        assertForwarded(constructor, cleared)
        assertForwarded(controller.getDeclaredConstructor(), emptyList())
        assertForwarded(constructor, listOf(Any(), Any(), "invalid", Any(), TYPE_APPLICATION))
    }

    @Test fun setSecureForwardsOneBooleanToTheOriginal() {
        install("removeSecure", "system_removesecure")
        val method = controller.getDeclaredMethod("setSecure", java.lang.Boolean.TYPE)
        assertForwarded(method, listOf(true), listOf(false))
        assertForwarded(method, listOf(false))
    }
}
