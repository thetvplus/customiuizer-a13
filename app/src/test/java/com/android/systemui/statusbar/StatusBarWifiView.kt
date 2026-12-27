package com.android.systemui.statusbar

import android.content.Context
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import com.android.systemui.statusbar.phone.StatusBarSignalPolicy.WifiIconState

class StatusBarWifiView(context: Context) {
    @JvmField val mWifiStandardView = TextView(context)
    @JvmField val mWifiActivityView = ImageView(context)
    var state: WifiIconState? = null

    // xaga only rebinds the number on a visibility change.
    fun applyWifiState(value: WifiIconState?) {
        if (value != null && state?.showWifiStandard != value.showWifiStandard) {
            mWifiStandardView.visibility = if (value.showWifiStandard) View.VISIBLE else View.GONE
            if (value.showWifiStandard) mWifiStandardView.text = value.wifiStandard.toString()
        }
        state = value?.copy()
    }
}
