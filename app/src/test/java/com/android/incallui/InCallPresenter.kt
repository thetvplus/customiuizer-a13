package com.android.incallui

import android.content.Context

class StatusBarNotifier {
    var cancelled = 0
    fun cancelInCall() { cancelled++ }
}

class InCallPresenter(@JvmField val mContext: Context) {
    enum class InCallState { INCOMING, INCALL }
    @JvmField val mStatusBarNotifier = StatusBarNotifier()
    var shown = 0

    fun showInCall(dialpad: Boolean, newOutgoing: Boolean) { shown++ }
    fun answerIncomingCall(context: Context, id: String, video: Int, showUi: Boolean) {
        if (showUi) showInCall(false, false)
    }
    fun startUi(state: InCallState): Boolean = true
}
