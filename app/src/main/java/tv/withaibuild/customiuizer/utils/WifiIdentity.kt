package tv.withaibuild.customiuizer.utils

import android.net.wifi.SupplicantState
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import java.util.Locale

internal data class WifiIdentity(val ssid: String, val bssid: String? = null, val binary: Boolean = false) {
    companion object {
        // WifiInfo.getSSID returns quoted UTF-8 or unquoted hex for the raw bytes.
        // Keep that distinction even for short names which are also valid text, e.g. "fffe".
        fun validHex(value: String) = value.length in 2..64 && value.length % 2 == 0 &&
            value.all { it in '0'..'9' || it in 'a'..'f' }

        private val mac = Regex("[0-9a-f]{2}(:[0-9a-f]{2}){5}")
        fun validBssid(value: String) = mac.matches(value) && value != "02:00:00:00:00:00" && value != "00:00:00:00:00:00"
        fun normalizedBssid(value: String?) = value?.lowercase(Locale.ROOT)?.takeIf(::validBssid)
        fun validSsid(value: String) = value.isNotEmpty() && value != "<unknown ssid>" &&
            value.length <= 32 && value.toByteArray().size <= 32

        fun from(ssid: String?, bssid: String?): WifiIdentity? {
            if (ssid == null) return null
            val address = normalizedBssid(bssid)
            if (validHex(ssid)) return WifiIdentity(ssid, address, binary = true)
            val name = ssid.removeSurrounding("\"")
            return if (validSsid(name)) WifiIdentity(name, address) else null
        }
    }
}

/** Only a completed connection can identify an access point. Never scan here. */
@Suppress("DEPRECATION")
private fun WifiManager.completedConnection(): WifiInfo? =
    connectionInfo?.takeIf { it.supplicantState == SupplicantState.COMPLETED }

internal fun WifiManager.connectedInfo(): WifiInfo? = try {
    if (isWifiEnabled) completedConnection() else null
} catch (_: SecurityException) { null }

// The trusted network picker also needs the radio state to decide whether it may scan.
internal fun WifiManager.connectedWifi(enabled: Boolean = isWifiEnabled): WifiIdentity? =
    if (!enabled) null else completedConnection()?.let { WifiIdentity.from(it.ssid, it.bssid) }
