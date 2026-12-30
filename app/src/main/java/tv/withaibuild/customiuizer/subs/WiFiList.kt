package tv.withaibuild.customiuizer.subs

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.SubFragment
import tv.withaibuild.customiuizer.settings.NetworkSelectionRow
import tv.withaibuild.customiuizer.settings.SettingsNetworkList
import tv.withaibuild.customiuizer.settings.networkSelectionRows
import tv.withaibuild.customiuizer.settings.openNetworkSettings
import tv.withaibuild.customiuizer.settings.saveNetworkSelection
import tv.withaibuild.customiuizer.settings.settingsView
import tv.withaibuild.customiuizer.utils.AppHelper
import tv.withaibuild.customiuizer.utils.WifiIdentity
import tv.withaibuild.customiuizer.utils.connectedWifi

class WiFiList : SubFragment() {

    private val key by lazy { requireNotNull(requireArguments().getString("key")) }
    private val wifiManager by lazy { requireContext().applicationContext.getSystemService(WifiManager::class.java) }
    private var rows by mutableStateOf<List<NetworkSelectionRow>>(emptyList())
    private var loading by mutableStateOf(false)
    private var locationGranted by mutableStateOf(false)
    private var wifiList: List<ScanResult> = emptyList()

    private val handler = Handler(Looper.getMainLooper())
    private var receiverRegistered = false
    private val scanTimeout = Runnable { loading = false }

    private val wifiReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!receiverRegistered) return
            when (intent.action) {
                WifiManager.SCAN_RESULTS_AVAILABLE_ACTION -> {
                    stopWaiting()
                    refreshRows(readResults = true)
                }
                WifiManager.NETWORK_STATE_CHANGED_ACTION -> refreshRows()
                WifiManager.WIFI_STATE_CHANGED_ACTION, LocationManager.MODE_CHANGED_ACTION -> {
                    if (refreshRows(readResults = true) && !hasRecentResults()) requestScan(false)
                }
            }
        }
    }

    private fun hasLocationAccess() =
        requireContext().checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun hasRecentResults(): Boolean {
        val newest = wifiList.maxOfOrNull { it.timestamp } ?: return false
        return SystemClock.elapsedRealtime() - newest / 1000 in 0L..30_000L
    }

    private fun stopWaiting() {
        handler.removeCallbacks(scanTimeout)
        loading = false
    }

    @SuppressLint("MissingPermission")
    private fun requestScan(manual: Boolean = true) {
        if (!receiverRegistered) {
            if (manual && isResumed) {
                refreshRows(readResults = true)
                Toast.makeText(requireContext(), R.string.wifi_scan_unavailable, Toast.LENGTH_SHORT).show()
            }
            return
        }
        // Automatic requests follow a successful refresh in this same callback.
        if (manual && !refreshRows()) {
            val hint = when {
                !locationGranted -> R.string.request_location
                wifiManager?.isWifiEnabled != true -> R.string.request_wifi
                else -> return // The current access point still refreshed with Location off.
            }
            Toast.makeText(requireContext(), hint, Toast.LENGTH_LONG).show()
            return
        }
        if (loading) return
        val now = SystemClock.elapsedRealtime()
        val interval = if (manual) 10_000L else 30_000L
        val previous = lastScanAttempt
        if (previous != null && now - previous in 0 until interval) return
        // Count rejected attempts too. The 12s UI timeout never schedules another scan.
        lastScanAttempt = now
        @Suppress("DEPRECATION")
        val accepted = try { wifiManager?.startScan() == true } catch (_: SecurityException) {
            refreshRows()
            false
        }
        loading = accepted
        if (accepted) handler.postDelayed(scanTimeout, 12_000L)
        else Toast.makeText(requireContext(), R.string.wifi_scan_unavailable, Toast.LENGTH_SHORT).show()
    }

    override fun onPause() {
        if (receiverRegistered) {
            receiverRegistered = false
            requireContext().unregisterReceiver(wifiReceiver)
        }
        stopWaiting()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (!receiverRegistered && hasLocationAccess()) {
            val filter = IntentFilter().apply {
                addAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
                addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
                addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
                addAction(LocationManager.MODE_CHANGED_ACTION)
            }
            receiverRegistered = try {
                requireContext().registerReceiver(wifiReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
                true
            } catch (_: SecurityException) {
                false
            }
        }
        if (refreshRows(readResults = true) && !hasRecentResults()) requestScan(false)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View = settingsView {
        SettingsNetworkList(getString(R.string.wifi_location_title), getString(R.string.wifi_location_summ),
            { requireContext().openNetworkSettings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
            getString(R.string.wifi_category1), getString(R.string.wifi_category2), rows, loading, ::toggleNetwork,
            refresh = { requestScan() }, permissionHint = if (locationGranted) null else getString(R.string.permission_wifi))
    }

    @SuppressLint("MissingPermission") // Scan results need precise location and the device location switch.
    private fun refreshRows(readResults: Boolean = false): Boolean {
        locationGranted = hasLocationAccess()
        val canScan = locationGranted && wifiManager?.isWifiEnabled == true &&
            requireContext().getSystemService(LocationManager::class.java)?.isLocationEnabled == true
        if (!canScan) {
            wifiList = emptyList()
            stopWaiting()
        } else if (readResults) {
            wifiList = try { wifiManager?.scanResults.orEmpty() } catch (_: SecurityException) { emptyList() }
        }

        // The platform may identify the connected AP even with the location switch off.
        val connected = if (locationGranted) wifiManager?.connectedWifi() else null
        val address = connected?.bssid
        val saved = AppHelper.getStringSetOfAppPrefs(key, emptySet()).orEmpty()
        val available = networkSelectionRows(saved, wifiList,
            { result -> result.BSSID?.takeIf { WifiIdentity.normalizedBssid(it) != null } },
            { it.wifiSsid?.toString().orEmpty().removeSurrounding("\"") }, { it == address })
        rows = if (address == null || available.any { it.current }) available
            else available + NetworkSelectionRow(address, connected.ssid, current = true)
        return canScan
    }

    private fun toggleNetwork(row: NetworkSelectionRow) {
        if (!isResumed) return
        if (!row.selected) {
            refreshRows()
            if (row !in rows) return
        }
        saveNetworkSelection(key, row)
        refreshRows()
    }

    companion object {
        private var lastScanAttempt: Long? = null
    }
}
