package com.android.systemui.miui.volume

import android.animation.ObjectAnimator
import android.content.Context
import android.view.View
import android.view.Window
import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
import android.view.accessibility.AccessibilityManager
import android.widget.SeekBar
import com.android.systemui.plugins.VolumeDialogController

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
    var mDialogView: View? = null
    var mActiveStream = 3
    val mColumns = mutableListOf<VolumeColumn>()

    class VolumeColumn(val stream: Int, val slider: SeekBar, var ss: VolumeDialogController.StreamState?) {
        var tracking = false
        var anim: ObjectAnimator? = null
        var animTargetProgress = 0
    }

    inner class VolumeSeekBarChangeListener(val mColumn: VolumeColumn) {
        fun onProgressChanged(slider: SeekBar, progress: Int, fromUser: Boolean) = Unit
    }

    var mState: VolumeDialogController.State? = null

    private fun onStateChangedH(state: VolumeDialogController.State) {
        mState = state
        mActiveStream = state.activeStream
    }

    private fun dismissH(reason: Int) {
        mShowing = false
    }

    fun destroy() = Unit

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
