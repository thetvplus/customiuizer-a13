package com.android.systemui.statusbar.views

import android.content.Context
import android.util.AttributeSet
import android.widget.TextView
import com.android.systemui.plugins.DarkIconDispatcher
import com.android.systemui.statusbar.policy.NetworkSpeedState

open class NetworkSpeedView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    TextView(context, attrs), DarkIconDispatcher.DarkReceiver {
    @JvmField var blocked = false
    @JvmField var mShown = false
    @JvmField var mVisibleByController = false
    @JvmField var mVisibilityByDisableInfo = 0
    fun setBlocked(value: Boolean) { blocked = value }
    var textUpdates = 0
    fun setNetworkSpeed(value: String?) {
        textUpdates++
        text = value
    }
    fun applyNetworkSpeedState(state: NetworkSpeedState) {
        setNetworkSpeed(state.text)
        setVisibilityByController(state.visible)
    }
    fun onDensityOrFontScaleChanged() {}
    fun setVisibilityByController(value: Boolean) { mVisibleByController = value }
    fun getSlot(): String = "network_speed"
}
