package com.android.systemui.plugins.qs

interface QSTile {
    open class State {
        @JvmField var state = 1
        @JvmField var label: CharSequence? = null
        @JvmField var contentDescription: CharSequence? = null
        @JvmField var expandedAccessibilityClassName: String? = null
        @JvmField var icon: Any? = null
    }

    class BooleanState : State() {
        @JvmField var value = false
    }
}
