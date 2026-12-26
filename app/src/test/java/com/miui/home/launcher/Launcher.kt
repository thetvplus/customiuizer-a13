package com.miui.home.launcher

import android.app.Activity
import android.os.Bundle

class Launcher : Activity() {
    @JvmField val mAllLoadedShortcut = linkedSetOf<ItemInfo>()
    override fun onCreate(savedInstanceState: Bundle?) = super.onCreate(savedInstanceState)

    fun updateStatusBarClock(value: Long) {}
}
