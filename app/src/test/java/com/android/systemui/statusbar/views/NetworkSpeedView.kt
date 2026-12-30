package com.android.systemui.statusbar.views

import android.content.Context
import android.util.AttributeSet
import android.widget.TextView
import com.android.systemui.plugins.DarkIconDispatcher

open class NetworkSpeedView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    TextView(context, attrs), DarkIconDispatcher.DarkReceiver {
    @JvmField var blocked = false
    @JvmField var mShown = false
    @JvmField var mVisibleByController = false
    @JvmField var mVisibilityByDisableInfo = 0
    fun setBlocked(value: Boolean) { blocked = value }
    fun setNetworkSpeed(value: String) { text = value }
    fun setVisibilityByController(value: Boolean) { mVisibleByController = value }
    fun getSlot(): String = "network_speed"
}
