package com.android.systemui.statusbar

import android.widget.ImageView
import com.android.systemui.statusbar.phone.StatusBarSignalPolicy.MobileIconState

class StatusBarMobileView {
    @JvmField var mMobile: ImageView? = null
    @JvmField var mSmallRoaming: ImageView? = null
    @JvmField var mSmallHd: ImageView? = null
    @JvmField var mLight = true
    @JvmField var mUseTint = false

    fun applyMobileState(state: MobileIconState?) {}
    fun initViewState(state: MobileIconState) {}
    fun updateState(state: MobileIconState) = true
    fun updateImageDrawable() {}
}
