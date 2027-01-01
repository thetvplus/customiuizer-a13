package com.android.systemui.plugins

class DarkIconDispatcher {
    interface DarkReceiver
    val active = mutableListOf<DarkReceiver>()
    val removed = mutableListOf<DarkReceiver>()

    fun addDarkReceiver(view: DarkReceiver) { active += view }
    fun removeDarkReceiver(view: DarkReceiver) {
        removed += view
        active.remove(view)
    }
}
