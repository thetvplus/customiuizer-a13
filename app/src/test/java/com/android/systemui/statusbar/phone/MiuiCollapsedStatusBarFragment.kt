package com.android.systemui.statusbar.phone

class MiuiCollapsedStatusBarFragment {
    @JvmField var mStatusBar: MiuiPhoneStatusBarView? = null
    fun initMiuiViewsOnViewCreated(view: android.view.View) {}
    fun showClock(visible: Boolean) {}
}
