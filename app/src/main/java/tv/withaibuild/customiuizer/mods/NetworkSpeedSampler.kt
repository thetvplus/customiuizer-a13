package tv.withaibuild.customiuizer.mods

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import tv.withaibuild.customiuizer.mods.utils.RuntimeFatality
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import java.net.NetworkInterface

/** One worker per controller. The UI reads both directions from the same completed sample. */
internal class NetworkSpeedSampler {
    class Counters(
        val network: Long,
        val interfaces: Set<String>?,
        val tx: Long,
        val rx: Long,
        val nanos: Long
    )

    data class Rates(val tx: Long, val rx: Long)

    private var previous: Counters? = null
    @Volatile var rates = IDLE
        private set

    fun update(counters: Counters?) {
        val last = previous
        val now = counters?.takeIf { it.tx >= 0 && it.rx >= 0 }
        previous = now
        if (now == null || last == null || now.network != last.network || now.interfaces != last.interfaces) {
            rates = IDLE
            return
        }
        val elapsed = now.nanos - last.nanos
        if (elapsed <= 0L) {
            rates = IDLE
            return
        }
        val seconds = elapsed / 1_000_000_000.0
        rates = Rates(Math.round((now.tx - last.tx).coerceAtLeast(0L) / seconds),
            Math.round((now.rx - last.rx).coerceAtLeast(0L) / seconds))
    }

    // Use the same physical interfaces as before. A ROM without per-interface counters falls
    // back to device totals. Never subtract readings from two different sets of interfaces.
    class Reader {
        private val txBytes = XposedHelpers.findMethodExactIfExists(TrafficStats::class.java, "getTxBytes", String::class.java)
        private val rxBytes = XposedHelpers.findMethodExactIfExists(TrafficStats::class.java, "getRxBytes", String::class.java)

        fun read(context: Context): Counters? {
            val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return null
            val active = connectivity.activeNetwork ?: return null
            val caps = connectivity.getNetworkCapabilities(active) ?: return null
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return null
            val network = active.networkHandle
            if (txBytes != null && rxBytes != null) {
                try {
                    val names = HashSet<String>()
                    var tx = 0L
                    var rx = 0L
                    val interfaces = NetworkInterface.getNetworkInterfaces()
                    while (interfaces != null && interfaces.hasMoreElements()) {
                        val iface = interfaces.nextElement()
                        if (!iface.isUp || iface.isVirtual || iface.isLoopback || iface.isPointToPoint) continue
                        val name = iface.name
                        if (name.isNullOrEmpty()) continue
                        val sent = txBytes.invoke(null, name) as? Long ?: continue
                        val received = rxBytes.invoke(null, name) as? Long ?: continue
                        if (sent < 0 || received < 0 || !names.add(name)) continue
                        tx += sent
                        rx += received
                    }
                    if (names.isNotEmpty()) return Counters(network, names, tx, rx, System.nanoTime())
                } catch (failure: Throwable) {
                    RuntimeFatality.throwIfFatal(failure)
                }
            }
            return Counters(network, null, TrafficStats.getTotalTxBytes(), TrafficStats.getTotalRxBytes(), System.nanoTime())
        }
    }

    companion object {
        private val IDLE = Rates(0L, 0L)
    }
}
