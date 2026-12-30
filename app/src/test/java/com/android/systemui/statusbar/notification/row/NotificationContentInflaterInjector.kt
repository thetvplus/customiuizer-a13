package com.android.systemui.statusbar.notification.row

import android.app.Notification
import android.content.Context
import android.widget.RemoteViews

@Suppress("UNUSED_PARAMETER")
object NotificationContentInflaterInjector {
    class BuilderRemoteViews(pkg: String) : RemoteViews(pkg, android.R.layout.simple_list_item_2) {
        val colors = mutableListOf<Pair<Int, Int>>()
        override fun setTextColor(viewId: Int, color: Int) { colors.add(viewId to color) }
    }

    @JvmStatic fun createMiuiContentView(builder: Notification.Builder, compact: Boolean, host: Context): RemoteViews? = null
    @JvmStatic fun createMiuiContentView(builder: Notification.Builder, compact: Boolean, host: Context, app: Context): RemoteViews? = null
    @JvmStatic fun createMiuiExpandedView(builder: Notification.Builder, host: Context): RemoteViews? = null
    @JvmStatic fun createMiuiPublicView(builder: Notification.Builder, host: Context): RemoteViews? = null
}
