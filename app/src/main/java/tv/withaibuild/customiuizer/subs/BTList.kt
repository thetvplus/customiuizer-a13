package tv.withaibuild.customiuizer.subs

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Pair
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import tv.withaibuild.customiuizer.settings.NetworkSelectionRow
import tv.withaibuild.customiuizer.settings.SettingsNetworkList
import tv.withaibuild.customiuizer.settings.networkSelectionRows
import tv.withaibuild.customiuizer.settings.settingsView
import android.widget.Toast
import android.bluetooth.BluetoothManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.SubFragment
import tv.withaibuild.customiuizer.mods.GlobalActions
import tv.withaibuild.customiuizer.utils.AppHelper

class BTList : SubFragment() {

    private lateinit var key: String
    private var rows by mutableStateOf<List<NetworkSelectionRow>>(emptyList())
    private var loading by mutableStateOf(false)
    private var addresses: MutableSet<String> = mutableSetOf()

    private val handler = Handler(Looper.getMainLooper())
    private var receiverRegistered = false
    private val timeout = Runnable { loading = false }
    private val adapter: BluetoothAdapter?
        get() = requireContext().getSystemService(BluetoothManager::class.java)?.adapter

    @SuppressLint("MissingPermission")
    private fun isBluetoothEnabled(): Boolean =
        requireContext().checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
            adapter?.isEnabled == true

    private val devicesReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context, intent: Intent) {
            if (!receiverRegistered) return
            if (intent.action != GlobalActions.EVENT_PREFIX + "CACHEDDEVICESUPDATE") {
                if (isBluetoothEnabled()) fetchCachedDevices() else {
                    btList.clear()
                    lastRequest = null
                    stopWaiting()
                }
                refreshRows()
                return
            }
            val deviceList = intent.getParcelableArrayListExtra("device_list", BluetoothDevice::class.java)
            btList.clear()
            if (isBluetoothEnabled()) deviceList?.forEach { btList.add(Pair(it.address, it.name.orEmpty())) }
            stopWaiting()
            refreshRows()
        }
    }

    override fun onViewCreated(view: android.view.View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        key = requireNotNull(requireArguments().getString("key"))
        addresses = AppHelper.getStringSetOfAppPrefs(key, emptySet()).orEmpty().toMutableSet()

        if (!isBluetoothEnabled()) {
            btList.clear()
            Toast.makeText(requireActivity(), R.string.request_bt, Toast.LENGTH_SHORT).show()
        }
        refreshRows()
    }

    @SuppressLint("MissingPermission")
    private fun fetchCachedDevices() {
        if (!receiverRegistered || loading || !isBluetoothEnabled()) return
        val now = SystemClock.elapsedRealtime()
        if (lastRequest?.let { now - it in 0 until 10_000L } == true) return
        lastRequest = now
        val intent = Intent(GlobalActions.ACTION_PREFIX + "FetchCachedDevices").setPackage("com.android.systemui")
        loading = true
        handler.postDelayed(timeout, 12_000L)
        requireContext().sendBroadcast(intent)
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

    override fun onResume() {
        super.onResume()
        if (!receiverRegistered) {
            val context = requireContext()
            val updates = IntentFilter(GlobalActions.EVENT_PREFIX + "CACHEDDEVICESUPDATE")
            context.registerReceiver(devicesReceiver, updates, GlobalActions.STATUS_BAR_PERMISSION, null, Context.RECEIVER_EXPORTED)
            val filter = IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            }
            context.registerReceiver(devicesReceiver, filter, Context.RECEIVER_EXPORTED)
            receiverRegistered = true
        }
        refreshRows()
        fetchCachedDevices()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View = settingsView {
        SettingsNetworkList(getString(R.string.bt_fetch_devices_title),
            getString(R.string.bt_fetch_devices_summ), { fetchCachedDevices() },
            getString(R.string.bt_category1), getString(R.string.bt_category2), rows, loading, ::toggleNetwork)
    }

    @SuppressLint("MissingPermission")
    private fun refreshRows() {
        val current = try { adapter?.bondedDevices?.mapTo(HashSet()) { it.address }.orEmpty() } catch (_: SecurityException) { emptySet() }
        rows = networkSelectionRows(addresses, btList, { it.first }, { it.second.orEmpty() }, current::contains)
    }

    companion object {
        private var lastRequest: Long? = null
        // Reuse the last system cache response during cross-page cooldown. One
        // snapshot of address/name values only; no device, Context or View owners.
        private val btList = mutableListOf<Pair<String, String>>()
    }

    private fun toggleNetwork(row: NetworkSelectionRow) {
        addresses = AppHelper.getStringSetOfAppPrefs(key, emptySet()).orEmpty().toMutableSet()
        if (row.selected) AppHelper.removeStringPair(addresses, row.id)
        else AppHelper.addStringPair(addresses, row.id, row.name)
        AppHelper.appPrefs?.edit()?.putStringSet(key, addresses.takeIf { it.isNotEmpty() })?.apply()
        refreshRows()
    }
}
