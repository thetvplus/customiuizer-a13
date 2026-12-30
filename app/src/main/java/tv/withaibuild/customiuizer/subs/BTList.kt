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
    private val adapter: BluetoothAdapter?
        get() = requireContext().getSystemService(BluetoothManager::class.java)?.adapter

    private fun canReadDevices() =
        requireContext().checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private val devicesReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!receiverRegistered) return
            if (intent.action == GlobalActions.EVENT_PREFIX + "CACHEDDEVICESUPDATE") {
                stopWaiting()
                refreshRows(intent)
            } else {
                fetchCachedDevices()
            }
        }
    }

    private fun fetchCachedDevices(showDisabled: Boolean = false) {
        if (!refreshRows()) {
            if (showDisabled && bluetoothGranted) {
                Toast.makeText(requireContext(), R.string.request_bt, Toast.LENGTH_SHORT).show()
            }
            return
        }
        if (!receiverRegistered || loading) return
        val now = SystemClock.elapsedRealtime()
        if (lastRequest?.let { now - it in 0 until 10_000L } == true) return
        lastRequest = now
        val intent = Intent(GlobalActions.ACTION_PREFIX + "FetchCachedDevices").setPackage("com.android.systemui")
        try {
            requireContext().sendBroadcast(intent)
            loading = true
            handler.postDelayed(timeout, 12_000L)
        } catch (_: SecurityException) {
            refreshRows()
        }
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
        stopWaiting()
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
        fetchCachedDevices(showDisabled = true)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View = settingsView {
        SettingsNetworkList(getString(R.string.bt_fetch_devices_title),
            getString(R.string.bt_fetch_devices_summ), { fetchCachedDevices(showDisabled = true) },
            getString(R.string.bt_category1), getString(R.string.bt_category2), rows, loading, ::toggleNetwork,
            permissionHint = if (bluetoothGranted) null else getString(R.string.permission_bluetooth))
    }

    @SuppressLint("MissingPermission") // Recheck before reading either the adapter or a returned device.
    private fun refreshRows(response: Intent? = null): Boolean {
        bluetoothGranted = canReadDevices()
        val current = if (!bluetoothGranted) null else try {
            adapter?.takeIf { it.isEnabled }?.let { active ->
                if (response != null) {
                    btList = response.getParcelableArrayListExtra("device_list", BluetoothDevice::class.java)
                        .orEmpty().map { it.address to it.name.orEmpty() }
                }
                active.bondedDevices?.mapTo(HashSet()) { it.address.lowercase() }.orEmpty()
            }
        } catch (_: SecurityException) {
            null
        }
        if (current == null) {
            btList = emptyList()
            lastRequest = null
            stopWaiting()
        }
        val saved = AppHelper.getStringSetOfAppPrefs(key, emptySet()).orEmpty()
        rows = networkSelectionRows(saved, btList, { it.first }, { it.second }, current.orEmpty()::contains)
        return current != null
    }

    companion object {
        private var lastRequest: Long? = null
        // Reuse only address/name values during cross-page cooldown.
        private var btList = emptyList<Pair<String, String>>()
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
}
