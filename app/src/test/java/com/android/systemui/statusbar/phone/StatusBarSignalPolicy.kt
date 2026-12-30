package com.android.systemui.statusbar.phone

class StatusBarSignalPolicy {
    class MobileIconState {
        @JvmField var strengthId = 0
        @JvmField var subId = 0
        @JvmField var visible = true
        @JvmField var airplane = false
        @JvmField var roaming = false
        @JvmField var dataConnected = false
        @JvmField var activityIn = false
        @JvmField var activityOut = false
        @JvmField var showName = ""
        fun copy() = MobileIconState()
    }

    class WifiIconState(@JvmField var wifiStandard: Int, @JvmField var showWifiStandard: Boolean) {
        fun copy(): WifiIconState = WifiIconState(wifiStandard, showWifiStandard)
    }
}
