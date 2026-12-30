package com.android.systemui.statusbar.phone

class MiuiPhoneStatusBarView {
    @JvmField var mBattery: android.view.View? = null
    @JvmField var mCurrentStatusBarType = 0
    @JvmField var mDripStatusBarLeftStatusIconArea: android.view.View? = null
    @JvmField val mDripNetworkSpeedView = com.android.systemui.statusbar.views.NetworkSpeedView()
    fun updateCutoutLocation(cutout: android.util.Pair<*, *>?) {}
    fun onFinishInflate() {}
    fun onAttachedToWindow() {}
}
