package tv.withaibuild.customiuizer.subs

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.preference.Preference
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.SubFragment
import tv.withaibuild.customiuizer.prefs.ListPreferenceEx
import tv.withaibuild.customiuizer.utils.AppHelper
import tv.withaibuild.customiuizer.utils.Helpers

class System_NoScreenLock : SubFragment() {

    private val wifiKey = "pref_key_system_noscreenlock_wifi"
    private val bluetoothKey = "pref_key_system_noscreenlock_bt"

    private val wifiPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (canContinue(wifiKey) && !openIfAvailable(wifiKey, Manifest.permission.ACCESS_FINE_LOCATION, ::openWifiNetworks)) {
            Toast.makeText(requireContext(), R.string.permission_wifi, Toast.LENGTH_LONG).show()
        }
    }

    private val bluetoothPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (canContinue(bluetoothKey) && !openIfAvailable(bluetoothKey, Manifest.permission.BLUETOOTH_CONNECT, ::openBtNetworks)) {
            Toast.makeText(requireContext(), R.string.permission_bluetooth, Toast.LENGTH_LONG).show()
        }
    }

    private fun canContinue(key: String) = isAdded && view != null && !parentFragmentManager.isStateSaved &&
        findPreference<Preference>(key)?.isEnabled == true

    // Existing entries must remain removable without granting access to nearby devices.
    private fun openIfAvailable(key: String, permission: String, open: () -> Unit): Boolean {
        if (requireContext().checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED &&
            AppHelper.getStringSetOfAppPrefs(key, emptySet()).isNullOrEmpty()) return false
        open()
        return true
    }

    override fun onViewCreated(view: android.view.View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val wifi = requireNotNull(findPreference<Preference>(wifiKey))
        val bluetooth = requireNotNull(findPreference<Preference>(bluetoothKey))
        fun updateNetworks(mode: Any?) {
            wifi.isEnabled = mode == "3"
            bluetooth.isEnabled = mode == "3"
        }
        val mode = requireNotNull(findPreference<ListPreferenceEx>("pref_key_system_noscreenlock"))
        updateNetworks(mode.value)
        mode.setOnPreferenceChangeListener { _, value ->
            updateNetworks(value)
            true
        }
        wifi.setOnPreferenceClickListener {
            if (!openIfAvailable(wifiKey, Manifest.permission.ACCESS_FINE_LOCATION, ::openWifiNetworks)) {
                wifiPermission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
            }
            true
        }
        bluetooth.setOnPreferenceClickListener {
            if (!openIfAvailable(bluetoothKey, Manifest.permission.BLUETOOTH_CONNECT, ::openBtNetworks)) {
                bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
            }
            true
        }

        if (Helpers.isDeviceEncrypted(context)) {
            val req = findPreference<Preference>("pref_key_system_noscreenlock_req") as? ListPreferenceEx
            req?.setValue("3")
            req?.isEnabled = false
        }
    }

    private fun openWifiNetworks() {
        val args = Bundle()
        args.putString("key", wifiKey)
        openSubFragment(WiFiList(), args, Helpers.SettingsType.Edit, Helpers.ActionBarType.HomeUp, R.string.wifi_networks)
    }

    private fun openBtNetworks() {
        val args = Bundle()
        args.putString("key", bluetoothKey)
        openSubFragment(BTList(), args, Helpers.SettingsType.Edit, Helpers.ActionBarType.HomeUp, R.string.bt_devices)
    }
}
