package com.android.systemui

import com.android.systemui.statusbar.notification.policy.AppMiniWindowManager

object Dependency {
    private val mocks = mutableMapOf<Class<*>, Any?>()
    var throwOnGet: Throwable? = null

    @JvmStatic
    fun get(cls: Class<*>): Any? {
        throwOnGet?.let { throw it }
        if (cls == AppMiniWindowManager::class.java && cls !in mocks) return AppMiniWindowManager.getInstance()
        return mocks[cls]
    }

    @JvmStatic
    fun setMock(cls: Class<*>, instance: Any?) {
        mocks[cls] = instance
    }

    @JvmStatic
    fun clear() {
        mocks.clear()
        throwOnGet = null
    }
}
