package com.android.systemui.shared.recents.system

import com.android.systemui.shared.recents.model.GroupedRecentTaskInfoCompat

class ActivityManagerWrapper {
    fun needRemoveTask(group: GroupedRecentTaskInfoCompat?): Boolean = false
}
