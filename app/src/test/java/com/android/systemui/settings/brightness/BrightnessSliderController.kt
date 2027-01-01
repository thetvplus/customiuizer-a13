package com.android.systemui.settings.brightness

import android.widget.SeekBar
import com.android.systemui.statusbar.policy.BrightnessMirrorController

class BrightnessSliderController(val mMirrorController: BrightnessMirrorController?) {
    inner class `2` {
        fun onStartTrackingTouch(bar: SeekBar) = Unit
        fun onProgressChanged(bar: SeekBar, level: Int, user: Boolean) = Unit
    }
}

class MiuiBrightnessSlider(val mMirrorController: BrightnessMirrorController?) {
    inner class `2` {
        fun onStartTrackingTouch(bar: SeekBar) = Unit
        fun onProgressChanged(bar: SeekBar, level: Int, user: Boolean) = Unit
    }
}
