package com.android.systemui.navigationbar

import android.os.IBinder

class NavigationBar {
    @JvmField var mDisplayId = 1
    @JvmField var mNavigationIconHints = 4
    @JvmField val mNavBarHelper = Helper()
    @JvmField val mEdgeBackGestureHandler = Gestures()
    val updates = mutableListOf<Int>()
    var modeChecks = 0
    var syncs = 0

    @Suppress("UNUSED_PARAMETER")
    fun setImeWindowStatus(display: Int, token: IBinder?, visibility: Int, disposition: Int, switcher: Boolean) {}

    fun setNavigationIconHints(value: Int) {
        updates.add(value)
        mNavigationIconHints = value
    }

    fun checkBarModes() { modeChecks++ }
    fun updateSystemUiStateFlags() { syncs++ }

    class Helper {
        fun isImeShown(visibility: Int) = visibility and 2 != 0
    }

    class Gestures {
        var enabled = true
        fun miuiEnableGesture() = enabled
    }
}
