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
import android.os.SystemClock
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

// Binder transactions outlive cancellation. Serialize service calls across pages and rotations.
internal val wifiIo = Dispatchers.IO.limitedParallelism(1)

class WiFiList : SubFragment() {

    private val key by lazy { requireNotNull(requireArguments().getString("key")) }
    private var rows by mutableStateOf<List<NetworkSelectionRow>>(emptyList())
    private var loading by mutableStateOf(false)
    private var locationGranted by mutableStateOf(false)
    private var connected: WifiIdentity? = null
    private var wifiList: List<ScanResult> = emptyList()
    private var receiverRegistered = false
    private var reading: Job? = null
    private var scanning: Job? = null
    private var pending = Update.CONNECTION
    private val additions = mutableSetOf<NetworkSelectionRow>()

    private enum class Update { CONNECTION, RESULTS, AUTOMATIC, MANUAL }

    private val wifiReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!receiverRegistered) return
            when (intent.action) {
                WifiManager.SCAN_RESULTS_AVAILABLE_ACTION -> {
                    // The result can arrive even before startScan returns to our worker.
                    stopWaiting()
                    refresh(Update.RESULTS)
                }
                WifiManager.NETWORK_STATE_CHANGED_ACTION -> refresh(Update.CONNECTION)
                WifiManager.WIFI_STATE_CHANGED_ACTION, LocationManager.MODE_CHANGED_ACTION -> {
                    val state = intent.getIntExtra(WifiManager.EXTRA_WIFI_STATE, WifiManager.WIFI_STATE_UNKNOWN)
                    val radioOff = state == WifiManager.WIFI_STATE_DISABLED || state == WifiManager.WIFI_STATE_DISABLING
                    if (!checkAccess()) return
                    if (radioOff || !context.canScan()) {
                        clearDevices()
                        refreshRows()
                    }
                    if (!radioOff) refresh(Update.AUTOMATIC)
                }
            }
        }
    }

    private fun Context.hasLocationAccess() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun Context.canScan() = hasLocationAccess() && try {
        getSystemService(LocationManager::class.java)?.isLocationEnabled == true
    } catch (_: RuntimeException) {
        false
    }

    private fun hasRecentResults(): Boolean {
        val newest = wifiList.maxOfOrNull { it.timestamp } ?: return false
        return SystemClock.elapsedRealtime() - newest / 1000 in 0L..30_000L
    }

    private fun stopWaiting() {
        scanning?.cancel()
        scanning = null
        loading = false
    }

    private fun clearDevices() {
        reading?.cancel()
        reading = null
        pending = Update.CONNECTION
        additions.clear()
        stopWaiting()
        wifiList = emptyList()
        connected = null
    }

    private fun checkAccess(manual: Boolean = false): Boolean {
        locationGranted = requireContext().hasLocationAccess()
        if (!locationGranted) {
            clearDevices()
            refreshRows()
            if (manual) Toast.makeText(requireContext(), R.string.request_location, Toast.LENGTH_LONG).show()
        }
        return locationGranted
    }

    private data class Networks(val enabled: Boolean, val current: WifiIdentity?, val results: List<ScanResult>?)

    @SuppressLint("MissingPermission")
    private fun refresh(update: Update) {
        if (!checkAccess(manual = update == Update.MANUAL)) return
        if (update == Update.MANUAL && pending == Update.MANUAL) return
        // A connection change must not discard a pending cache read or manual refresh.
        pending = when (update) {
            Update.CONNECTION -> pending
            Update.AUTOMATIC -> if (pending == Update.MANUAL) pending else update
            else -> update
        }
        val request = pending
        val ctx = requireContext().applicationContext
        val manager = ctx.getSystemService(WifiManager::class.java)
        val cached = wifiList
        reading?.cancel()
        reading = viewLifecycleOwner.lifecycleScope.launch {
            val networks = withContext(wifiIo) {
                if (manager == null || !ctx.hasLocationAccess()) return@withContext null
                // A connected AP may still be visible with Location off. Only scans need the switch.
                val enabled = try { manager.isWifiEnabled } catch (_: RuntimeException) { false }
                ensureActive()
                val current = try { manager.connectedWifi(enabled) } catch (_: RuntimeException) { null }
                ensureActive()
                val results = when {
                    !enabled || !ctx.canScan() -> null
                    request == Update.CONNECTION -> cached
                    else -> try { manager.scanResults.orEmpty() } catch (_: RuntimeException) { emptyList() }
                }
                ensureActive()
                Networks(enabled, current, results?.takeIf { ctx.canScan() })
            }
            pending = Update.CONNECTION
            val manual = request == Update.MANUAL
            if (!checkAccess(manual)) return@launch
            connected = networks?.current
            wifiList = networks?.results.orEmpty()
            refreshRows()
            if (additions.isNotEmpty()) {
                for (row in additions) if (row in rows) saveNetworkSelection(key, row)
                additions.clear()
                refreshRows()
            }
            if (networks?.results == null) {
                stopWaiting()
                if (manual && networks?.enabled != true)
                    Toast.makeText(ctx, R.string.request_wifi, Toast.LENGTH_LONG).show()
            } else if (manual || request == Update.AUTOMATIC && !hasRecentResults()) {
                requestScan(manager, manual)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestScan(manager: WifiManager, manual: Boolean) {
        val ctx = requireContext().applicationContext
        if (!receiverRegistered) {
            if (manual) Toast.makeText(ctx, R.string.wifi_scan_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        if (loading) return
        loading = true
        scanning = viewLifecycleOwner.lifecycleScope.launch {
            @Suppress("DEPRECATION")
            val accepted = withContext(wifiIo) {
                val now = SystemClock.elapsedRealtime()
                val interval = if (manual) 10_000L else 30_000L
                val previous = lastScanAttempt
                if (previous != null && now - previous in 0 until interval) return@withContext null
                if (!ctx.canScan()) return@withContext null
                ensureActive()
                // Count only actual attempts, including rejections. A queued job may have been cancelled.
                lastScanAttempt = now
                try { manager.startScan() } catch (_: RuntimeException) { false }
            }
            if (!checkAccess(manual)) return@launch
            if (accepted == true) {
                delay(12_000L)
                if (!checkAccess()) return@launch
            } else if (accepted == false) {
                Toast.makeText(ctx, R.string.wifi_scan_unavailable, Toast.LENGTH_SHORT).show()
            }
            loading = false
        }
    }

    override fun onPause() {
        if (receiverRegistered) {
            receiverRegistered = false
            requireContext().unregisterReceiver(wifiReceiver)
        }
        clearDevices()
        rows = emptyList()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (!checkAccess()) return
        refreshRows()
        if (!receiverRegistered) {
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
        refresh(Update.AUTOMATIC)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View = settingsView {
        SettingsNetworkList(getString(R.string.wifi_location_title), getString(R.string.wifi_location_summ),
            { requireContext().openNetworkSettings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
            getString(R.string.wifi_category1), getString(R.string.wifi_category2), rows, loading, ::toggleNetwork,
            refresh = { refresh(Update.MANUAL) }, permissionHint = if (locationGranted) null else getString(R.string.permission_wifi))
    }

    private fun refreshRows() {
        val current = connected
        val address = current?.bssid
        val saved = AppHelper.getStringSetOfAppPrefs(key, emptySet()).orEmpty()
        val available = networkSelectionRows(saved, wifiList,
            { result -> result.BSSID?.takeIf { WifiIdentity.normalizedBssid(it) != null } },
            { it.wifiSsid?.toString().orEmpty().removeSurrounding("\"") }, { it == address })
        rows = if (address == null || available.any { it.current }) available
            else available + NetworkSelectionRow(address, current.ssid, current = true)
    }

    private fun toggleNetwork(row: NetworkSelectionRow) {
        if (!isResumed) return
        if (row.selected) {
            saveNetworkSelection(key, row)
            if (checkAccess()) refreshRows()
        } else if (row in rows && checkAccess() && additions.add(row)) {
            // Recheck the active AP before adding. Removing a saved entry never needs the radio.
            if (reading?.isActive != true) refresh(Update.CONNECTION)
        }
    }

    companion object {
        private var lastScanAttempt: Long? = null
    }
}
