package com.android.systemui.qs.tileimpl

import android.content.Context
import android.view.View
import com.android.systemui.plugins.qs.QSTile

open class QSTileImpl {
    @JvmField
    var mContext: Context? = null

    @JvmField val mState = QSTile.BooleanState()
    var refreshes = 0
    fun refreshState() { refreshes++ }
    open fun click(view: View?) {}

    @Suppress("UNUSED_PARAMETER")
    open fun handleClick(v: View?) {
        // Stub for testing
    }

    @Suppress("UNUSED_PARAMETER")
    open fun handleSecondaryClick(v: View?) {
        // Stub for testing
    }
}
