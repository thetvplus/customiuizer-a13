package com.android.systemui.statusbar.views

/** Minimal ABI stub for MonitorDeviceInfoHook getSlot isolation. */
open class NetworkSpeedView {
    @JvmField var blocked = false
    fun setBlocked(value: Boolean) { blocked = value }
    fun getSlot(): String = "network_speed"
}
