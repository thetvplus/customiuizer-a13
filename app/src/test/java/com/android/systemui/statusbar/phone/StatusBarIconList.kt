package com.android.systemui.statusbar.phone

import android.view.ViewGroup

open class StatusBarIconList(val slots: Array<String>)

class StatusBarIconControllerImpl : StatusBarIconList(emptyArray()) {
    fun setIcon(slot: String, resource: Int, description: CharSequence?) {}
    fun setIconVisibility(slot: String, visible: Boolean) {}
    fun setMobileIcons(slot: String, items: List<*>) {}
    fun setSignalIcon(slot: String, state: StatusBarSignalPolicy.WifiIconState?) {}
    fun removeAllIconsForSlot(slot: String) {}
}

class MiuiDripLeftStatusBarIconControllerImpl : StatusBarIconList(emptyArray()) {
    @JvmField val mIconGroups = arrayListOf<StatusBarIconController.IconManager>()
    val calls = mutableListOf<List<Any?>>()
    var failure: Throwable? = null
    var refreshes = 0

    fun setIcon(slot: String, resource: Int, description: CharSequence?) {
        calls += listOf(slot, resource, description)
    }
    fun setIconVisibility(slot: String, visible: Boolean) { calls += listOf(slot, visible) }
    fun setMobileIcons(slot: String, items: List<*>) {
        calls += listOf(slot, items)
        failure?.let { throw it }
    }
    fun setSignalIcon(slot: String, state: StatusBarSignalPolicy.WifiIconState?) { calls += listOf(slot, state) }
    fun removeAllIconsForSlot(slot: String) { calls += listOf(slot) }
    fun refreshIconGroup(manager: StatusBarIconController.IconManager) {
        check(manager in mIconGroups)
        refreshes++
    }
}

class StatusBarIconController {
    open class IconManager(@JvmField val mGroup: ViewGroup) {
        @JvmField val mBlockList = arrayListOf<String>()
        @JvmField var mController: MiuiDripLeftStatusBarIconControllerImpl? = null
        var updates = 0

        fun setBlockList(slots: List<String>) {
            updates++
            mBlockList.clear()
            mBlockList.addAll(slots)
            mController?.refreshIconGroup(this)
        }
    }
}

class MiuiEndIconManager(group: ViewGroup) : StatusBarIconController.IconManager(group) {
    companion object {
        @JvmField val RIGHT_BLOCK_LIST = arrayListOf("network_speed", "zen", "volume", "alarm_clock", "nfc", "headset")
        @JvmField val SIMPLIFY_BLOCK_LIST = arrayListOf("nfc")
    }
}

object MiuiIconManagerUtils {
    @JvmField val RIGHT_BLOCK_LIST = arrayListOf("nfc", "headset", "alarm_clock")
}
