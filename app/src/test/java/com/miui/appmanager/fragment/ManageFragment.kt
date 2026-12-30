package com.miui.appmanager.fragment

import android.content.Context
import android.os.Bundle
import com.miui.appmanager.AppsManagerFragment

class ManageFragment(var host: Context?) : AppsManagerFragment() {
    override fun getContext(): Context? = host
    override fun onActivityCreated(savedInstanceState: Bundle?) {}
    fun onActivityCreated() {}
}
