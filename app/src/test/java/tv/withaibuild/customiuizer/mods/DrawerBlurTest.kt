package tv.withaibuild.customiuizer.mods

import android.view.View
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.PrefMap

class DrawerBlurTest {
    class Blur {
        @JvmField var minBlurRadius = 10
    }
    class Renderer(@JvmField val blurUtils: Blur) {
        fun applyBlurByRadius(view: View?, radius: Int, opaque: Boolean) {}
        fun applyBlur(view: View?, ratio: Float, opaque: Boolean) {}
    }
    class Shade {
        @JvmField val blurUtils = Blur()
        @JvmField val blurUtilsExt = Renderer(blurUtils)
        inner class Frame {
            fun doFrame(time: Long) {}
        }
    }
    class Panel(@JvmField val mBlurUtils: Renderer) {
        fun setBlurRatio(value: Float, animate: Boolean) {}
    }

    @Before fun install() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        MainModule.mPrefs = PrefMap()
        MainModule.mPrefs["system_drawer_blur"] = 50
        DrawerBlur.installShade(Shade.Frame::class.java)
        DrawerBlur.installPanel(Panel::class.java)
    }

    @After fun reset() {
        XposedHelpers.moduleInst = null
        FakeXposedInterface.reset()
        MainModule.mPrefs = PrefMap()
    }

    @Test fun shadeUsesNativeMinimumAndKeepsOtherFramesAndFailuresIsolated() {
        val shade = Shade()
        val other = Shade()
        val frame = shade.Frame()
        fun render(owner: Shade, radius: Int = 100) =
            invokeRecordedRomHook(owner.blurUtilsExt, "applyBlurByRadius", listOf(null, radius, true)) {
                assertEquals(true, it[2])
                it[1]
            }
        val failure = IllegalStateException("frame")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            invokeRecordedRomHook(frame, "doFrame", listOf(0L)) {
                assertEquals(55, render(shade))
                assertEquals(0, render(shade, 0))
                assertEquals(100, render(other))
                shade.blurUtils.minBlurRadius = 20
                assertEquals(60, render(shade))
                MainModule.mPrefs["system_drawer_blur"] = 0
                assertEquals(0, render(shade))
                throw failure
            }
        })
        assertEquals(100, render(shade))
    }

    @Test fun panelKeepsNativeTransitionProgressAndAppliesTheRatioOnlyToItsRenderer() {
        val renderer = Renderer(Blur())
        val panel = Panel(renderer)
        fun draw(target: Renderer) = invokeRecordedRomHook(target, "applyBlur", listOf(null, 0.8f, true)) { it[1] }
        invokeRecordedRomHook(panel, "setBlurRatio", listOf(0.8f, true)) {
            assertEquals(0.8f, it[0])
            assertEquals(0.4f, draw(renderer))
            assertEquals(0.8f, draw(Renderer(Blur())))
            MainModule.mPrefs["system_drawer_blur"] = 100
            assertEquals(0.8f, draw(renderer))
        }
        MainModule.mPrefs["system_drawer_blur"] = 0
        assertEquals(0.8f, draw(renderer))
    }
}
