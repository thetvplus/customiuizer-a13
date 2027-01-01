package tv.withaibuild.customiuizer.mods.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.GlobalActions
import tv.withaibuild.customiuizer.utils.VpnAutoSwitchSettings

/** Android 13 enforces the signature permission at delivery. No credentials or network names cross IPC. */
internal object VpnAutoSwitchBridge {
    fun install(context: Context, handler: Handler, backend: VpnAutoSwitchAccess, hooks: VpnAutoSwitchHooks) {
        // Sender identity sharing was added after Android 13. Require both the signed
        // registration and the framework's sending user on the server side.
        val sendingUser = XposedHelpers.findMethodExactIfExists(BroadcastReceiver::class.java, "getSendingUserId") ?: return
        ModuleHelper.registerModuleReceiver(context, "vpnAutoOptions", object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = ModuleHelper.guarded("VPN.query") {
                if (!isOrderedBroadcast || intent.action != VpnAutoSwitchSettings.OPTIONS ||
                    sendingUser.invoke(this) != 0) return@guarded
                val pending = goAsync()
                val queued = handler.post {
                    var deferred = false
                    try {
                        ModuleHelper.guarded {
                            val enabled = MainModule.mPrefs.getBoolean(VpnAutoSwitchSettings.PREFIX + "enabled")
                            val includeProfiles = enabled && intent.getBooleanExtra("profiles", false)
                            val profiles = if (includeProfiles) ModuleHelper.guarded(null) { backend.profiles() } else emptyList()
                            val extras = Bundle().apply {
                                if (includeProfiles && profiles != null) {
                                    putStringArrayList("keys", profiles.mapTo(ArrayList()) { it.first })
                                    putStringArrayList("names", profiles.mapTo(ArrayList()) { it.second })
                                }
                            }
                            fun setResult() {
                                val rules = VpnAutoSwitchSettings.Options.read(MainModule.mPrefs)
                                extras.putString("status", when {
                                    !rules.enabled -> "DISABLED"
                                    profiles == null -> "UNAVAILABLE"
                                    !rules.configured -> "CONFIGURE"
                                    else -> hooks.status
                                })
                                pending.setResultExtras(extras)
                                pending.setResultCode(-1)
                            }
                            deferred = hooks.refreshNetwork {
                                ModuleHelper.guarded {
                                    try { setResult() } finally { pending.finish() }
                                }
                            }
                            if (!deferred) setResult()
                        }
                    } finally { if (!deferred) pending.finish() }
                }
                if (!queued) pending.finish()
            }
        }, IntentFilter(VpnAutoSwitchSettings.OPTIONS), Context.RECEIVER_EXPORTED, GlobalActions.MODULE_PERMISSION)
    }
}
