package com.android.systemui.statusbar.notification.row.wrapper

import android.content.Context
import android.view.View
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow

class NotificationViewWrapper(@JvmField val mView: View) {
    companion object {
        @JvmStatic fun wrap(context: Context, view: View, row: ExpandableNotificationRow) = NotificationViewWrapper(view)
        @JvmStatic fun wrap(view: View) = NotificationViewWrapper(view)
    }
}
