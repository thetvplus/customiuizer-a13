package com.android.systemui.statusbar.phone

class MiuiCollapsedStatusBarFragment {
    @JvmField var mStatusBar: MiuiPhoneStatusBarView? = null
    @JvmField var mDripNetworkSpeedSplitter: android.view.View? = null
    fun showSystemIconArea(animate: Boolean) {}
    fun hideSystemIconArea(animate: Boolean) {}
    fun initMiuiViewsOnViewCreated(view: android.view.View) {}
    fun showClock(visible: Boolean) {}
}
