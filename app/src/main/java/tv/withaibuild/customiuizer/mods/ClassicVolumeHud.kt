package tv.withaibuild.customiuizer.mods

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Region
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.ImageView
import android.widget.SeekBar
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.withSave
import kotlin.math.abs
import kotlin.math.roundToInt
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper

/** The native SeekBar remains the input target and the sole owner of stream progress. */
internal class ClassicVolumeHud(
    private val panel: View,
    private val column: View,
    private val bar: SeekBar,
    private val icon: ImageView,
    private val progress: View?,
    private val shadow: View?,
    private val more: View?,
    private val offset: Int,
    private val iconResource: () -> Int,
) : Drawable(), View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
    private val side = (155 * bar.resources.displayMetrics.density).roundToInt()
    private var originalWidth = bar.layoutParams.width
    private var originalHeight = bar.layoutParams.height
    private var barAlpha = bar.alpha
    private var iconAlpha = icon.alpha
    private var progressVisibility = progress?.visibility
    private var shadowVisibility = shadow?.visibility
    private var background = column.background
    private val location = IntArray(2)
    private var nativeX = panel.translationX
    private var nativeY = panel.translationY
    private var appliedX = Float.NaN
    private var appliedY = Float.NaN
    private var closed = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var source: Drawable? = null
    private var glyph: Drawable? = null
    private var steps = -1

    fun matches(container: View, slider: SeekBar, image: View, fill: View?) =
        !closed && column === container && bar === slider && icon === image && progress === fill

    fun attach() {
        panel.volumeStyle = this
        bar.addOnAttachStateChangeListener(this)
        column.overlay.add(this)
        if (bar.isAttachedToWindow) onViewAttachedToWindow(bar)
        refresh()
    }

    // updateColumnH writes the native dimensions and background again on route changes.
    fun refresh() {
        val params = bar.layoutParams
        if (params.width != side || params.height != side) {
            if (params.width != side) originalWidth = params.width
            if (params.height != side) originalHeight = params.height
            params.width = side
            params.height = side
            bar.layoutParams = params
        }
        if (column.background != null) {
            background = column.background
            column.background = null
        }
        if (bar.alpha != 0f) {
            barAlpha = bar.alpha
            bar.alpha = 0f
        }
        if (icon.alpha != 0f) {
            iconAlpha = icon.alpha
            icon.alpha = 0f
        }
        if (progress != null && progress.visibility != View.GONE) {
            progressVisibility = progress.visibility
            progress.visibility = View.GONE
        }
        if (shadow?.visibility == View.VISIBLE) {
            shadowVisibility = View.VISIBLE
            shadow.visibility = View.INVISIBLE
        }
    }

    override fun onViewAttachedToWindow(v: View) {
        v.viewTreeObserver.addOnPreDrawListener(this)
    }

    override fun onViewDetachedFromWindow(v: View) = close()

    fun close() {
        if (closed) return
        closed = true
        if (panel.volumeStyle === this) panel.volumeStyle = null
        bar.removeOnAttachStateChangeListener(this)
        val observer = bar.viewTreeObserver
        if (observer.isAlive) observer.removeOnPreDrawListener(this)
        column.overlay.remove(this)
        if (panel.translationX == appliedX) panel.translationX = nativeX
        if (panel.translationY == appliedY) panel.translationY = nativeY
        if (bar.alpha == 0f) bar.alpha = barAlpha
        if (icon.alpha == 0f) icon.alpha = iconAlpha
        if (column.background == null) column.background = background
        if (progress?.visibility == View.GONE) progressVisibility?.let { progress.visibility = it }
        if (shadow?.visibility == View.INVISIBLE) shadowVisibility?.let { shadow.visibility = it }
        val params = bar.layoutParams
        if (params.width == side || params.height == side) {
            if (params.width == side) params.width = originalWidth
            if (params.height == side) params.height = originalHeight
            bar.layoutParams = params
        }
    }

    // MIUI calculates the collapsed touch region from getLeft()/getTop(), before translation.
    fun updateTouchRegion(region: Region) {
        if (!place()) return
        panel.getLocationInWindow(location)
        region.set(location[0], location[1], location[0] + panel.width, location[1] + panel.height)
    }

    private fun place(): Boolean {
        if (closed || !bar.isShown || bar.width <= 0 || bar.height <= 0) return false
        val window = panel.rootView
        if (window.width <= 0 || window.height <= 0) return false
        if (panel.translationX != appliedX) nativeX = panel.translationX
        if (panel.translationY != appliedY) nativeY = panel.translationY
        bar.getLocationInWindow(location)
        val x = location[0]
        val y = location[1]
        val insets = panel.rootWindowInsets?.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val left = insets?.left ?: 0
        val right = window.width - (insets?.right ?: 0)
        val top = insets?.top ?: 0
        val bottom = window.height - (insets?.bottom ?: 0)
        var footer = 0
        if (more?.isShown == true) {
            more.getLocationInWindow(location)
            footer = (location[1] + more.height - y - bar.height).coerceAtLeast(0)
        }
        val dx = (left + right - bar.width) * .5f - x
        val dy = verticalPosition(top, bottom, bar.width, bar.height, footer, offset) - y
        // getLocationInWindow rounds to integer pixels. Never chase the half-pixel remainder.
        if (abs(dx) > .5f) {
            panel.translationX += dx
            appliedX = panel.translationX
        }
        if (abs(dy) > .5f) {
            panel.translationY += dy
            appliedY = panel.translationY
        }
        return true
    }

    override fun onPreDraw(): Boolean {
        if (!place()) return true
        val left = bar.left
        val top = bar.top
        setBounds(left, top, left + bar.width, top + bar.height)
        val value = ((bar.progress - bar.min) * 16L / (bar.max - bar.min).coerceAtLeast(1)).toInt()
        if (source !== icon.drawable) {
            source = icon.drawable
            glyph = loadGlyph()
            invalidateSelf()
        }
        if (steps != value) {
            steps = value
            invalidateSelf()
        }
        return true
    }

    private fun loadGlyph(): Drawable? {
        val drawable = ModuleHelper.guarded<Drawable?>("iOS 12 volume icon", null) {
            val id = iconResource()
            if (id == 0) return@guarded null
            val resource = glyphFor(icon.resources.getResourceEntryName(id))
            if (resource == 0) return@guarded null
            ResourcesCompat.getDrawable(ModuleHelper.getModuleRes(icon.context), resource, null)?.mutate()
        }
        // Keep headphones, Bluetooth, alarms and other native route symbols distinct.
        val image = drawable ?: source?.constantState?.newDrawable(icon.resources)?.mutate()?.apply {
            state = icon.drawableState
            setTint(0xff242426.toInt())
        } ?: return null
        val width = image.intrinsicWidth.coerceAtLeast(1)
        val height = image.intrinsicHeight.coerceAtLeast(1)
        val scale = 38.5f / maxOf(width, height)
        val halfW = (width * scale).roundToInt()
        val halfH = (height * scale).roundToInt()
        image.setBounds(78 - halfW, 74 - halfH, 78 + halfW, 74 + halfH)
        return image
    }

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        canvas.withSave {
            val unit = minOf(bounds.width(), bounds.height()) / 155f
            canvas.translate(bounds.exactCenterX() - 77.5f * unit, bounds.exactCenterY() - 77.5f * unit)
            canvas.scale(unit, unit)
            paint.color = 0xebd4d4d8.toInt()
            canvas.drawRoundRect(0f, 0f, 155f, 155f, 9f, 9f, paint)
            glyph?.draw(canvas)
            for (i in 0 until 16) {
                paint.color = if (i < steps) 0xff242426.toInt() else 0xffa0a0a5.toInt()
                val x = 14f + i * 8
                canvas.drawRect(x, 126f, x + 7f, 131f, paint)
            }
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Drawable opacity is no longer used")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        internal fun verticalPosition(top: Int, bottom: Int, width: Int, height: Int, footer: Int, offset: Int): Float {
            val center = (top + bottom - height) * .5f
            val limit = bottom - height - footer
            if (limit < top) return center
            return (center + width * offset / 100f).coerceIn(top.toFloat(), limit.toFloat())
        }

        internal fun glyphFor(name: String): Int = when (name) {
            "ic_miui_volume_media", "ic_miui_volume_media_collpased",
            "ic_miui_volume_speaker" -> R.drawable.ios12_volume_speaker
            "ic_miui_volume_media_mute", "ic_miui_volume_media_mute_collpased",
            "ic_miui_volume_speaker_mute" -> R.drawable.ios12_volume_mute
            "ic_miui_volume_ringer_on_seekbar",
            "ic_miui_volume_ringer_on_seekbar_collpased" -> R.drawable.ios12_volume_ringer
            "ic_miui_volume_ringer_mute_on_seekbar",
            "ic_miui_volume_ringer_mute_on_seekbar_collpased" -> R.drawable.ios12_volume_ringer_mute
            else -> 0
        }
    }
}
