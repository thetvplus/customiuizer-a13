package tv.withaibuild.customiuizer.mods

import android.app.Application
import android.widget.FrameLayout
import android.widget.SeekBar
import android.widget.TextView
import com.android.systemui.controlcenter.policy.BrightnessUtils
import com.android.systemui.controlcenter.policy.ControlCenterWindowViewController
import com.android.systemui.controlcenter.policy.MiuiBrightnessController
import com.android.systemui.controlcenter.policy.ToggleSliderBase
import com.android.systemui.settings.brightness.BrightnessSliderController
import com.android.systemui.settings.brightness.MiuiBrightnessSlider
import com.android.systemui.statusbar.policy.BrightnessMirrorController
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.PrefMap
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class BrightnessPercentageTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun setup() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        MainModule.mPrefs = PrefMap()
        val loader = javaClass.classLoader!!
        val param = Proxy.newProxyInstance(loader, arrayOf(PackageReadyParam::class.java)) { _, method, _ ->
            if (method.name == "getClassLoader") loader else null
        } as PackageReadyParam
        SystemUIControlCenterHooks.BrightnessPctHook(param)
        BrightnessUtils.GAMMA_SPACE_MAX = 2000
    }

    @After fun cleanup() {
        BrightnessUtils.GAMMA_SPACE_MAX = 1000
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
    }

    private fun FrameLayout.percent() = (getChildAt(0) as TextView).text.toString()
    private fun MiuiBrightnessController.change(value: Int) =
        invokeRecordedRomHook(this, "onChanged", listOf(mControl, true, false, value, false))

    @Test fun controllerStartsAtItsOwnLevelAndIgnoresAnOldOwnersChangeAndStop() {
        val window = FrameLayout(app)
        val panel = ControlCenterWindowViewController(window)
        val old = MiuiBrightnessController(ToggleSliderBase(panel))
        val current = MiuiBrightnessController(ToggleSliderBase(object { fun get() = panel }))
        invokeRecordedRomHook(old, "onStart", listOf(500))
        assertEquals("25%", window.percent())
        invokeRecordedRomHook(current, "onStart", listOf(750))
        current.change(1200)
        old.change(0)
        invokeRecordedRomHook(old, "onStop", listOf(0))
        assertEquals(1, window.childCount)
        assertEquals("60%", window.percent())
        invokeRecordedRomHook(current, "onStop", listOf(1200))
        assertEquals(0, window.childCount)
    }

    @Test fun bothMirrorsReadTheActualSliderAfterTheNativeShowAndRespectWindowOwnership() {
        val window = FrameLayout(app)
        val old = BrightnessMirrorController(window)
        val current = BrightnessMirrorController(window)
        val first = BrightnessSliderController(old).`2`()
        val second = MiuiBrightnessSlider(current).`2`()
        val bar = SeekBar(app).apply {
            max = 65535
            progress = 32768
        }
        fun start(listener: Any, owner: BrightnessMirrorController) {
            invokeRecordedRomHook(listener, "onStartTrackingTouch", listOf(bar)) {
                invokeRecordedRomHook(owner, "showMirror", emptyList())
            }
        }
        invokeRecordedRomHook(second, "onStartTrackingTouch", listOf(bar))
        assertEquals(0, window.childCount)
        start(first, old)
        assertEquals("50%", window.percent())
        bar.progress = 65535
        invokeRecordedRomHook(first, "onProgressChanged", listOf(bar, bar.progress, true))
        assertEquals("100%", window.percent())
        bar.max = 1000
        bar.progress = 350
        start(second, current)
        assertEquals("35%", window.percent())
        bar.progress = 550
        invokeRecordedRomHook(second, "onProgressChanged", listOf(bar, bar.progress, true))
        bar.progress = 0
        invokeRecordedRomHook(first, "onProgressChanged", listOf(bar, bar.progress, true))
        invokeRecordedRomHook(old, "hideMirror", emptyList())
        assertEquals("55%", window.percent())
        invokeRecordedRomHook(current, "hideMirror", emptyList())
        assertEquals(0, window.childCount)
    }

    @Test fun failedNativeStartsNeverCreateLabels() {
        val window = FrameLayout(app)
        val controller = MiuiBrightnessController(ToggleSliderBase(ControlCenterWindowViewController(window)))
        val failure = IllegalStateException("failed")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            invokeRecordedRomHook(controller, "onStart", listOf(1000)) { throw failure }
        })
        assertEquals(0, window.childCount)
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            invokeRecordedRomHook(BrightnessMirrorController(window), "showMirror", emptyList()) { throw failure }
        })
        assertEquals(0, window.childCount)
    }
}
