package com.android.systemui.statusbar.connectivity

class MobileSignalController {
    fun getMobileTypeName(type: Int): String = if (type == 4) "4G+" else "5G"
}
