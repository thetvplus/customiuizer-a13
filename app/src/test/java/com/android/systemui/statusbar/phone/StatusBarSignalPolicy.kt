package com.android.systemui.statusbar.phone

class StatusBarSignalPolicy {
    class WifiIconState(@JvmField var wifiStandard: Int, @JvmField var showWifiStandard: Boolean) {
        fun copy(): WifiIconState = WifiIconState(wifiStandard, showWifiStandard)
    }
}
