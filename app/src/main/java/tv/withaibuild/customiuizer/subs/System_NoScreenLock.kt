package tv.withaibuild.customiuizer.subs

import android.Manifest
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.preference.Preference
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.SubFragment
import tv.withaibuild.customiuizer.prefs.ListPreferenceEx
import tv.withaibuild.customiuizer.utils.Helpers

class System_NoScreenLock : SubFragment() {

    private val wifiPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true) openWifiNetworks()
        else Toast.makeText(requireContext(), R.string.permission_wifi, Toast.LENGTH_LONG).show()
    }

    private val bluetoothPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) openBtNetworks()
        else Toast.makeText(requireContext(), R.string.permission_bluetooth, Toast.LENGTH_LONG).show()
    }

    override fun onViewCreated(view: android.view.View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val wifi = requireNotNull(findPreference<Preference>("pref_key_system_noscreenlock_wifi"))
        val bluetooth = requireNotNull(findPreference<Preference>("pref_key_system_noscreenlock_bt"))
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
            wifiPermission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
            true
        }
        bluetooth.setOnPreferenceClickListener {
            bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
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
        args.putString("key", "pref_key_system_noscreenlock_wifi")
        openSubFragment(WiFiList(), args, Helpers.SettingsType.Edit, Helpers.ActionBarType.HomeUp, R.string.wifi_networks)
    }

    private fun openBtNetworks() {
        val args = Bundle()
        args.putString("key", "pref_key_system_noscreenlock_bt")
        openSubFragment(BTList(), args, Helpers.SettingsType.Edit, Helpers.ActionBarType.HomeUp, R.string.bt_devices)
    }
}
