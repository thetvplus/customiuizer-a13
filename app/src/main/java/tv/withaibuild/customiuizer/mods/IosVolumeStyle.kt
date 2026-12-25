package tv.withaibuild.customiuizer.mods

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.widget.SeekBar
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findClass
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findField
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findMethodExact
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.installHookGroup

/** The plugin owns the stream, route icon, gestures, safety warnings and expanded dialog. */
internal object IosVolumeStyle {
    fun install(loader: ClassLoader) {
        val name = "com.android.systemui.miui.volume.MiuiVolumeDialogImpl"
        val dialog = findClass(name, loader)
        val column = findClass("$name\$VolumeColumn", loader)
        val listener = findClass("$name\$VolumeSeekBarChangeListener", loader)
        val vertical = findClass("miui.systemui.widget.VerticalSeekBar", loader)
        val columns = findField(dialog, "mColumns")
        val expanded = findField(dialog, "mExpanded")
        val slider = findField(column, "slider")
        val view = findField(column, "view")
        val icon = findField(column, "icon")
        val compact = MainModule.mPrefs.getBoolean("system_volume_ios_compact")
        fun tracking(active: Boolean) = object : MethodHook() {
            override fun after(callback: AfterHookCallback) {
                if (callback.getThrowable() != null) return
                val bar = callback.getArg(0) as? SeekBar ?: return
                (bar.progressDrawable as? SideVolumeTrack)?.tracking(active)
            }
        }
        val update = object : MethodHook() {
            override fun after(callback: AfterHookCallback) {
                if (callback.getThrowable() != null) return
                val owner = callback.getThisObject()
                val wide = expanded.getBoolean(owner)
                val rows = columns.get(owner) as List<*>
                for (i in rows.indices) {
                    val row = rows[i] ?: continue
                    val bar = slider.get(row) as? SeekBar ?: continue
                    if (!vertical.isInstance(bar)) continue
                    val current = bar.progressDrawable as? SideVolumeTrack
                    val container = view.get(row) as View
                    if (wide || container.visibility != View.VISIBLE) {
                        current?.restore(bar)
                    } else {
                        // updateColumnH has just restored the MIUI background, including on expansion.
                        bar.background = null
                        if (current == null) {
                            val track = SideVolumeTrack(bar, icon.get(row) as View, compact)
                            bar.progressDrawable = track
                            bar.thumb = null
                            bar.addOnAttachStateChangeListener(track)
                            if (bar.isAttachedToWindow) track.onViewAttachedToWindow(bar)
                        }
                    }
                }
            }
        }
        installHookGroup(listOf(
            findMethodExact(listener, "onStartTrackingTouch", SeekBar::class.java) to tracking(true),
            findMethodExact(listener, "onStopTrackingTouch", SeekBar::class.java) to tracking(false),
            findMethodExact(dialog, "updateColumnH", column) to update,
        ))
    }
}

/** MIUI rotates the canvas by -90° before drawing a horizontal progress drawable. */
internal class SideVolumeTrack(bar: SeekBar, private val icon: View, private val compact: Boolean) :
    Drawable(), View.OnAttachStateChangeListener {
    private val original = bar.progressDrawable
    private val thumb = bar.thumb
    private val iconAlpha = icon.alpha
    private val density = bar.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outline = Path()
    private val collapse = Runnable { ModuleHelper.guarded { resize(1f) } }
    private var animation: ValueAnimator? = null
    private var fraction = if (compact) 1f else 0f
    private var opacity = 255
    private var dirty = true

    override fun onViewAttachedToWindow(v: View) {
        setWidthFraction(if (compact) 1f else 0f)
        if (!compact) scheduleSelf(collapse, SystemClock.uptimeMillis() + 1000)
    }

    override fun onViewDetachedFromWindow(v: View) {
        unscheduleSelf(collapse)
        animation?.cancel()
    }

    fun restore(bar: SeekBar) {
        bar.removeOnAttachStateChangeListener(this)
        onViewDetachedFromWindow(bar)
        icon.alpha = iconAlpha
        bar.progressDrawable = original
        bar.thumb = thumb
    }

    fun tracking(active: Boolean) {
        unscheduleSelf(collapse)
        when {
            active -> resize(0f)
            compact -> resize(1f)
            else -> scheduleSelf(collapse, SystemClock.uptimeMillis() + 1000)
        }
    }

    private fun resize(target: Float) {
        animation?.cancel()
        if (fraction == target) return
        val animator = animation ?: ValueAnimator().apply {
            duration = 190
            addUpdateListener { value -> ModuleHelper.guarded { setWidthFraction(value.animatedValue as Float) } }
            animation = this
        }
        animator.setFloatValues(fraction, target)
        animator.start()
    }

    private fun setWidthFraction(value: Float) {
        icon.alpha = iconAlpha * (1f - value) * (1f - value)
        if (fraction == value) return
        fraction = value
        dirty = true
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: android.graphics.Rect) { dirty = true }

    override fun onLevelChange(level: Int): Boolean {
        invalidateSelf()
        return true
    }

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        if (bounds.isEmpty) return
        if (dirty) {
            val width = minOf(bounds.height().toFloat(), (47f - 40f * fraction) * density)
            val margin = (bounds.height() - width) * .5f
            val top = bounds.top + margin * (1f + fraction)
            val radius = minOf(width * .5f, 15f * density)
            outline.rewind()
            outline.addRoundRect(bounds.left.toFloat(), top, bounds.right.toFloat(), top + width,
                radius, radius, Path.Direction.CW)
            dirty = false
        }
        paint.color = 0xff1c1c1e.toInt()
        paint.alpha = opacity * 156 / 255
        canvas.drawPath(outline, paint)
        if (level <= 0) return
        val saved = canvas.save()
        canvas.clipRect(bounds.left.toFloat(), bounds.top.toFloat(),
            bounds.left + bounds.width() * (level / 10000f), bounds.bottom.toFloat())
        paint.color = android.graphics.Color.WHITE
        paint.alpha = opacity
        canvas.drawPath(outline, paint)
        canvas.restoreToCount(saved)
    }

    override fun getAlpha() = opacity
    override fun setAlpha(alpha: Int) {
        if (opacity == alpha) return
        opacity = alpha
        invalidateSelf()
    }
    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }
    @Deprecated("Drawable opacity is no longer used")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
