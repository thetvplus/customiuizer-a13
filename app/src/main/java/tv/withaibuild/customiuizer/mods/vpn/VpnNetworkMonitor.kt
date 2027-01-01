package tv.withaibuild.customiuizer.mods.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.os.Handler
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.vpn.VpnAutoSwitchPolicy.NetworkDecision
import tv.withaibuild.customiuizer.utils.VpnAutoSwitchSettings.NetworkRules
import tv.withaibuild.customiuizer.utils.WifiIdentity

private fun NetworkRules.result(selected: Boolean) =
    if (selected == onlySelected) NetworkDecision.ALLOW else NetworkDecision.EXCLUDE

internal fun NetworkRules.fixedDecision(): NetworkDecision? = if (hasSelection) null else result(false)

/** One passive, handler-owned request for the best Internet route below the VPN. */
internal class VpnNetworkMonitor(context: Context, private val handler: Handler, private val changed: (NetworkDecision) -> Unit) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val request = NetworkRequest.Builder()
        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        .build()
    private var callback: Watch? = null
    private var initialReply: Runnable? = null
    private val replyTimeout = Runnable { ModuleHelper.guarded { releaseReply() } }

    // Bound an ordered settings query even when there is no usable route.
    fun awaitInitialIdentity(reply: Runnable): Boolean {
        val watch = callback ?: return false
        if (!watch.awaitingIdentity) return false
        releaseReply()
        if (!handler.postDelayed(replyTimeout, 1_000)) return false
        initialReply = reply
        return true
    }

    private fun releaseReply() {
        val reply = initialReply ?: return
        initialReply = null
        handler.removeCallbacks(replyTimeout)
        // The change callback queues reconciliation on this handler before the status is read.
        if (!handler.post(reply)) reply.run()
    }

    // Only a named rule requests identity. An ordinary Wi-Fi or cellular rule uses
    // transport flags, even when Location is off. Never export a route's identity.
    fun retryRedactedWifi(): Boolean {
        if (callback?.waitingForWifiIdentity != true) return false
        close()
        return true
    }

    fun decision(rules: NetworkRules): NetworkDecision {
        rules.fixedDecision()?.let {
            close()
            return it
        }
        val current = callback
        if (current != null && current.rules.hasSelection && current.rules.needsIdentity == rules.needsIdentity)
            return current.applyRules(rules)
        // Do not start against a guessed default or a synchronous, location-redacted capabilities read.
        register(Watch(rules))
        return NetworkDecision.WAIT
    }

    fun watchHandoffs(): AutoCloseable {
        val watch = Watch(NetworkRules())
        register(watch)
        return AutoCloseable { if (callback === watch) close() }
    }

    private fun register(next: Watch) {
        close()
        callback = next
        try {
            connectivity.registerBestMatchingNetworkCallback(request, next, handler)
        } catch (failure: RuntimeException) {
            // A failed registration must not leave a dead watch that blocks a later retry.
            close()
            throw failure
        }
    }

    fun close() {
        val previous = callback ?: return
        callback = null
        releaseReply()
        ModuleHelper.guarded("VpnNetworkMonitor.unregister") { connectivity.unregisterNetworkCallback(previous) }
    }

    // VCN is optional. Resolve its hidden methods only on a carrier route.
    private val vcn by lazy(LazyThreadSafetyMode.NONE) { XposedHelpers.findClass("android.net.vcn.VcnTransportInfo", NetworkCapabilities::class.java.classLoader) }
    private val vcnWifi by lazy(LazyThreadSafetyMode.NONE) { vcn.getMethod("getWifiInfo") }
    private val vcnSubId by lazy(LazyThreadSafetyMode.NONE) { vcn.getMethod("getSubId") }

    private enum class Route { UNKNOWN, WIFI, MOBILE, WIFI_OR_MOBILE, OTHER }

    private inner class Watch(rules: NetworkRules) :
        ConnectivityManager.NetworkCallback(if (rules.needsIdentity) FLAG_INCLUDE_LOCATION_INFO else 0) {
        var rules = rules
            private set
        private var current: Network? = null
        private var route = Route.UNKNOWN
        private var identity: WifiIdentity? = null
        var awaitingIdentity = rules.needsIdentity
            private set
        private var decision = NetworkDecision.WAIT

        val waitingForWifiIdentity get() = rules.needsIdentity && route == Route.WIFI && decision == NetworkDecision.WAIT

        // Called from reconciliation. Recheck the last route without a second registration or signal.
        fun applyRules(updated: NetworkRules): NetworkDecision {
            if (rules != updated) {
                rules = updated
                decision = classify()
            }
            return decision
        }

        override fun onAvailable(network: Network) = ModuleHelper.guarded {
            if (callback !== this) return@guarded
            if (!rules.hasSelection) {
                // The first route establishes a baseline. A replacement need not send onLost first.
                if (current != null && current != network) changed(NetworkDecision.WAIT)
                current = network
                return@guarded
            }
            reset(network)
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = ModuleHelper.guarded {
            if (callback !== this || current != network || !rules.hasSelection) return@guarded
            awaitingIdentity = false
            identity = null
            route = ModuleHelper.guarded(Route.UNKNOWN) { readRoute(caps) }
            publish(classify())
            releaseReply()
        }

        override fun onLost(network: Network) = ModuleHelper.guarded {
            if (callback !== this || current != network) return@guarded
            if (!rules.hasSelection) {
                current = null
                changed(NetworkDecision.WAIT)
                return@guarded
            }
            awaitingIdentity = false
            reset(null)
            releaseReply()
        }

        private fun reset(network: Network?) {
            current = network
            route = Route.UNKNOWN
            identity = null
            publish(NetworkDecision.WAIT)
        }

        private fun publish(next: NetworkDecision) {
            if (decision == next) return
            decision = next
            changed(next)
        }

        private fun readRoute(caps: NetworkCapabilities): Route {
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return Route.UNKNOWN
            val mobile = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
            val transport = caps.transportInfo
            val info = if (mobile && transport?.javaClass?.name == "android.net.vcn.VcnTransportInfo") {
                // Android labels carrier VCN as cellular even when its underlying network is Wi-Fi.
                val wifi = vcnWifi.invoke(transport) as? WifiInfo
                if (wifi == null) {
                    return if ((vcnSubId.invoke(transport) as Int) >= 0) Route.MOBILE else Route.WIFI_OR_MOBILE
                }
                wifi
            } else {
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return if (mobile) Route.MOBILE else Route.OTHER
                if (mobile && transport !is WifiInfo) return Route.WIFI_OR_MOBILE
                transport as? WifiInfo
            }
            if (rules.needsIdentity && info != null) identity = WifiIdentity.from(info.ssid, info.bssid)
            return Route.WIFI
        }

        private fun classify(): NetworkDecision {
            when (route) {
                Route.UNKNOWN -> return NetworkDecision.WAIT
                Route.OTHER -> return rules.result(false)
                Route.MOBILE -> return rules.result(rules.mobile)
                Route.WIFI_OR_MOBILE -> return if (rules.mobile && rules.allWifi) rules.result(true) else NetworkDecision.WAIT
                Route.WIFI -> Unit
            }
            if (!rules.needsIdentity) return rules.result(rules.allWifi)
            val wifi = identity ?: return NetworkDecision.WAIT
            var result = rules.result(false)
            for (rule in rules.wifi) {
                if (rule.binary != wifi.binary || rule.ssid != wifi.ssid) continue
                if (rule.bssid == null || rule.bssid == wifi.bssid) return rules.result(true)
                if (wifi.bssid == null) result = NetworkDecision.WAIT
            }
            return result
        }
    }
}
