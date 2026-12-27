package com.android.systemui.statusbar.policy

class LocationController {
    var enabled = false
        private set

    fun isLocationEnabled() = enabled

    fun setLocationEnabled(value: Boolean): Boolean {
        enabled = value
        return true
    }
}
