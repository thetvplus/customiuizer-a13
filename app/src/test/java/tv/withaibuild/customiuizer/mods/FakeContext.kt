package tv.withaibuild.customiuizer.mods

import android.app.ActivityManager
import android.app.FakeKeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.FakeResources
import android.content.res.Resources
import android.os.Handler
import android.os.Looper

open class FakeContext : ContextWrapper(null) {

    var keyguardManager: FakeKeyguardManager? = FakeKeyguardManager()
    var fakeActivityManager: ActivityManager? = null
    val sentBroadcasts: MutableList<Intent> = mutableListOf()
    val registeredReceivers: MutableList<BroadcastReceiver> = mutableListOf()
    val unregisteredReceivers: MutableList<BroadcastReceiver> = mutableListOf()
    val startedActivities: MutableList<Intent> = mutableListOf()
    var fakePackageManager: PackageManager? = null
    var failRegisterReceiver: Boolean = false
    var failUnregisterReceiver: Boolean = false

    private val defaultLooper: Looper by lazy {
        val ctor = Looper::class.java.getDeclaredConstructor()
        ctor.isAccessible = true
        ctor.newInstance()
    }

    var mainLooperOverride: Looper? = null

    override fun getMainLooper(): Looper = mainLooperOverride ?: defaultLooper

    override fun getApplicationContext(): Context = this

    override fun getSystemService(name: String): Any? {
        if (Context.KEYGUARD_SERVICE == name) return keyguardManager
        if (Context.ACTIVITY_SERVICE == name) return fakeActivityManager
        return null
    }

    private val defaultResources by lazy { FakeResources() }
    override fun getResources(): Resources = defaultResources

    override fun getPackageManager(): PackageManager = fakePackageManager ?: super.getPackageManager()

    override fun startActivity(intent: Intent) {
        startedActivities.add(intent)
    }

    override fun sendBroadcast(intent: Intent) {
        sentBroadcasts.add(intent)
    }

    override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter): Intent? {
        if (failRegisterReceiver) throw RuntimeException("registerReceiver failed")
        if (receiver != null) registeredReceivers.add(receiver)
        return null
    }

    override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter, flags: Int): Intent? {
        if (failRegisterReceiver) throw RuntimeException("registerReceiver failed")
        if (receiver != null) registeredReceivers.add(receiver)
        return null
    }

    override fun registerReceiver(
        receiver: BroadcastReceiver?,
        filter: IntentFilter,
        broadcastPermission: String?,
        scheduler: Handler?
    ): Intent? {
        if (failRegisterReceiver) throw RuntimeException("registerReceiver failed")
        if (receiver != null) registeredReceivers.add(receiver)
        return null
    }

    override fun unregisterReceiver(receiver: BroadcastReceiver?) {
        if (failUnregisterReceiver) throw RuntimeException("unregisterReceiver failed")
        if (receiver != null) {
            registeredReceivers.remove(receiver)
            unregisteredReceivers.add(receiver)
        }
    }

    override fun createPackageContext(packageName: String, flags: Int): Context = this

    override fun createConfigurationContext(overrideConfiguration: Configuration): Context = this

    override fun createDeviceProtectedStorageContext(): Context = this
}
