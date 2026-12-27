package com.miui.launcher.utils

object MiuiSettingsUtils {
    @JvmStatic fun isSystemAnimationOpen(context: android.content.Context, fallback: Boolean): Boolean = fallback
    fun isSystemAnimationOpen(): Boolean = true
}
