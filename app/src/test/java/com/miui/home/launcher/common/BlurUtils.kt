package com.miui.home.launcher.common

import android.animation.ValueAnimator
import android.view.Window
import com.miui.home.launcher.Launcher
import com.miui.home.launcher.LauncherState

object BlurUtils {
    @JvmStatic fun fastBlurWhenEnterRecents(host: Launcher, state: LauncherState, animate: Boolean) {}
    @JvmStatic fun fastBlurWhenGestureResetTaskView(host: Launcher, animate: Boolean) {}
    @JvmStatic fun fastBlurWhenUseCompleteRecentsBlur(host: Launcher, ratio: Float, animate: Boolean) {}
    @JvmStatic fun fastBlur(ratio: Float, window: Window, animate: Boolean): ValueAnimator? = null
    @JvmStatic fun fastBlur(ratio: Float, window: Window, animate: Boolean, duration: Long): ValueAnimator? = null
}
