package com.android.systemui.statusbar.views

import android.content.Context
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView

class MiuiBatteryMeterView(context: Context) : FrameLayout(context) {
    @JvmField var mBatteryPercentMarkView: TextView? = null
    @JvmField val mBatteryPercentView = TextView(context)
    @JvmField val mBatteryChargingView = ImageView(context)
    fun updateChargeAndText() {}
}
