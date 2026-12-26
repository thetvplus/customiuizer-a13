package tv.withaibuild.customiuizer.mods

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Region
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.widget.ImageView
import android.widget.SeekBar
import androidx.core.graphics.withClip
import java.lang.ref.WeakReference
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findClass
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findField
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findFieldIfExists
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findMethodExact
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.installHookGroup

/** The plugin owns the stream, route icon, gestures, safety warnings and expanded dialog. */
internal object IosVolumeStyle {
    fun install(loader: ClassLoader) {
        val name = "com.android.systemui.miui.volume.MiuiVolumeDialogImpl"
        val dialog = findClass(name, loader)
        val column = findClass("$name\$VolumeColumn", loader)
        if (MainModule.mPrefs.getStringAsInt("system_volume_ios_style", 1) == 2) {
            installClassic(loader, dialog, column)
            return
        }
        val listener = findClass("$name\$VolumeSeekBarChangeListener", loader)
        val vertical = findClass("miui.systemui.widget.VerticalSeekBar", loader)
        val columns = findField(dialog, "mColumns")
        val expanded = findField(dialog, "mExpanded")
        val slider = findField(column, "slider")
        val view = findField(column, "view")
        val icon = findField(column, "icon")
        val progress = findFieldIfExists(column, "progressViewBg")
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
                        if (current != null) {
                            current.clearBackground(bar)
                        } else {
                            val track = SideVolumeTrack(bar, icon.get(row) as View, compact, progress?.get(row) as? View)
                            track.clearBackground(bar)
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
            findMethodExact(dialog, "showVolumeDialogH", Integer.TYPE) to update,
        ))
    }

    private fun installClassic(loader: ClassLoader, dialog: Class<*>, column: Class<*>) {
        val root = findField(dialog, "mDialogView")
        val shadow = findField(dialog, "mShadowView")
        val more = findField(root.type, "mExpandButton")
        val columns = findField(dialog, "mColumns")
        val temp = findField(dialog, "mTempColumn")
        val showing = findField(dialog, "mShowing")
        val expanded = findField(dialog, "mExpanded")
        val view = findField(column, "view")
        val slider = findField(column, "slider")
        val progress = findFieldIfExists(column, "progressViewBg")
        val icon = findField(column, "icon")
        val resource = findField(column, "cachedIconRes")
        val headset = findFieldIfExists(dialog, "mIsHeadset")
        val stream = findField(column, "ss")
        val bluetooth = findFieldIfExists(stream.type, "routedToBluetooth")
        val remote = findFieldIfExists(stream.type, "dynamic")
        val info = findClass("android.view.ViewTreeObserver\$InternalInsetsInfo", loader)
        val region = findField(info, "touchableRegion")
        val offset = MainModule.mPrefs.getInt("system_volume_ios_classic_offset", 100).coerceIn(0, 200) - 100

        // The panel owns the attachment. A plugin loader must never retain its last window.
        var active = WeakReference<ClassicVolumeHud>(null)
        val update = object : MethodHook() {
            override fun after(callback: AfterHookCallback) {
                if (callback.getThrowable() != null) return
                val owner = callback.getThisObject()
                val current = active.get()
                if (expanded.getBoolean(owner)) {
                    current?.close()
                    return
                }
                if (!showing.getBoolean(owner)) return
                val panel = root.get(owner) as? View ?: return
                val rows = columns.get(owner) as List<*>
                var selected: Any? = null
                var container: View? = null
                for (index in 0..rows.size) {
                    val row = (if (index == rows.size) temp.get(owner) else rows[index]) ?: continue
                    val candidate = view.get(row) as? View ?: continue
                    if (candidate === container || !visibleColumn(candidate, panel)) continue
                    if (selected != null) {
                        current?.close()
                        return
                    }
                    selected = row
                    container = candidate
                }
                val bar = selected?.let { slider.get(it) as? SeekBar }
                if (bar == null || container == null || bar.parent !== container) {
                    current?.close()
                    return
                }
                if (current != null && current.matches(panel, bar)) {
                    current.refresh()
                    return
                }
                current?.close()
                val image = icon.get(selected) as? ImageView ?: return
                val hud = ClassicVolumeHud(panel, container, bar, image, progress?.get(selected) as? View,
                    shadow.get(owner) as? View, more.get(panel) as? View, offset) {
                    val state = stream.get(selected)
                    if (state == null || headset?.getBoolean(owner) == true || bluetooth?.getBoolean(state) == true ||
                        remote?.getBoolean(state) == true) 0 else resource.getInt(selected)
                }
                hud.attach()
                active = WeakReference(hud)
            }
        }
        val insets = object : MethodHook() {
            override fun after(callback: AfterHookCallback) {
                if (callback.getThrowable() != null) return
                val hud = active.get() ?: return
                if (callback.getThisObject() === hud.panel) {
                    hud.updateTouchRegion(region.get(callback.getArg(0)) as Region)
                }
            }
        }
        installHookGroup(listOf(
            findMethodExact(root.type, "onComputeInternalInsets", info) to insets,
            findMethodExact(dialog, "updateColumnH", column) to update,
            findMethodExact(dialog, "updateTempColumnH", java.lang.Boolean.TYPE, java.lang.Boolean.TYPE) to update,
            findMethodExact(dialog, "updateExpandedH", java.lang.Boolean.TYPE, java.lang.Boolean.TYPE, java.lang.Boolean.TYPE) to update,
            findMethodExact(dialog, "showVolumeDialogH", Integer.TYPE) to update,
        ))
    }

    private fun visibleColumn(view: View, panel: View): Boolean {
        var current = view
        while (current !== panel) {
            if (current.visibility != View.VISIBLE) return false
            current = current.parent as? View ?: return false
        }
        return true
    }
}

/** MIUI rotates the canvas by -90° before drawing a horizontal progress drawable. */
internal class SideVolumeTrack(bar: SeekBar, private val icon: View, private val compact: Boolean,
    private val progress: View? = null) : Drawable(), View.OnAttachStateChangeListener {
    private val progressAlpha = progress?.alpha
    private var background = bar.background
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

    fun clearBackground(bar: SeekBar) {
        if (bar.background != null) {
            background = bar.background
            bar.background = null
        }
        if (progress != null && progress.alpha != 0f) progress.alpha = 0f
    }

    override fun onViewAttachedToWindow(v: View) {
        setWidthFraction(if (compact) 1f else 0f)
        if (!compact) scheduleSelf(collapse, SystemClock.uptimeMillis() + 1000)
    }

    override fun onViewDetachedFromWindow(v: View) {
        restore(v as SeekBar)
    }

    fun restore(bar: SeekBar) {
        bar.removeOnAttachStateChangeListener(this)
        unscheduleSelf(collapse)
        animation?.cancel()
        if (progress != null && progress.alpha == 0f && progressAlpha != null) progress.alpha = progressAlpha
        icon.alpha = iconAlpha
        if (bar.background == null) bar.background = background
        if (bar.progressDrawable === this) bar.progressDrawable = original
        if (bar.thumb == null) bar.thumb = thumb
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
        canvas.withClip(bounds.left.toFloat(), bounds.top.toFloat(),
            bounds.left + bounds.width() * (level / 10000f), bounds.bottom.toFloat()) {
            paint.color = android.graphics.Color.WHITE
            paint.alpha = opacity
            drawPath(outline, paint)
        }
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
