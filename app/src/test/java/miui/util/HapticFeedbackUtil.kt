package miui.util

import android.content.Context

@Suppress("UNUSED_PARAMETER")
class HapticFeedbackUtil(context: Context, linearMotor: Boolean) {
    fun performHapticFeedback(type: Int, ignoreOff: Boolean): Boolean = events.add(type to ignoreOff)

    companion object {
        val events = mutableListOf<Pair<Int, Boolean>>()
    }
}
