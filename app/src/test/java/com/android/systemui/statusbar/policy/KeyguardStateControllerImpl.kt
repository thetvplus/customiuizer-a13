package com.android.systemui.statusbar.policy

class KeyguardStateControllerImpl {
    var isShowing = false
    fun notifyKeyguardState(showing: Boolean, occluded: Boolean) {}
}
