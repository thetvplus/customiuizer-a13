package com.android.server.wm

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Rect

class MiuiFreeFormActivityStack(private val pkg: String) {
    class WindowTask {
        val bounds = Rect(20, 30, 220, 340)
        var floating = true
        fun getRequestedOverrideBounds() = bounds
        fun inFreeformWindowingMode() = floating
    }
    @JvmField val mTask = WindowTask()
    var scale = 0.75f
    fun getStackPackageName() = pkg
    fun getFreeFormScale() = scale
}

class MiuiFreeFormGesturePointerEventListener {
    fun startFullScreenFromFreeFormAnimation(stack: MiuiFreeFormActivityStack) {}
    fun startFullScreenFromFreeFormAnimation(stack: MiuiFreeFormActivityStack, reason: String) {}
    fun startFullScreenFromSmallAnimation(stack: MiuiFreeFormActivityStack) {}
}

class MiuiFreeFormWindowMotionHelper {
    fun startGestureAnimation(action: Int, stack: MiuiFreeFormActivityStack) {}
}

class MiuiFreeFormWindowController {
    fun startContentAnimation(type: Int, pkg: String, action: Int, stack: MiuiFreeFormActivityStack) {}
}

class MiuiFreeFormGestureController(context: Context) {
    class Service(@JvmField val mContext: Context)
    @JvmField val mService = Service(context)
    inner class FreeFormReceiver {
        fun onReceive(context: Context, intent: Intent) {}
    }

    fun notifyFullScreenWindowModeStart(action: Int, stack: MiuiFreeFormActivityStack) =
        notifyFullScreenWindowModeStart(action, stack, false)

    fun notifyFullScreenWindowModeStart(action: Int, stack: MiuiFreeFormActivityStack, fromSplit: Boolean) {}
}

// The catalog also requires these method names before installing the gesture hook.
object ActivityStarterInjector {
    @JvmStatic fun modifyLaunchActivityOptionIfNeed(service: ActivityTaskManagerService, root: Any,
        pkg: String, options: ActivityOptions?, caller: Any?, intent: Intent, user: Int, info: Any, record: Any?) = options
}

class ActivityTaskSupervisor {
    fun startActivityFromRecents(pid: Int, uid: Int, task: Int, options: Any?) = 0
}
