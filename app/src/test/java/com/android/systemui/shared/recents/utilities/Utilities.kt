package com.android.systemui.shared.recents.utilities

object Utilities {
    @JvmStatic
    fun calculateBackDispositionHints(hints: Int, disposition: Int, shown: Boolean, switcher: Boolean): Int {
        val back = if (shown && disposition != 3) 1 else 0
        return (hints and 3.inv()) or back or (if (switcher) 2 else 0)
    }
}
