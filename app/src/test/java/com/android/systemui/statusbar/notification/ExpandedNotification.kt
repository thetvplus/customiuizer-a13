package com.android.systemui.statusbar.notification

import android.service.notification.StatusBarNotification

class ExpandedNotification(
    packageName: String = "com.example.app",
    uid: Int = 1012345,
    val hybrid: Boolean = false
) : StatusBarNotification() {
    private var shownAfterUnlock = false

    private val mPkgName = packageName
    override fun getPackageName() = mPkgName

    init {
        opPkg = packageName
        mAppUid = uid
    }

    fun hasShownAfterUnlock(): Boolean = shownAfterUnlock

    fun setHasShownAfterUnlock(shown: Boolean) {
        shownAfterUnlock = shown
    }
}
