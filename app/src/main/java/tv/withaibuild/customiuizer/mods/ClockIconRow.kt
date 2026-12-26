package tv.withaibuild.customiuizer.mods

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout

/** The icons' parent identifies a successfully rearranged bar, even on reinflation. */
internal class ClockIconRow private constructor(context: Context) : LinearLayout(context) {
    companion object {
        fun place(clock: View, start: LinearLayout, gap: View, icons: View, drip: View?, center: Boolean) {
            val contents = gap.parent as? LinearLayout ?: return
            if (start.parent !== contents || icons.parent !== contents || clock.parent !== start) return
            if (drip != null && (drip.parent !== start || drip === clock)) return
            val clockIndex = start.indexOfChild(clock)
            if (clockIndex < 0) return
            val gapIndex = contents.indexOfChild(gap)
            val iconIndex = contents.indexOfChild(icons)
            if (contents.indexOfChild(start) !in 0 until gapIndex || iconIndex <= gapIndex) return

            // Resolve the whole host hierarchy before removing any child.
            val row = ClockIconRow(contents.context)
            val clockParams = LayoutParams(WRAP_CONTENT, MATCH_PARENT)
            contents.removeViewAt(iconIndex)
            contents.addView(row, iconIndex, LayoutParams(0, MATCH_PARENT, 1f))
            row.addView(icons)
            start.removeViewAt(clockIndex)
            if (drip != null && start.indexOfChild(drip) > clockIndex) {
                start.removeView(drip)
                start.addView(drip, clockIndex)
            }
            if (center) {
                clockParams.gravity = Gravity.CENTER
                contents.addView(clock, gapIndex, clockParams)
            } else {
                row.addView(clock, clockParams)
            }
        }
    }

    fun align(bar: View, start: View, gap: View, icons: View, flat: Boolean, center: Boolean, notifications: View?) {
        if (flat) {
            equalWeight(icons)
            if (!center) return
            equalWeight(start)
            notifications?.visibility = VISIBLE
            start.setPaddingRelative(bar.paddingStart, 0, 0, 0)
            setPaddingRelative(0, 0, bar.paddingEnd, 0)
            bar.setPaddingRelative(0, bar.paddingTop, 0, bar.paddingBottom)
        } else if (center) {
            gap.visibility = GONE
            start.setPadding(0, 0, 0, 0)
            setPadding(0, 0, 0, 0)
        }
    }

    private fun equalWeight(view: View) {
        val params = view.layoutParams as? LayoutParams ?: return
        if (params.width == 0 && params.weight == 1f) return
        params.width = 0
        params.weight = 1f
        view.layoutParams = params
    }
}
