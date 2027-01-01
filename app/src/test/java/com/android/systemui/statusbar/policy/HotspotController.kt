package com.android.systemui.statusbar.policy

class HotspotController {
    var supported = true
    var ready = true
    var waiting = false
    var enabled = false
    var denied = false
    val requests = mutableListOf<Boolean>()

    fun isHotspotSupported() = supported
    fun isHotspotReady() = ready
    fun isHotspotTransient() = waiting
    fun isHotspotEnabled() = enabled

    fun setHotspotEnabled(value: Boolean) {
        requests.add(value)
        if (denied) throw SecurityException("tethering denied")
    }
}
