package com.android.systemui.statusbar.policy

import android.content.Context

interface BluetoothController

class BluetoothControllerImpl(@JvmField val mContext: Context) : BluetoothController {
    var reads = 0
    var cached: Collection<Any>? = emptyList()
    var failure: Throwable? = null

    fun getDevices(): Collection<Any>? {
        reads++
        failure?.let { throw it }
        return cached
    }

    fun updateConnected() {}
}
