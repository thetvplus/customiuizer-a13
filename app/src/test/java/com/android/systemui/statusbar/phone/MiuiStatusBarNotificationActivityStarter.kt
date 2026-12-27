package com.android.systemui.statusbar.phone

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import com.android.systemui.statusbar.policy.KeyguardStateControllerImpl

class MiuiStatusBarNotificationActivityStarter(val mContext: Context) {
    val mKeyguardStateController = KeyguardStateControllerImpl()
    var mIsCollapsingToShowActivityOverLockscreen = false
    val mLockscreenUserManager = Users()

    class Users {
        var currentUserId = 0
    }

    fun startNotificationIntent(
        pending: PendingIntent,
        fillIn: Intent?,
        entry: NotificationEntry,
        row: ExpandableNotificationRow,
        animate: Boolean,
        isActivityIntent: Boolean,
        headsUp: Boolean,
    ) {}

    fun startNotificationIntent(pending: PendingIntent, fillIn: Intent?, row: ExpandableNotificationRow, animate: Boolean) {}
}
