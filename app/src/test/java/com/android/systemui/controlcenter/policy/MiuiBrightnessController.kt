package com.android.systemui.controlcenter.policy

import android.view.ViewGroup

object BrightnessUtils {
    @JvmField var GAMMA_SPACE_MAX = 1000
}

class ControlCenterWindowViewController(val view: ViewGroup)
class ToggleSliderBase(val controlCenterWindowViewController: Any)

class MiuiBrightnessController(val mControl: ToggleSliderBase) {
    fun onStart(value: Int) = Unit
    fun onChanged(slider: ToggleSliderBase?, tracking: Boolean, automatic: Boolean, value: Int, stop: Boolean) = Unit
    fun onStop(value: Int) = Unit
}
