package com.android.systemui.miui.volume

import android.content.Context
import android.view.View

open class TimerItem(@JvmField val mContext: Context) {
    @JvmField val mTimerTime = View(mContext).apply { layout(0, 0, 20, 10) }
    @JvmField var mDeterminedSegment = 4
    fun getTimePos(segment: Int): Float = -1f
}

class MiuiVolumeTimerDrawableHelper(@JvmField val mContext: Context) {
    @JvmField var mTimeSegmentTitle = arrayOf("native")
    fun initTimerString() {}
    fun updateDrawables() {}
}
