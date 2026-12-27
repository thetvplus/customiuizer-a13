package com.miui.home.launcher

import android.app.Activity
import android.os.Bundle

class LauncherState

class Launcher : Activity() {
    fun animateWallpaperZoom(inward: Boolean) {}
    var folder = false
    fun isFolderShowing() = folder
    @JvmField val mAllLoadedShortcut = linkedSetOf<ItemInfo>()
    override fun onCreate(savedInstanceState: Bundle?) = super.onCreate(savedInstanceState)

    fun updateStatusBarClock(value: Long) {}
}
