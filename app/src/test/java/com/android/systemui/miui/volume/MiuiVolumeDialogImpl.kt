package com.android.systemui.miui.volume

import android.content.Context
import android.view.Window
import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
import android.view.accessibility.AccessibilityManager

object Util {
    @JvmField var sIsNotificationSingle = false
    @JvmStatic fun isNotificationSingle(context: Context, user: Int) = false
}

class MiuiVolumeDialogImpl(@JvmField var mAccessibilityMgr: AccessibilityManager? = AccessibilityManager()) {
    val streams = mutableListOf<Int>()
    private fun addColumn(stream: Int, on: Int, off: Int, important: Boolean) =
        addColumn(stream, on, off, important, false)

    private fun addColumn(stream: Int, on: Int, off: Int, important: Boolean, dynamic: Boolean) {
        streams.add(stream)
    }

    @JvmField var mHovering = false
    @JvmField var mIsSafetyShowing = false
    @JvmField var mExpanded = false
    @JvmField var mWindow: Window? = null
    @JvmField var mShowing = false
    var lastBlur = -1f
    var animations = 0
    var updates = 0

    private fun updateDialogWindowH(collapsing: Boolean) {
        updates++
        val window = mWindow ?: return
        if (mExpanded) {
            window.clearFlags(FLAG_NOT_FOCUSABLE)
            lastBlur = 1f
        } else {
            window.addFlags(FLAG_NOT_FOCUSABLE)
        }
        window.setDimAmount(if (mExpanded && !collapsing) .6f else .2f)
    }

    private fun showVolumeDialogH(reason: Int) {
        mShowing = true
    }

    private fun startBlurAnim(from: Float, to: Float, duration: Int) {
        animations++
        lastBlur = to
    }

    var nativeCalls = 0
        private set

    private fun computeTimeoutH(): Int {
        nativeCalls++
        val base = when {
            mHovering -> 16000
            mIsSafetyShowing || mExpanded -> 5000
            else -> 2000
        }
        val flags = if (!mHovering && mIsSafetyShowing) 6 else 4
        return mAccessibilityMgr?.getRecommendedTimeoutMillis(base, flags) ?: base
    }
}
