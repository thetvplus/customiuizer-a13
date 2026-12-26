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
import java.lang.reflect.Method
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findClass
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findField
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findFieldIfExists
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findMethodExact
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.installHookGroup

// Dialogs can overlap during reinflation. The additional field must not retain its own panel.
private const val VOLUME_STYLE = "a13.volume.style"
internal var View.volumeStyle: Drawable?
    get() = (XposedHelpers.getAdditionalInstanceField(this, VOLUME_STYLE) as? WeakReference<*>)?.get() as? Drawable
    set(value) {
        if (value == null) XposedHelpers.removeAdditionalInstanceField(this, VOLUME_STYLE)
        else XposedHelpers.setAdditionalInstanceField(this, VOLUME_STYLE, WeakReference(value))
    }

/** The plugin owns the stream, route icon, gestures, safety warnings and expanded dialog. */
internal object IosVolumeStyle {
    fun install(loader: ClassLoader) {
        val name = "com.android.systemui.miui.volume.MiuiVolumeDialogImpl"
        val dialog = findClass(name, loader)
        val column = findClass("$name\$VolumeColumn", loader)
        val root = findField(dialog, "mDialogView")
        val columns = findField(dialog, "mColumns")
        val temp = findField(dialog, "mTempColumn")
        val showing = findField(dialog, "mShowing")
        val expanded = findField(dialog, "mExpanded")
        val view = findField(column, "view")
        val slider = findField(column, "slider")
        val icon = findField(column, "icon")
        val progress = findFieldIfExists(column, "progressViewBg")
        val hooks = mutableListOf<Pair<Method, MethodHook>>()
        val classic = MainModule.mPrefs.getStringAsInt("system_volume_ios_style", 1) == 2
        val center = if (classic) Center(loader, dialog, column, root.type, hooks) else null
        val vertical = if (classic) null else findClass("miui.systemui.widget.VerticalSeekBar", loader)
        val compact = !classic && MainModule.mPrefs.getBoolean("system_volume_ios_compact")

        if (!classic) {
            val listener = findClass("$name\$VolumeSeekBarChangeListener", loader)
            fun tracking(active: Boolean) = object : MethodHook() {
                override fun after(callback: AfterHookCallback) {
                    if (callback.getThrowable() != null) return
                    val bar = callback.getArg(0) as? SeekBar ?: return
                    (bar.progressDrawable as? SideVolumeTrack)?.tracking(active)
                }
            }
            hooks += findMethodExact(listener, "onStartTrackingTouch", SeekBar::class.java) to tracking(true)
            hooks += findMethodExact(listener, "onStopTrackingTouch", SeekBar::class.java) to tracking(false)
        }

        val update = object : MethodHook() {
            override fun after(callback: AfterHookCallback) {
                if (callback.getThrowable() != null) return
                val owner = callback.getThisObject()
                val panel = root.get(owner) as? View ?: return
                val row = if (showing.getBoolean(owner) && !expanded.getBoolean(owner)) {
                    singleColumn(columns.get(owner) as List<*>, temp.get(owner), panel) { view.get(it) as? View }
                } else null
                val bar = row?.let { slider.get(it) as? SeekBar }
                val container = row?.let { view.get(it) as? View }
                val image = row?.let { icon.get(it) as? ImageView }
                val previous = panel.volumeStyle
                if (row == null || bar == null || container == null || image == null ||
                    bar.parent !== container || vertical?.isInstance(bar) == false) {
                    when (previous) {
                        is ClassicVolumeHud -> previous.close()
                        is SideVolumeTrack -> previous.restore()
                    }
                    return
                }
                val fill = progress?.get(row) as? View
                if (center != null) {
                    center.bind(owner, panel, row, container, bar, image, fill, previous as? ClassicVolumeHud)
                    return
                }
                if (previous is SideVolumeTrack && previous.matches(bar, image, fill)) {
                    previous.clearBackground()
                    return
                }
                (previous as? SideVolumeTrack)?.restore()
                SideVolumeTrack(panel, bar, image, compact, fill).attach()
            }
        }
        hooks += findMethodExact(dialog, "updateColumnH", column) to update
        hooks += findMethodExact(dialog, "updateTempColumnH", java.lang.Boolean.TYPE, java.lang.Boolean.TYPE) to update
        hooks += findMethodExact(dialog, "updateExpandedH", java.lang.Boolean.TYPE, java.lang.Boolean.TYPE, java.lang.Boolean.TYPE) to update
        hooks += findMethodExact(dialog, "showVolumeDialogH", Integer.TYPE) to update
        installHookGroup(hooks)
    }

    // The temporary slot may alias a regular column. Never style an ambiguous or detached layout.
    internal inline fun <T : Any> singleColumn(rows: List<T?>, temp: T?, panel: View, view: (T) -> View?): T? {
        var selected: T? = null
        var container: View? = null
        for (index in 0..rows.size) {
            val row = (if (index == rows.size) temp else rows[index]) ?: continue
            val candidate = view(row) ?: continue
            if (candidate === container || !visibleColumn(candidate, panel)) continue
            if (selected != null) return null
            selected = row
            container = candidate
        }
        return selected
    }

    private class Center(loader: ClassLoader, dialog: Class<*>, column: Class<*>, root: Class<*>,
        hooks: MutableList<Pair<Method, MethodHook>>) {
        private val shadow = findField(dialog, "mShadowView")
        private val more = findField(root, "mExpandButton")
        private val resource = findField(column, "cachedIconRes")
        private val headset = findFieldIfExists(dialog, "mIsHeadset")
        private val stream = findField(column, "ss")
        private val bluetooth = findFieldIfExists(stream.type, "routedToBluetooth")
        private val remote = findFieldIfExists(stream.type, "dynamic")
        private val offset = MainModule.mPrefs.getInt("system_volume_ios_classic_offset", 100).coerceIn(0, 200) - 100

        init {
            val info = findClass("android.view.ViewTreeObserver\$InternalInsetsInfo", loader)
            val region = findField(info, "touchableRegion")
            hooks += findMethodExact(root, "onComputeInternalInsets", info) to object : MethodHook() {
                override fun after(callback: AfterHookCallback) {
                    if (callback.getThrowable() != null) return
                    val panel = callback.getThisObject() as? View ?: return
                    val hud = panel.volumeStyle as? ClassicVolumeHud ?: return
                    hud.updateTouchRegion(region.get(callback.getArg(0)) as Region)
                }
            }
        }

        fun bind(owner: Any, panel: View, row: Any, container: View, bar: SeekBar, image: ImageView,
            fill: View?, current: ClassicVolumeHud?) {
            if (current != null && current.matches(container, bar, image, fill)) {
                current.refresh()
                return
            }
            current?.close()
            val hud = ClassicVolumeHud(panel, container, bar, image, fill,
                shadow.get(owner) as? View, more.get(panel) as? View, offset) {
                val state = stream.get(row)
                if (state == null || headset?.getBoolean(owner) == true || bluetooth?.getBoolean(state) == true ||
                    remote?.getBoolean(state) == true) 0 else resource.getInt(row)
            }
            hud.attach()
        }
    }

    internal fun visibleColumn(view: View, panel: View): Boolean {
        var current = view
        while (current !== panel) {
            if (current.visibility != View.VISIBLE) return false
            current = current.parent as? View ?: return false
        }
        return true
    }
}

/** MIUI rotates the canvas by -90° before drawing a horizontal progress drawable. */
internal class SideVolumeTrack(private val panel: View, private val bar: SeekBar,
    private val icon: View, private val compact: Boolean,
    private val progress: View? = null) : Drawable(), View.OnAttachStateChangeListener {
    private var progressAlpha = progress?.alpha
    private var background = bar.background
    private val original = bar.progressDrawable
    private val thumb = bar.thumb
    private val iconAlpha = icon.alpha
    private val density = bar.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outline = Path()
    private val collapse = Runnable { ModuleHelper.guarded { if (!closed && bar.isShown) resize(1f) } }
    private var animation: ValueAnimator? = null
    private var fraction = if (compact) 1f else 0f
    private var opacity = 255
    private var dirty = true
    private var closed = false

    fun matches(slider: SeekBar, image: View, fill: View?) =
        !closed && bar === slider && bar.progressDrawable === this && icon === image && progress === fill

    fun attach() {
        panel.volumeStyle = this
        clearBackground()
        bar.progressDrawable = this
        bar.thumb = null
        bar.addOnAttachStateChangeListener(this)
        if (bar.isAttachedToWindow) onViewAttachedToWindow(bar)
    }

    fun clearBackground() {
        if (bar.background != null) {
            background = bar.background
            bar.background = null
        }
        if (progress != null && progress.alpha != 0f) {
            progressAlpha = progress.alpha
            progress.alpha = 0f
        }
    }

    override fun onViewAttachedToWindow(v: View) {
        setWidthFraction(if (compact) 1f else 0f)
        if (!compact) scheduleSelf(collapse, SystemClock.uptimeMillis() + 1000)
    }

    override fun onViewDetachedFromWindow(v: View) = restore()

    fun restore() {
        if (closed) return
        closed = true
        if (panel.volumeStyle === this) panel.volumeStyle = null
        bar.removeOnAttachStateChangeListener(this)
        unscheduleSelf(collapse)
        animation?.cancel()
        if (progress != null && progress.alpha == 0f) progressAlpha?.let { progress.alpha = it }
        if (icon.alpha == iconOpacity(fraction)) icon.alpha = iconAlpha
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

    private fun iconOpacity(value: Float) = iconAlpha * (1f - value) * (1f - value)

    private fun setWidthFraction(value: Float) {
        val alpha = iconOpacity(value)
        if (icon.alpha != alpha) icon.alpha = alpha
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
