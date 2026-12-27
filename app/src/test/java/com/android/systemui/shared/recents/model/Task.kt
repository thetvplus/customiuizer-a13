package com.android.systemui.shared.recents.model

class Task {
    class TaskKey { @JvmField var isWorldCirculate = false }
    @JvmField val key = TaskKey()
    var grouped = false
    fun hasMultipleTasks() = grouped
    fun isSupportSplit() = false
}
