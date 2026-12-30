package tv.withaibuild.customiuizer.mods

import android.app.Application
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.android.systemui.qs.MiuiQSContainer
import com.android.systemui.qs.QSContent
import com.android.systemui.qs.QSPanel
import com.android.systemui.settings.brightness.BrightnessSliderView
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
class InactiveBrightnessSliderTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun setup() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        MainModule.mPrefs = PrefMap()
    }

    @After fun cleanup() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
    }

    private fun install(mode: Int) {
        MainModule.mPrefs["system_inactivebrightness"] = mode.toString()
        val loader = javaClass.classLoader!!
        val ready = Proxy.newProxyInstance(loader, arrayOf(PackageReadyParam::class.java)) { _, method, _ ->
            if (method.name == "getClassLoader") loader else null
        } as PackageReadyParam
        SystemAudioAndVisualAndMoreHooks.InactiveBrightnessSliderHook(ready)
    }

    private fun inflate() = BrightnessSliderView(app).also {
        if (FakeXposedInterface.findHook(it.javaClass.name, "onFinishInflate") == null) it.onFinishInflate()
        else invokeRecordedRomHook(it, "onFinishInflate", emptyList())
    }

    private fun tap(view: BrightnessSliderView) {
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(1, 2, action, 2f, 2f, 0)
            try {
                val consumed = if (FakeXposedInterface.findHook(view.javaClass.name, "dispatchTouchEvent") == null) {
                    view.dispatchTouchEvent(event)
                } else invokeRecordedRomHook(view, "dispatchTouchEvent", listOf(event))
                assertEquals(true, consumed)
            } finally {
                event.recycle()
            }
        }
    }

    @Test fun defaultAndUnknownModesLeaveTheHostUntouched() {
        install(1)
        install(4)
        assertTrue(FakeXposedInterface.recordedHooks.isEmpty())
    }

    @Test fun displayOnlyLeavesTheStandaloneBrightnessDialogInteractive() {
        install(2)
        val dialog = FrameLayout(app)
        val view = inflate()
        dialog.addView(view)
        tap(view)
        assertEquals(2, view.touches)
    }

    @Test fun displayOnlyStopsBothShadeLayoutsBeforeTheirMirrorReceivesTheGesture() {
        install(2)
        val view = inflate()
        val content = LinearLayout(app)
        QSContent(app).addView(content)
        val panel = QSPanel(app)
        for (parent in listOf(content, panel)) {
            parent.addView(view)
            tap(view)
            assertEquals(0, view.forwarded)
            assertEquals(0, view.touches)
            parent.removeView(view)
        }
        FrameLayout(app).addView(view)
        tap(view)
        assertEquals(2, view.touches)
    }

    @Test fun hideFollowsNativeMarginsAndRecreatedContentWithoutAffectingOtherSliders() {
        install(3)
        val panel = QSPanel(app)
        val bar = inflate()
        panel.addView(bar, LinearLayout.LayoutParams(100, 80))
        val top = Math.round(2 * app.resources.displayMetrics.density)
        repeat(2) {
            invokeRecordedRomHook(panel, "setBrightnessViewMargin", emptyList())
            val params = bar.layoutParams as ViewGroup.MarginLayoutParams
            assertEquals(0, params.height)
            assertEquals(top, params.topMargin)
            assertEquals(0, params.bottomMargin)
            assertEquals(100, params.width)
        }
        val container = MiuiQSContainer(null)
        invokeRecordedRomHook(container, "addQSContent", emptyList())
        repeat(2) {
            val next = inflate()
            next.layoutParams = LinearLayout.LayoutParams(100, 80)
            container.brightnessView = next
            invokeRecordedRomHook(container, "addQSContent", emptyList())
            assertEquals(0, next.layoutParams.height)
        }
        val other = inflate()
        FrameLayout(app).addView(other, 100, 80)
        assertEquals(80, other.layoutParams.height)
        tap(other)
        assertEquals(2, other.touches)
    }

    @Test fun unchangedContentDoesNotRequestAnotherLayout() {
        install(3)
        val bar = inflate()
        bar.layoutParams = LinearLayout.LayoutParams(100, 80)
        val host = MiuiQSContainer(bar)
        invokeRecordedRomHook(host, "addQSContent", emptyList())
        bar.layout(0, 0, 100, 0)
        assertFalse(bar.isLayoutRequested)
        invokeRecordedRomHook(host, "addQSContent", emptyList())
        assertFalse(bar.isLayoutRequested)
    }

    @Test fun failedContentCreationPreservesTheHostFailureAndLayout() {
        install(3)
        val bar = inflate()
        bar.layoutParams = LinearLayout.LayoutParams(100, 80)
        val host = MiuiQSContainer(bar)
        val failure = IllegalStateException("content")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            invokeRecordedRomHook(host, "addQSContent", emptyList()) { throw failure }
        })
        assertEquals(80, bar.layoutParams.height)
    }
}
