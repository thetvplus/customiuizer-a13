package com.miui.home.launcher

import android.app.Activity
import android.content.Intent
import com.miui.home.recents.QuickstepAppTransitionManagerImpl
import android.os.Bundle

class LauncherState

class Launcher : Activity() {
    fun animateWallpaperZoom(inward: Boolean) {}
    var folder = false
    fun isFolderShowing() = folder
    @JvmField val mAllLoadedShortcut = linkedSetOf<ItemInfo>()
    override fun onCreate(savedInstanceState: Bundle?) = super.onCreate(savedInstanceState)

    fun updateStatusBarClock(value: Long) {}

    fun launch(shortcut: ShortcutInfo, view: android.view.View) {}
    @JvmField val mAppTransitionManager = QuickstepAppTransitionManagerImpl()
    inner class PerformLaunchAction(@JvmField val mIntent: Intent?) {
        fun run() { this@Launcher.isFolderShowing() }
    }
}
