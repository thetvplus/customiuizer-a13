package com.miui.clock

import android.content.Context
import android.widget.FrameLayout
import android.widget.TextView

open class MiuiBaseClock(context: Context) : FrameLayout(context) {
    @JvmField val mCurrentDate = TextView(context)
    open fun updateTime() { mCurrentDate.text = "Date" }
}

class MiuiCenterHorizontalClock(context: Context) : MiuiBaseClock(context) {
    override fun updateTime() = super.updateTime()
}

class MiuiLeftTopClock(context: Context) : MiuiBaseClock(context) {
    override fun updateTime() = super.updateTime()
}

class MiuiVerticalClock(context: Context) : MiuiBaseClock(context) {
    override fun updateTime() = super.updateTime()
}

class MiuiLeftTopLargeClock(context: Context) : MiuiBaseClock(context) {
    @JvmField val mCurrentDateLarge = TextView(context)
    override fun updateTime() {
        super.updateTime()
        mCurrentDateLarge.text = mCurrentDate.text
    }
}

class MiuiDualClock(context: Context) : FrameLayout(context) {
    @JvmField val mLocalDate = TextView(context)
    @JvmField val mResidentDate = TextView(context)
    fun updateTime() {
        mLocalDate.text = "Local"
        mResidentDate.text = "Resident"
    }
}
