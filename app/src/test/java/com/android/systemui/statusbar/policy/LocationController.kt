package com.android.systemui.statusbar.policy

class LocationController {
    var restricted = false
    var enabled = false
        private set

    fun isLocationEnabled() = enabled

    fun setLocationEnabled(value: Boolean): Boolean {
        if (restricted) return false
        enabled = value
        return true
    }
}
