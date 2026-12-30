package com.android.systemui.qs

import android.content.Context
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.android.systemui.settings.brightness.BrightnessSliderView

class QSContent(context: Context) : FrameLayout(context)

class MiuiQSContainer(var brightnessView: BrightnessSliderView?) {
    fun addQSContent() = Unit
}

class QSPanel(context: Context) : LinearLayout(context) {
    val brightnessView get() = getChildAt(0)

    fun setBrightnessViewMargin() {
        val view = brightnessView ?: return
        val margins = view.layoutParams as LayoutParams
        margins.topMargin = 24
        margins.bottomMargin = 8
        view.layoutParams = margins
    }
}
