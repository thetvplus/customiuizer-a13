package tv.withaibuild.customiuizer.subs

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.SubFragment
import tv.withaibuild.customiuizer.mods.GlobalActions
import tv.withaibuild.customiuizer.settings.NetworkSelectionRow
import tv.withaibuild.customiuizer.settings.SettingsNetworkList
import tv.withaibuild.customiuizer.settings.networkSelectionRows
import tv.withaibuild.customiuizer.settings.saveNetworkSelection
import tv.withaibuild.customiuizer.settings.settingsView
import tv.withaibuild.customiuizer.utils.AppHelper

class BTList : SubFragment() {

    private val key by lazy { requireNotNull(requireArguments().getString("key")) }
    private var rows by mutableStateOf<List<NetworkSelectionRow>>(emptyList())
    private var loading by mutableStateOf(false)
    private var bluetoothGranted by mutableStateOf(false)

    private val handler = Handler(Looper.getMainLooper())
    private var receiverRegistered = false
    private val timeout = Runnable { loading = false }
    private var reading: Job? = null
    private var pending: List<BluetoothDevice>? = null
    private var paired = emptyMap<String, Device>()

    private data class Device(val address: String, val name: String)

    @SuppressLint("MissingPermission")
    private fun enabledAdapter(): BluetoothAdapter? {
        bluetoothGranted = canReadDevices()
        if (!bluetoothGranted) return null
        return try {
            requireContext().getSystemService(BluetoothManager::class.java)?.adapter?.takeIf { it.isEnabled }
        } catch (_: SecurityException) {
            bluetoothGranted = canReadDevices()
            null
        }
    }

    private fun canReadDevices() =
        requireContext().checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private val devicesReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!receiverRegistered) return
            if (intent.action == GlobalActions.EVENT_PREFIX + "CACHEDDEVICESUPDATE") {
                stopWaiting()
                refreshDevices(intent.getParcelableArrayListExtra("device_list", BluetoothDevice::class.java).orEmpty())
            } else {
                refreshDevices()
            }
        }
    }

    @SuppressLint("MissingPermission") // Recheck on the main thread before reading and publishing.
    private fun refreshDevices(reply: List<BluetoothDevice>? = null, manual: Boolean = false) {
        val adapter = enabledAdapter()
        if (adapter == null) {
            clearDevices()
            if (manual && bluetoothGranted) {
                Toast.makeText(requireContext(), R.string.request_bt, Toast.LENGTH_SHORT).show()
            }
            return
        }

        if (reply != null) {
            pending = reply
        } else {
            val now = SystemClock.elapsedRealtime()
            val recentRequest = lastRequest?.let { now - it in 0 until 10_000L } == true
            if (!loading && !recentRequest) {
                cached = emptyMap()
                if (receiverRegistered) requestCache(now)
            } else if (manual && reading?.isActive == true) return
            if (manual) refreshRows()
        }
        // A bond broadcast can overtake the name lookups. Keep the pending reply until
        // its snapshot commits, and never wait for a reply before listing local bonds.
        val incoming = pending
        val previous = if (manual) emptyMap() else paired
        val recent = cached
        reading?.cancel()
        reading = viewLifecycleOwner.lifecycleScope.launch {
            val snapshot = withContext(deviceIo) {
                try {
                    val names = if (incoming == null) recent else buildMap {
                        for (device in incoming) {
                            ensureActive()
                            val address = device.address
                            val id = address.lowercase()
                            if (id !in this) put(id, Device(address, device.name.orEmpty()))
                        }
                    }
                    ensureActive()
                    val bonds = adapter.bondedDevices.orEmpty().associate { device ->
                        ensureActive()
                        val address = device.address
                        val id = address.lowercase()
                        id to (names[id] ?: previous[id] ?: Device(address, device.name.orEmpty()))
                    }
                    names to bonds
                } catch (_: SecurityException) {
                    null
                }
            }
            if (enabledAdapter() == null || snapshot == null) {
                clearDevices()
                return@launch
            }
            if (incoming != null) {
                cached = snapshot.first
                pending = null
            }
            paired = snapshot.second
            refreshRows()
        }
    }

    private fun requestCache(now: Long) {
        lastRequest = now
        val intent = Intent(GlobalActions.ACTION_PREFIX + "FetchCachedDevices").setPackage("com.android.systemui")
        loading = true
        handler.postDelayed(timeout, 12_000L)
        try {
            requireContext().sendBroadcast(intent)
        } catch (_: SecurityException) {
            stopWaiting()
        }
    }

    private fun cancelRead() {
        reading?.cancel()
        reading = null
        pending = null
        paired = emptyMap()
        stopWaiting()
    }

    private fun clearDevices() {
        cancelRead()
        cached = emptyMap()
        lastRequest = null
        refreshRows()
    }

    private fun stopWaiting() {
        handler.removeCallbacks(timeout)
        loading = false
    }

    override fun onPause() {
        if (receiverRegistered) {
            receiverRegistered = false
            requireContext().unregisterReceiver(devicesReceiver)
        }
        cancelRead()
        rows = emptyList()
        super.onPause()
    }

    private fun registerUpdates() {
        val context = requireContext()
        val updates = IntentFilter(GlobalActions.EVENT_PREFIX + "CACHEDDEVICESUPDATE")
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        try {
            context.registerReceiver(devicesReceiver, updates, GlobalActions.STATUS_BAR_PERMISSION, null, Context.RECEIVER_EXPORTED)
            receiverRegistered = true
            context.registerReceiver(devicesReceiver, filter, Context.RECEIVER_EXPORTED)
        } catch (_: SecurityException) {
            if (receiverRegistered) context.unregisterReceiver(devicesReceiver)
            receiverRegistered = false
        }
    }

    override fun onResume() {
        super.onResume()
        if (!receiverRegistered && canReadDevices()) registerUpdates()
        refreshDevices(manual = true)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View = settingsView {
        SettingsNetworkList(getString(R.string.bt_fetch_devices_title),
            getString(R.string.bt_fetch_devices_summ), { refreshDevices(manual = true) },
            getString(R.string.bt_category1), getString(R.string.bt_category2), rows, loading, ::toggleNetwork,
            permissionHint = if (bluetoothGranted) null else getString(R.string.permission_bluetooth))
    }

    private fun refreshRows() {
        val saved = AppHelper.getStringSetOfAppPrefs(key, emptySet()).orEmpty()
        rows = networkSelectionRows(saved, cached.values + paired.values, Device::address, Device::name, paired::containsKey)
    }

    companion object {
        // Binder calls already in progress cannot be cancelled. Serialize reads across rotations.
        private val deviceIo = Dispatchers.IO.limitedParallelism(1)
        private var lastRequest: Long? = null
        // Only address/name values are shared during the SystemUI request cooldown.
        private var cached = emptyMap<String, Device>()
    }

    private fun toggleNetwork(row: NetworkSelectionRow) {
        if (!isResumed) return
        if (!row.selected) {
            if (enabledAdapter() == null) return clearDevices()
            if (row !in rows) return
        } else if (!canReadDevices()) {
            bluetoothGranted = false
            clearDevices()
        }
        saveNetworkSelection(key, row)
        refreshRows()
    }
}
