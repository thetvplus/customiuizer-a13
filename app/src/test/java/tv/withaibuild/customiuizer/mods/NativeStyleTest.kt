package tv.withaibuild.customiuizer.mods

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.view.View
import android.widget.SeekBar
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tv.withaibuild.customiuizer.mods.recents.DeckViewport
import tv.withaibuild.customiuizer.mods.recents.IosDeckGeometry

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class NativeStyleTest {
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun nativeProgressFillsFromTheBottomAndExpansionRestoresTheSlider() {
        val app = RuntimeEnvironment.getApplication()
        val bar = SeekBar(app)
        val icon = View(app)
        val original = bar.progressDrawable
        val thumb = bar.thumb
        val style = SideVolumeTrack(bar, icon, false)
        bar.progressDrawable = style
        bar.thumb = null
        bar.progress = 50
        val bitmap = Bitmap.createBitmap(40, 160, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.rotate(-90f, 20f, 80f)
        style.setBounds(-60, 60, 100, 100)
        style.draw(canvas)
        assertEquals(Color.WHITE, bitmap.getPixel(20, 130))
        assertNotEquals(Color.WHITE, bitmap.getPixel(20, 30))
        style.restore(bar)
        assertSame(original, bar.progressDrawable)
        assertSame(thumb, bar.thumb)
        assertEquals(50, bar.progress)
    }

    @Test fun deckKeepsTheHeaderOutOfLaunchBoundsAndLimitsTheVisibleTail() {
        val ratio = DeckViewport.pageScale(800f, 400f, 300f, 500f, 85)
        val model = IosDeckGeometry(800f, 300f, 2f, ratio)
        val zoom = model.scale(2, 2f)
        val rect = RectF(0f, 0f, 300f, 500f)
        model.content(rect, zoom, 40f)
        assertEquals(460f * zoom, rect.height(), .001f)
        assertTrue(500f * zoom <= 360f)
        assertTrue(model.left(2, 2f, 0f) > model.left(3, 2f, 0f))
        assertTrue(model.candidate(3, 20, 2f))
        assertFalse(model.candidate(10, 20, 2f))
        assertFalse(model.candidate(1, 1, 0f))
    }
}
