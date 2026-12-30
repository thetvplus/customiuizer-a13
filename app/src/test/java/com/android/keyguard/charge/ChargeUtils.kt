package com.android.keyguard.charge

object ChargeUtils {
    @JvmField var sBatteryStatus: MiuiBatteryStatus? = null
}

class MiuiBatteryStatus(var charging: Boolean = true) {
    var failure: Throwable? = null
    var checks = 0
    fun isCharging(): Boolean {
        checks++
        failure?.let { throw it }
        return charging
    }
}
