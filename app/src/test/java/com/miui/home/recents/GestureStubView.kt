package com.miui.home.recents

import android.view.MotionEvent

class GestureStubView {
    @JvmField var mGestureStubPos = 0
    @JvmField var mRotation = 0
    @JvmField var mScreenWidth = 1080
    @JvmField var mScreenHeight = 2400
    @JvmField var mGestureStubSize = 0
    @JvmField var mGestureStubDefaultSize = 0
    fun initScreenSizeAndDensity() {
        mGestureStubDefaultSize = 20
        mGestureStubSize = 24
    }
    fun getGestureStubWindowParam() = android.view.WindowManager.LayoutParams()
    fun onTouchEvent(event: MotionEvent): Boolean = false
}
