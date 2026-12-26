package tv.withaibuild.customiuizer.mods

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.graphics.Region
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tv.withaibuild.customiuizer.mods.recents.DeckHitTest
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
        val fill = View(app)
        val style = SideVolumeTrack(FrameLayout(app), bar, icon, false, fill)
        style.attach()
        assertEquals(0f, fill.alpha, 0f)
        bar.progress = 50
        val bitmap = Bitmap.createBitmap(40, 160, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.rotate(-90f, 20f, 80f)
        style.setBounds(-60, 60, 100, 100)
        style.draw(canvas)
        assertEquals(Color.WHITE, bitmap.getPixel(20, 130))
        assertNotEquals(Color.WHITE, bitmap.getPixel(20, 30))
        fill.alpha = .4f
        style.clearBackground()
        icon.alpha = .6f
        style.restore()
        assertEquals(.6f, icon.alpha, 0f)
        assertEquals(.4f, fill.alpha, 0f)
        assertSame(original, bar.progressDrawable)
        assertSame(thumb, bar.thumb)
        assertEquals(50, bar.progress)
    }

    @Test fun dismissingAnOldDialogDoesNotReleaseTheNewPanelsTrack() {
        val app = RuntimeEnvironment.getApplication()
        val first = FrameLayout(app)
        val second = FrameLayout(app)
        val old = SideVolumeTrack(first, SeekBar(app), View(app), false)
        val bar = SeekBar(app)
        val current = SideVolumeTrack(second, bar, View(app), false)
        old.attach()
        current.attach()
        assertSame(old, first.volumeStyle)
        old.restore()
        assertNull(first.volumeStyle)
        assertSame(current, second.volumeStyle)
        assertSame(current, bar.progressDrawable)
        current.restore()
        assertNull(second.volumeStyle)
    }

    @Test fun onlyOneVisibleVolumeColumnCanOwnTheCollapsedStyle() {
        val app = RuntimeEnvironment.getApplication()
        val panel = FrameLayout(app)
        val normal = FrameLayout(app).also { panel.addView(it) }
        val nested = FrameLayout(app).also { panel.addView(it) }
        val temp = FrameLayout(app).also { nested.addView(it) }
        val rows = listOf(normal, FrameLayout(app))
        fun selected() = IosVolumeStyle.singleColumn(rows, temp, panel) { it }
        assertNull(selected())
        nested.visibility = View.GONE
        assertSame(normal, selected())
        assertSame(normal, IosVolumeStyle.singleColumn(rows, normal, panel) { it })
        normal.visibility = View.INVISIBLE
        assertNull(selected())
        nested.visibility = View.VISIBLE
        assertSame(temp, selected())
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
            assertSame(hud, panel.volumeStyle)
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
            bar.alpha = .7f
            progress.visibility = View.INVISIBLE
            bar.layoutParams.width = 48
            hud.refresh()
            bar.layoutParams.height = 240
            icon.alpha = .65f
            host.removeView(panel)
            assertNull(panel.volumeStyle)
            assertEquals(.65f, icon.alpha, .001f)
            assertEquals(7f, panel.translationX, 0f)
            assertEquals(.7f, bar.alpha, 0f)
            assertEquals(48, bar.layoutParams.width)
            assertEquals(240, bar.layoutParams.height)
            assertEquals(View.INVISIBLE, progress.visibility)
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

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun deckUsesTheDrawnCardBoundsAndHonorsTheLauncherTranslationFlag() {
        val card = View(RuntimeEnvironment.getApplication()).apply {
            layout(30, 40, 130, 240)
            pivotX = 20f
            pivotY = 40f
            scaleX = .5f
            scaleY = .75f
            translationX = 60.5f
            translationY = -10f
        }
        val hit = DeckHitTest()
        assertFalse(hit.contains(card, 100f, 100f, false))
        assertTrue(hit.contains(card, 100.5f, 100f, false))
        assertFalse(hit.contains(card, 150.5f, 100f, false))
        assertTrue(hit.contains(card, 41f, 51f, true))
        card.rotation = 90f
        assertTrue(hit.contains(card, 30f, 80f, false))
        card.scaleX = 0f
        assertFalse(hit.contains(card, 110f, 70f, false))
    }

    @Test fun clockChecksAllParentsBeforeMovingAndRespectsRtlInsets() {
        val app = RuntimeEnvironment.getApplication()
        val bar = FrameLayout(app)
        val contents = LinearLayout(app).also { bar.addView(it) }
        val start = LinearLayout(app).also { contents.addView(it) }
        val clock = View(app).also { start.addView(it) }
        val gap = View(app).also { contents.addView(it) }
        val icons = View(app)
        fun place(drip: View? = null) = ClockIconRow.place(clock, start, gap, icons, drip, true)
        place()
        assertSame(start, clock.parent)
        contents.addView(icons)
        place(View(app))
        assertSame(start, clock.parent)
        assertSame(contents, icons.parent)

        // HyperOS has no separate left icon strip.
        place()
        val row = icons.parent as ClockIconRow
        place()
        assertSame(row, icons.parent)
        assertSame(contents, clock.parent)
        assertEquals(4, contents.childCount)
        for (view in listOf(bar, start, row)) view.layoutDirection = View.LAYOUT_DIRECTION_RTL
        bar.setPaddingRelative(32, 8, 12, 6)
        row.align(bar, start, gap, icons, true, true, null)
        assertEquals(32, start.paddingStart)
        assertEquals(12, row.paddingEnd)
        assertEquals(8, bar.paddingTop)
        assertEquals(6, bar.paddingBottom)
        bar.setPaddingRelative(0, 4, 56, 2)
        row.align(bar, start, gap, icons, true, true, null)
        assertEquals(0, start.paddingStart)
        assertEquals(56, row.paddingEnd)
        // PhoneStatusBarView.updateSafeInsets writes both edges, including real zeros.
        bar.setPadding(0, 4, 0, 2)
        row.align(bar, start, gap, icons, true, true, null)
        assertEquals(0, row.paddingEnd)
        row.align(bar, start, gap, icons, false, true, null)
        assertEquals(View.GONE, gap.visibility)
        assertEquals(0, row.paddingEnd)
        assertEquals(0, start.paddingStart)
    }

    @Test fun rightClockKeepsTheMiuiIconStripInItsOriginalContainer() {
        val app = RuntimeEnvironment.getApplication()
        val contents = LinearLayout(app)
        val start = LinearLayout(app).also { contents.addView(it) }
        val clock = View(app).also { start.addView(it) }
        start.addView(View(app))
        val drip = View(app).also { start.addView(it) }
        val gap = View(app).also { contents.addView(it) }
        val icons = View(app).also { contents.addView(it) }
        ClockIconRow.place(clock, start, gap, icons, drip, false)
        assertSame(drip, start.getChildAt(0))
        assertSame(icons.parent, clock.parent)
        assertSame(clock, (icons.parent as ClockIconRow).getChildAt(1))
    }

    @Test fun lockScreenDoubleTapUsesEventTimeAndLeavesTouchDispatchToTheHost() {
        val app = RuntimeEnvironment.getApplication()
        val lock = shadowOf(requireNotNull(app.getSystemService(KeyguardManager::class.java)))
        val view = View(app)
        val listener = SystemDisplayAndWindowHooks.SleepOnDoubleTap()
        fun touch(time: Long, action: Int = MotionEvent.ACTION_DOWN) {
            val event = MotionEvent.obtain(time, time, action, 20f, 30f, 0)
            try {
                assertFalse(listener.onTouch(view, event))
            } finally {
                event.recycle()
            }
        }
        fun sleeps() = shadowOf(app).broadcastIntents.count { it.action?.endsWith("GoToSleep") == true }
        lock.setKeyguardLocked(true)
        touch(0)
        touch(250)
        touch(300, MotionEvent.ACTION_CANCEL)
        touch(310)
        assertEquals(0, sleeps())
        touch(500)
        assertEquals(1, sleeps())
        lock.setKeyguardLocked(false)
        touch(600)
        touch(700)
        assertEquals(1, sleeps())
    }

    @Test fun deckKeepsTheHeaderOutOfLaunchBoundsAndLimitsTheVisibleTail() {
        val ratio = DeckViewport.pageScale(800f, 400f, 300f, 500f, 85)
        val model = IosDeckGeometry(800f, 300f, 2f, ratio)
        val zoom = model.scale(2, 2f)
        val rect = RectF(0f, 0f, 300f, 500f)
        model.content(rect, zoom, 40f)
        assertEquals(460f * zoom, rect.height(), .001f)
        assertTrue(500f * zoom <= 360f)
        assertTrue(model.left(2, 2f, 0f, zoom) > model.left(3, 2f, 0f, model.scale(3, 2f)))
        assertTrue(model.candidate(3, 20, 2f))
        assertFalse(model.candidate(10, 20, 2f))
        assertFalse(model.candidate(1, 1, 0f))
    }
}
