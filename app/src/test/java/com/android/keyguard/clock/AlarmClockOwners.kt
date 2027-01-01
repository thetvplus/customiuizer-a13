package com.android.keyguard.clock

import android.content.Context
import android.widget.FrameLayout
import com.miui.clock.MiuiBaseClock
import com.miui.clock.MiuiCenterHorizontalClock
import com.miui.clock.MiuiDualClock
import com.miui.clock.MiuiLeftTopLargeClock

open class MiuiKeyguardSingleClock(@JvmField val mMiuiBaseClock: MiuiBaseClock) {
    open fun updateTime() = mMiuiBaseClock.updateTime()
}

class MiuiKeyguardCenterVerticalClock(context: Context) : MiuiKeyguardSingleClock(MiuiBaseClock(context)) {
    @JvmField val mMiuiCenterHorizontalClock = MiuiCenterHorizontalClock(context)
    override fun updateTime() {
        super.updateTime()
        mMiuiCenterHorizontalClock.updateTime()
    }
}

class MiuiKeyguardLeftTopLargeClock(context: Context) : MiuiKeyguardSingleClock(MiuiLeftTopLargeClock(context)) {
    @JvmField val mMiuiNoticationStateClock = MiuiBaseClock(context)
    override fun updateTime() {
        super.updateTime()
        mMiuiNoticationStateClock.updateTime()
    }
}

class MiuiKeyguardDualClock(context: Context) {
    @JvmField val mMiuiDualClock = MiuiDualClock(context)
    fun updateTime() = mMiuiDualClock.updateTime()
}

class KeyguardClockContainer(context: Context) : FrameLayout(context)
