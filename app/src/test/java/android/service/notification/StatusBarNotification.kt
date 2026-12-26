package android.service.notification

import android.app.Notification
import android.os.UserHandle

open class StatusBarNotification {
    var notification: Notification? = null
    var user = UserHandle.SYSTEM
    var opPkg: String? = null
    var mAppUid = 0
    var mId = 0
    var mTag: String? = null

    open fun getPackageName(): String? = opPkg
    open fun getAppUid(): Int = mAppUid
    open fun getId(): Int = mId
    open fun getTag(): String? = mTag
}
