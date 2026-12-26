package tv.withaibuild.customiuizer.mods

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.graphics.Region
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.SeekBar
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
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

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun centralVolumeTracksNativeProgressAndReleasesTheLatestNativePose() {
        Robolectric.buildActivity(Activity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val panel = FrameLayout(activity)
            val column = FrameLayout(activity)
            val bar = SeekBar(activity).apply { max = 1600; progress = 800 }
            val icon = ImageView(activity)
            val progress = View(activity)
            val shadow = View(activity)
            column.addView(bar, 40, 220)
            column.addView(icon)
            column.addView(progress)
            panel.addView(column)
            val host = FrameLayout(activity)
            host.addView(panel, 155, 180)
            activity.setContentView(host)
            val hud = ClassicVolumeHud(panel, column, bar, icon, progress, shadow, null, 0) { 0 }
            hud.attach()
            assertEquals(bar.layoutParams.width, bar.layoutParams.height)
            assertEquals(View.GONE, progress.visibility)
            panel.layout(100, 20, 255, 200)
            column.layout(0, 0, 155, 155)
            bar.layout(0, 0, 155, 155)
            hud.onPreDraw()
            val region = Region()
            hud.updateTouchRegion(region)
            val location = IntArray(2)
            panel.getLocationInWindow(location)
            assertEquals(location[0], region.bounds.left)
            assertEquals(location[1], region.bounds.top)
            assertEquals(180, region.bounds.height())
            val centered = panel.translationX
            hud.onPreDraw()
            assertEquals(centered, panel.translationX, 0f)
            val bitmap = Bitmap.createBitmap(155, 155, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            hud.draw(canvas)
            assertNotEquals(bitmap.getPixel(15, 128), bitmap.getPixel(80, 128))
            bar.progress = 1600
            panel.translationX = 7f
            hud.onPreDraw()
            hud.draw(canvas)
            assertEquals(bitmap.getPixel(15, 128), bitmap.getPixel(139, 128))
            icon.alpha = .65f
            host.removeView(panel)
            assertEquals(.65f, icon.alpha, .001f)
            assertEquals(7f, panel.translationX, 0f)
            assertEquals(1f, bar.alpha, 0f)
            assertEquals(40, bar.layoutParams.width)
            assertEquals(220, bar.layoutParams.height)
            assertEquals(View.VISIBLE, progress.visibility)
            assertEquals(View.VISIBLE, shadow.visibility)
            assertEquals(1600, bar.progress)
        }
    }

    @Test fun centralVolumeReservesTheExpansionButtonAndUsesNativeHeadsetIcons() {
        assertEquals(170f, ClassicVolumeHud.verticalPosition(20, 420, 100, 100, 30, 0), 0f)
        assertEquals(20f, ClassicVolumeHud.verticalPosition(20, 270, 100, 100, 30, -100), 0f)
        assertEquals(140f, ClassicVolumeHud.verticalPosition(20, 270, 100, 100, 30, 100), 0f)
        assertEquals(0, ClassicVolumeHud.glyphFor("ic_miui_volume_headset"))
        assertNotEquals(0, ClassicVolumeHud.glyphFor("ic_miui_volume_media_mute_collpased"))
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
