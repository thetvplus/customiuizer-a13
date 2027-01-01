package com.miui.home.recents.views

import android.app.ActivityOptions
import android.content.Context
import android.view.View
import android.widget.FrameLayout
import com.miui.home.launcher.Launcher

class TaskView(context: Context, val basePackageName: String) : FrameLayout(context) {
    private fun options() = ActivityOptions::class.java.getMethod("makeBasic").invoke(null) as ActivityOptions
    val remote = options()
    val local = options()
    val custom = options()

    fun getActivityOptions(launcher: Launcher?, animate: Boolean, useLauncher: Boolean): ActivityOptions = when {
        !animate -> custom
        useLauncher && launcher != null -> remote
        else -> getActivityLaunchOptions(this)
    }

    fun getActivityLaunchOptions(view: View) = local
}

class RecentsContainer(context: Context) : FrameLayout(context) {
    val dismissed = mutableListOf<String>()
    public override fun onAttachedToWindow() = super.onAttachedToWindow()
    public override fun onDetachedFromWindow() = super.onDetachedFromWindow()
    fun dismissRecentsToLaunchTargetTaskOrHome(packageName: String, animated: Boolean) {
        if (animated) dismissed.add(packageName)
    }
}
