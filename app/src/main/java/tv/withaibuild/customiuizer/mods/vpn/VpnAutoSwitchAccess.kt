package tv.withaibuild.customiuizer.mods.vpn

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.net.NetworkInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.LinkProperties
import android.os.Binder
import android.util.SparseArray
import tv.withaibuild.customiuizer.mods.vpn.VpnAutoSwitchCoordinator.StopResult
import tv.withaibuild.customiuizer.mods.vpn.VpnAutoSwitchPolicy.Connection
import tv.withaibuild.customiuizer.utils.VpnAutoSwitchSettings as Settings
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import java.lang.reflect.Field

/** Resolved once per system_server loader; all calls happen on the native background handler. */
internal class VpnAutoSwitchAccess(val context: Context, private val manager: Any, loader: ClassLoader) : VpnAutoSwitchCoordinator.Backend {
    private val managerClass = XposedHelpers.findClass("com.android.server.VpnManagerService", loader)
    private val vpnClass = XposedHelpers.findClass("com.android.server.connectivity.Vpn", loader)
    private val vpns = field(managerClass, "mVpns")
    private val managerLockdown = field(managerClass, "mLockdownEnabled")
    private val owner = field(vpnClass, "mPackage")
    private val config = field(vpnClass, "mConfig")
    private val connection = field(vpnClass, "mConnection")
    private val runner = field(vpnClass, "mVpnRunner")
    private val alwaysOn = field(vpnClass, "mAlwaysOn")
    private val lockdown = field(vpnClass, "mLockdown")
    private val networkInfo = field(vpnClass, "mNetworkInfo")
    private val configUser = field(config.type, "user")
    // Clients and session checks do not depend on the ROM's system-profile store.
    private val profiles by lazy(LazyThreadSafetyMode.NONE) { Profiles(loader, managerClass) }
    private val startLegacy by lazy(LazyThreadSafetyMode.NONE) {
        vpnClass.getDeclaredMethod("startLegacyVpn", profiles.profileClass, Network::class.java, LinkProperties::class.java)
    }
    private val prepare = vpnClass.getDeclaredMethod("prepare", String::class.java, String::class.java, Int::class.javaPrimitiveType)

    override fun snapshot(): VpnAutoSwitchPolicy.Snapshot = ModuleHelper.guarded(null) {
        withVpn(::snapshotOf)
    } ?: VpnAutoSwitchPolicy.Snapshot(false)

    @Suppress("DEPRECATION") // Android 13's Vpn.updateState publishes terminal IKEv2 failure here.
    private fun snapshotOf(vpn: Any): VpnAutoSwitchPolicy.Snapshot {
        val session = (runner.get(vpn) ?: connection.get(vpn))?.let { token ->
            val pkg = owner.get(vpn) as String
            val target = if (pkg == Settings.LEGACY) Settings.Target("system", config.get(vpn)?.let { configUser.get(it) as? String } ?: "")
                else Settings.Target("app", pkg)
            VpnAutoSwitchPolicy.Session(target, token)
        }
        val state = when ((networkInfo.get(vpn) as NetworkInfo).detailedState) {
            NetworkInfo.DetailedState.CONNECTED -> Connection.CONNECTED
            NetworkInfo.DetailedState.FAILED -> Connection.FAILED
            else -> Connection.CONNECTING
        }
        val protected = managerLockdown.getBoolean(manager) || alwaysOn.getBoolean(vpn) || lockdown.getBoolean(vpn)
        return VpnAutoSwitchPolicy.Snapshot(true, protected, session, state)
    }

    override fun stop(expected: VpnAutoSwitchPolicy.Session): StopResult = ModuleHelper.guarded(StopResult.UNAVAILABLE) { identity {
        withVpn { vpn ->
            val current = snapshotOf(vpn)
            if (current.protected || !expected.same(current.session)) return@withVpn StopResult.NO_LONGER_OWNED
            val owner = if (expected.target.kind == "system") Settings.LEGACY else expected.target.id
            if (prepare.invoke(vpn, owner, Settings.LEGACY, 1) == true) StopResult.STOPPED else StopResult.UNAVAILABLE
        } ?: StopResult.UNAVAILABLE
    } }

    override fun start(target: Settings.Target): VpnAutoSwitchPolicy.Snapshot? = ModuleHelper.guarded(null) { identity {
        if (!target.valid) return@identity null
        if (target.kind == "system") {
            // Store I/O and network Binder calls must finish before taking native VPN locks.
            val profile = profiles.load(manager, target.id) ?: return@identity null
            val start = startLegacy
            val connectivity = context.getSystemService(ConnectivityManager::class.java)
            val network = connectivity.activeNetwork ?: return@identity null
            val egress = connectivity.getLinkProperties(network) ?: return@identity null
            withVpn { vpn ->
                val state = snapshotOf(vpn)
                if (state.protected || state.session != null) return@withVpn null
                start.invoke(vpn, profile, null, egress)
                // The native runner is installed synchronously. Capture it before a manual reconnect can replace it.
                snapshotOf(vpn)
            }
        } else {
            val pm = context.packageManager
            val uid = pm.getApplicationInfo(target.id, 0).uid
            if (uid / 100000 != 0 || context.getSystemService(AppOpsManager::class.java)
                    .checkOpNoThrow("android:activate_vpn", uid, target.id) != AppOpsManager.MODE_ALLOWED) return@identity null
            val intent = Intent("${target.id}.action.START_CLASH").setPackage(target.id).addCategory(Intent.CATEGORY_DEFAULT)
            val activity = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
            if (activity != null && activity.exported && activity.enabled && activity.packageName == target.id) {
                intent.component = ComponentName(activity.packageName, activity.name)
                val latest = snapshot()
                if (!latest.known || latest.protected || latest.session != null) return@identity null
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or Intent.FLAG_ACTIVITY_NO_ANIMATION))
            } else {
                val services = pm.queryIntentServices(Intent(VpnService.SERVICE_INTERFACE).setPackage(target.id), PackageManager.GET_META_DATA)
                    .mapNotNull { it.serviceInfo }.filter { it.packageName == target.id && it.enabled && it.permission == "android.permission.BIND_VPN_SERVICE" }
                val service = services.singleOrNull() ?: return@identity null
                if (service.metaData?.getBoolean(VpnService.SERVICE_META_DATA_SUPPORTS_ALWAYS_ON, true) == false) return@identity null
                val latest = snapshot()
                if (!latest.known || latest.protected || latest.session != null) return@identity null
                context.startService(Intent(VpnService.SERVICE_INTERFACE).setComponent(ComponentName(target.id, service.name))) ?: return@identity null
            }
            snapshot()
        }
    } }

    /** Only profile identifiers and labels cross IPC. Credentials remain in the system store. */
    fun profiles(): List<Pair<String, String>>? = identity { profiles.list(manager) }

    private class Profiles(loader: ClassLoader, managerClass: Class<*>) {
        val profileClass = XposedHelpers.findClass("com.android.internal.net.VpnProfile", loader)
        private val store = field(managerClass, "mVpnProfileStore")
        private val get = store.type.getDeclaredMethod("get", String::class.java)
        private val decode = profileClass.getDeclaredMethod("decode", String::class.java, ByteArray::class.java)
        private val type = field(profileClass, "type")
        private val list = store.type.getDeclaredMethod("list", String::class.java)
        private val name = field(profileClass, "name")

        fun load(manager: Any, key: String): Any? {
            if (key.isBlank() || key.length > 256) return null
            val bytes = get.invoke(store.get(manager), "VPN_$key") as? ByteArray ?: return null
            val profile = decode.invoke(null, key, bytes) ?: return null
            // Android 13's supported system profiles are IKEv2. Do not revive retired protocols.
            return profile.takeIf { type.getInt(it) in 6..9 }
        }

        fun list(manager: Any): List<Pair<String, String>>? {
            val keys = list.invoke(store.get(manager), "VPN_") as? Array<*> ?: return null
            return keys.take(Settings.MAX_PROFILES).mapNotNull { raw ->
                val key = raw as? String ?: return@mapNotNull null
                val profile = load(manager, key) ?: return@mapNotNull null
                key to (name.get(profile) as String).take(120)
            }
        }
    }

    private fun <T> withVpn(block: (Any) -> T): T? {
        val array = vpns.get(manager) as SparseArray<*>
        return synchronized(array) {
            val vpn = array.get(0) ?: return@synchronized null
            synchronized(vpn) { block(vpn) }
        }
    }

    companion object {
        fun field(type: Class<*>, name: String): Field = type.getDeclaredField(name).apply { isAccessible = true }
        inline fun <T> identity(block: () -> T): T {
            val token = Binder.clearCallingIdentity()
            try { return block() } finally { Binder.restoreCallingIdentity(token) }
        }
    }
}
