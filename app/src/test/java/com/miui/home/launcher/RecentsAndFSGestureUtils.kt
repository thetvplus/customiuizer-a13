package com.miui.home.launcher

import android.content.Context
import com.android.systemui.shared.recents.model.Task

object RecentsAndFSGestureUtils {
    @JvmStatic fun canTaskEnterSmallWindow(context: Context?, task: Task, pkg: String, id: Int, user: Int) = false
    @JvmStatic fun canTaskEnterSmallWindow(context: Context?, pkg: String, id: Int, user: Int) = false
}
