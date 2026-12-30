package com.android.systemui.keyguard

import android.content.Context

class KeyguardViewMediator {
    @JvmField var mContext: Context? = null
    fun setupLocked() {}
    fun isShowing() = false
}
