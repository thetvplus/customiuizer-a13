package com.android.systemui.statusbar.policy

import android.content.Context
import android.os.Looper
import com.android.systemui.statusbar.phone.StatusBarIconControllerImpl

/** HyperOS 1 speed text, plus an unrelated overload that must never be hooked. */
@Suppress("UNUSED_PARAMETER")
open class NetworkSpeedController(
    @JvmField val mContext: Context,
    looper: Looper,
    @JvmField val mStatusBarIconController: StatusBarIconControllerImpl?
) {
    @JvmField var mBgHandler: android.os.Handler? = null
    fun updateNetworkSpeed() {}
    fun updateText(value: Array<String>) {}
    fun updateText(value: Int) {}
    fun postUpdateNetworkSpeedDelay(value: Long) {}

    companion object {
        @JvmStatic fun formatSpeed(context: Context, speed: Long): Array<String> = arrayOf("", "")
    }
}

class NetworkSpeedState {
    @JvmField var visible = false
    @JvmField var text: String? = null
}
