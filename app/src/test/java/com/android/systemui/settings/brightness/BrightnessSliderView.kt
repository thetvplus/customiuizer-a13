package com.android.systemui.settings.brightness

import android.content.Context
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.SeekBar

class BrightnessSliderView(context: Context) : FrameLayout(context) {
    val mSlider = SeekBar(context)
    var forwarded = 0
    var touches = 0

    init {
        addView(mSlider)
        mSlider.setOnTouchListener { _, _ ->
            touches++
            true
        }
    }

    public override fun onFinishInflate() = super.onFinishInflate()

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        forwarded++
        return mSlider.dispatchTouchEvent(event)
    }
}
