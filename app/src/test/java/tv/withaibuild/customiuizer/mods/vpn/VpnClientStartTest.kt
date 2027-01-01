package tv.withaibuild.customiuizer.mods.vpn

import android.app.AppOpsManager
import android.app.Application
import android.content.ComponentName
import android.content.IntentFilter
import android.net.VpnService
import android.os.Bundle
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.withaibuild.customiuizer.mods.vpn.VpnAutoSwitchPolicy.Snapshot

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class VpnClientStartTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val pm get() = shadowOf(app.packageManager)
    private val pkg = "vpn.client"
    private val activity = ComponentName(pkg, "$pkg.StartActivity")
    private val service = ComponentName(pkg, "$pkg.TunService")

    private fun authorize(mode: Int) {
        val uid = app.packageManager.getApplicationInfo(pkg, 0).uid
        shadowOf(app.getSystemService(AppOpsManager::class.java)).setMode("android:activate_vpn", uid, pkg, mode)
    }

    @Before fun registerClient() {
        pm.addOrUpdateActivity(pm.addActivityIfNotPresent(activity).apply { exported = true })
        pm.addIntentFilterForActivity(activity, IntentFilter("$pkg.action.START_CLASH").apply {
            addCategory("android.intent.category.DEFAULT")
        })
        authorize(AppOpsManager.MODE_ALLOWED)
    }

    private fun registerService(name: ComponentName = service, supported: Boolean = true) {
        pm.addOrUpdateService(pm.addServiceIfNotPresent(name).apply {
            permission = "android.permission.BIND_VPN_SERVICE"
            exported = false
            if (!supported) metaData = Bundle().apply { putBoolean(VpnService.SERVICE_META_DATA_SUPPORTS_ALWAYS_ON, false) }
        })
        pm.addIntentFilterForService(name, IntentFilter(VpnService.SERVICE_INTERFACE))
    }

    @Test fun clashShortcutNeverTakesFocusWhenTheBackgroundServiceIsAvailable() {
        registerService()
        assertTrue(startVpnClient(app, pkg) { Snapshot(true) })
        assertNull(shadowOf(app).nextStartedActivity)
        val started = shadowOf(app).nextStartedService
        assertEquals(service, started.getComponent())
        assertEquals(VpnService.SERVICE_INTERFACE, started.action)
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test fun noFallbackToActivityWithoutAnUnambiguousSupportedService() {
        assertFalse(startVpnClient(app, pkg) { Snapshot(true) })
        registerService(supported = false)
        assertFalse(startVpnClient(app, pkg) { Snapshot(true) })
        registerService(ComponentName(pkg, "$pkg.SecondService"))
        assertFalse(startVpnClient(app, pkg) { Snapshot(true) })
        assertNull(shadowOf(app).nextStartedActivity)
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test fun existingAuthorizationAndAFreshIdleSnapshotAreRequired() {
        registerService()
        assertFalse(startVpnClient(app, pkg) { Snapshot(false) })
        assertFalse(startVpnClient(app, pkg) { Snapshot(true, protected = true) })
        authorize(AppOpsManager.MODE_IGNORED)
        assertFalse(startVpnClient(app, pkg) { Snapshot(true) })
        assertNull(shadowOf(app).nextStartedActivity)
        assertNull(shadowOf(app).nextStartedService)
    }
}
