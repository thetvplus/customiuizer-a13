package com.android.systemui.statusbar.phone

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.android.systemui.statusbar.views.NetworkSpeedView
import org.robolectric.RuntimeEnvironment

open class PhoneStatusBarView(context: Context) : FrameLayout(context) {
    @JvmField var mBattery: View? = null
    @JvmField var mClock: View? = null
    @JvmField var mCutoutSpace: View? = null
}

class MiuiStatusBatteryContainer(context: Context) : LinearLayout(context) {
    @JvmField var mStatusIcon: View? = null
}

class MiuiPhoneStatusBarView(context: Context = RuntimeEnvironment.getApplication()) : PhoneStatusBarView(context) {
    @JvmField var mCurrentStatusBarType = 0
    @JvmField var mDripStatusBarLeftStatusIconArea: View? = null
    @JvmField val mDripNetworkSpeedView = NetworkSpeedView(context)
    @JvmField var mSystemIconArea: View? = null
    @JvmField var mStatusBarLeftContainer: View? = null
    @JvmField var mDripStatusBarNotificationIconArea: View? = null
    @JvmField var mFullscreenStatusBarNotificationIconArea: View? = null
    @JvmField var mStatusBarStatusIcons: View? = null
    @JvmField var mStatusBatteryContainer: MiuiStatusBatteryContainer? = null
    fun updateCutoutLocation(cutout: android.util.Pair<*, *>?) {}
    public override fun onFinishInflate() = super.onFinishInflate()
    public override fun onAttachedToWindow() = super.onAttachedToWindow()
}
