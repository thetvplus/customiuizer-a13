package com.miui.home.launcher

import android.content.ComponentName
import android.content.Context
import android.os.UserHandle
import android.view.ViewGroup
import android.widget.TextView

open class ItemIcon {
    @JvmField var mTitle: TextView? = null
    fun onFinishInflate() {}
}

open class ItemInfo {
    @JvmField var user: UserHandle = android.os.Process.myUserHandle()
    var app = true
    fun isApplicatoin() = app
}

class ShortcutInfo : ItemInfo() {
    @JvmField var mLabel = "Camera"
    var refreshes = 0
    fun getComponentName() = ComponentName("camera", "camera.Main")
    fun getTitle(context: Context?): CharSequence = if (context == null) "key" else mLabel
    fun updateBuddyIconView(launcher: Launcher) { refreshes++ }
}

class ShortcutIcon : ItemIcon() {
    companion object {
        @JvmStatic fun fromXml(host: Launcher, parent: ViewGroup, item: ShortcutInfo) = fromXml(1, host, parent, item)
        @JvmStatic fun fromXml(layout: Int, host: Launcher, parent: ViewGroup, item: ShortcutInfo) = ShortcutIcon()
        @JvmStatic fun createShortcutIcon(layout: Int, host: Launcher, parent: ViewGroup) = ShortcutIcon()
    }
}

object WallpaperUtils {
    @JvmStatic fun getIconTitleShadowColor() = 0x40223344
}
