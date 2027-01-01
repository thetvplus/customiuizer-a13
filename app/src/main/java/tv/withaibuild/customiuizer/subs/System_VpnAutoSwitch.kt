package tv.withaibuild.customiuizer.subs

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.lifecycleScope
import androidx.preference.ListPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.TwoStatePreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.SubFragment
import tv.withaibuild.customiuizer.prefs.PreferenceEx
import tv.withaibuild.customiuizer.settings.SettingsInputDialog
import tv.withaibuild.customiuizer.settings.SettingsPreferenceList
import tv.withaibuild.customiuizer.utils.SettingsDiagnostics
import tv.withaibuild.customiuizer.utils.VpnAutoSwitchSettings as Settings
import tv.withaibuild.customiuizer.utils.WifiIdentity
import tv.withaibuild.customiuizer.utils.connectedWifi
import tv.withaibuild.customiuizer.utils.VpnAutoSwitchSettings.NetworkRules
import java.lang.ref.WeakReference
import java.util.Locale

class System_VpnAutoSwitch : SubFragment() {
    private val handler = Handler(Looper.getMainLooper())
    private var generation = 0
    private var optionsTask: Runnable? = null
    private var wifiLookup: Job? = null
    private var editor by mutableStateOf<String?>(null)
    private var editingSaved = false
    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (isAdded && view != null && !parentFragmentManager.isStateSaved) addCurrentWifi()
    }

    private fun <T : Preference> row(name: String): T = requireNotNull(findPreference(Settings.STORAGE + name))

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (savedInstanceState != null) {
            editingSaved = savedInstanceState.getBoolean("vpn.editing")
            editor = savedInstanceState.getString("vpn.network")
        }
        row<ListPreference>("client").isEnabled = false
        row<ListPreference>("profile").apply {
            isEnabled = false
            extras.putBoolean("ui.hideUnknownValue", true)
        }
        row<Preference>("apps").onPreferenceClickListener = openAppsEdit
        row<Preference>("current").setOnPreferenceClickListener {
            if (requireContext().checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED)
                addCurrentWifi()
            else permission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
            true
        }
        row<Preference>("add").setOnPreferenceClickListener {
            edit(null)
            true
        }
        row<Preference>("status").setOnPreferenceClickListener {
            requestOptions()
            true
        }
        row<Preference>("enabled").setOnPreferenceChangeListener { _, enabled ->
            cancelOptions()
            // AndroidX persists the switch after this listener returns.
            if (enabled == true) postOptions(afterEnable = true) else showOptions("DISABLED")
            true
        }
        showNetworks()
        row<ListPreference>("kind").apply {
            visibility(value)
            setOnPreferenceChangeListener { _, kind ->
                visibility(kind as String)
                requestOptions(includeProfiles = kind == "system")
                true
            }
        }
        val ctx = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val clients = withContext(Dispatchers.IO) {
                try {
                    val pm = ctx.packageManager
                    pm.queryIntentServices(Intent(VpnService.SERVICE_INTERFACE), 0)
                        .mapNotNull { it.serviceInfo }
                        .filter { it.enabled && it.permission == "android.permission.BIND_VPN_SERVICE" }
                        .distinctBy { it.packageName }.take(128)
                        .map { it.packageName to it.applicationInfo.loadLabel(pm).toString().take(120) }
                        .sortedBy { it.second.lowercase() }
                } catch (error: SecurityException) {
                    SettingsDiagnostics.failure("VPN clients", error)
                    emptyList()
                }
            }
            val labels = clients.groupingBy { it.second }.eachCount()
            row<ListPreference>("client").apply {
                entryValues = clients.map { it.first }.toTypedArray()
                entries = clients.map { (pkg, label) -> if (labels[label] == 1) label else "$label ($pkg)" }.toTypedArray()
                isEnabled = clients.isNotEmpty()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        requestOptions()
    }

    override fun onPause() {
        wifiLookup?.cancel()
        cancelOptions()
        super.onPause()
    }

    private fun cancelOptions() {
        generation++
        optionsTask?.let(handler::removeCallbacks)
        optionsTask = null
    }

    private fun visibility(kind: String?) {
        row<Preference>("client").isVisible = kind != "system"
        row<Preference>("profile").isVisible = kind == "system"
        val inactive = row<Preference>(if (kind == "system") "client" else "profile")
        if (scrollTarget == inactive.key) {
            inactive.extras.remove("ui.highlight")
            val source = row<Preference>("kind")
            source.extras.putBoolean("ui.highlight", true)
            scrollTarget = source.key
        }
    }

    private val savedNetworks get() = row<MultiSelectListPreference>("exclude_networks")

    private fun showNetworks() {
        val networks = NetworkRules.decode(savedNetworks.values)
        val list = row<PreferenceCategory>("wifi_list")
        list.removeAll()
        list.isVisible = networks.isNotEmpty()
        for (network in networks.sortedWith(compareBy({ it.ssid }, { it.bssid }))) {
            list.addPreference(PreferenceEx(requireContext()).apply {
                isPersistent = false
                title = if (network.binary) getString(R.string.system_vpnauto_hex_ssid, network.ssid) else network.ssid
                summary = network.bssid
                setOnPreferenceClickListener {
                    edit(network, existing = true)
                    true
                }
            })
        }
        val canAdd = networks.size < Settings.MAX_NETWORKS
        row<Preference>("add").isEnabled = canAdd
        row<Preference>("current").isEnabled = canAdd
    }

    private fun addCurrentWifi() {
        val current = row<Preference>("current")
        if (!current.isEnabled || editor != null || wifiLookup?.isActive == true) return
        val ctx = requireContext().applicationContext
        fun canRead() = ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        wifiLookup = viewLifecycleOwner.lifecycleScope.launch {
            val wifi = withContext(wifiIo) {
                if (!canRead()) return@withContext null
                try {
                    ctx.getSystemService(WifiManager::class.java)?.connectedWifi()
                } catch (_: RuntimeException) {
                    null
                }
            }
            wifiLookup = null
            if (!current.isEnabled || parentFragmentManager.isStateSaved) return@launch
            // An SSID covers the whole mesh unless the user explicitly supplies a BSSID.
            val network = if (canRead()) wifi?.copy(bssid = null) else null
            if (network == null) Toast.makeText(ctx, R.string.system_vpnauto_wifi_unavailable, Toast.LENGTH_LONG).show()
            edit(network)
        }
    }

    private fun edit(network: WifiIdentity?, existing: Boolean = false) {
        // A manual draft or saved rule takes precedence over a pending network lookup.
        wifiLookup?.cancel()
        editingSaved = existing
        editor = network?.let(NetworkRules::encode).orEmpty()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("vpn.network", editor)
        outState.putBoolean("vpn.editing", editingSaved)
    }

    @Composable
    internal override fun SettingsContent(model: SettingsPreferenceList) {
        super.SettingsContent(model)
        val entry = editor ?: return
        val initial = remember(entry) { NetworkRules.decode(setOf(entry)).singleOrNull() }
        WifiRuleEditor(initial, editingSaved, dismiss = { editor = null }) { replacement ->
            val networks = NetworkRules.decode(savedNetworks.values).toMutableSet()
            if (editingSaved) networks.remove(initial)
            if (replacement != null) networks.add(replacement)
            if (networks.size <= Settings.MAX_NETWORKS) {
                savedNetworks.values = networks.mapTo(LinkedHashSet(), NetworkRules::encode)
                showNetworks()
            }
            editor = null
        }
    }

    private fun postOptions(afterEnable: Boolean, delay: Long = 0) {
        optionsTask = Runnable {
            if (isResumed) requestOptions(afterEnable = afterEnable)
        }.also { handler.postDelayed(it, delay) }
    }

    private fun requestOptions(
        includeProfiles: Boolean = row<ListPreference>("kind").value == "system",
        afterEnable: Boolean = false,
    ) {
        val ctx = context ?: return
        cancelOptions()
        val expected = generation
        if (!row<TwoStatePreference>("enabled").isChecked) return showOptions("DISABLED")
        showOptions("LOADING")
        val weak = WeakReference(this)
        optionsTask = Runnable {
            val fragment = weak.get()?.takeIf { it.generation == expected && it.view != null } ?: return@Runnable
            fragment.cancelOptions()
            fragment.showOptions("UNAVAILABLE")
        }.also { handler.postDelayed(it, 4_000) }
        val result = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val fragment = weak.get()?.takeIf { it.generation == expected && it.view != null } ?: return
                fragment.cancelOptions()
                if (resultCode != -1) return fragment.showOptions("UNAVAILABLE")
                val data = getResultExtras(false)
                val status = data?.getString("status") ?: "UNAVAILABLE"
                // The remote preference mirror may still be committing the switch. Retry only once.
                if (afterEnable && status == "DISABLED") return fragment.postOptions(afterEnable = false, delay = 350)
                fragment.showOptions(status, data.takeIf { includeProfiles && status != "DISABLED" })
            }
        }
        try {
            val request = Intent(Settings.OPTIONS).setPackage("android").putExtra("profiles", includeProfiles)
            ctx.sendOrderedBroadcast(request, null, result, handler, 0, null, null)
        } catch (error: RuntimeException) {
            SettingsDiagnostics.failure("VPN status", error)
            cancelOptions()
            showOptions("UNAVAILABLE")
        }
    }

    private fun showOptions(value: String, profiles: Bundle? = null) {
        val resource = when (value) {
            "LOADING" -> R.string.system_vpnauto_loading
            "READY" -> R.string.system_vpnauto_ready
            "CONNECTING" -> R.string.system_vpnauto_connecting
            "OWNED" -> R.string.system_vpnauto_owned
            "EXISTING" -> R.string.system_vpnauto_existing
            "PROTECTED" -> R.string.system_vpnauto_protected
            "PAUSED" -> R.string.system_vpnauto_paused
            "EXCLUDED" -> R.string.system_vpnauto_excluded
            "WAITING_NETWORK" -> R.string.system_vpnauto_waiting_network
            "FAILED" -> R.string.system_vpnauto_failed
            "DISABLED" -> R.string.system_vpnauto_disabled
            "CONFIGURE" -> R.string.system_vpnauto_configure
            else -> R.string.system_vpnauto_unavailable
        }
        row<Preference>("status").summary = if (resource == R.string.system_vpnauto_configure) {
            getString(resource, Settings.MAX_APPS)
        } else getText(resource)
        // The store can change while this page is paused. Never offer a previous response.
        val keys = profiles?.getStringArrayList("keys")
        val names = profiles?.getStringArrayList("names")
        row<ListPreference>("profile").apply {
            if (keys != null && names != null && keys.size == names.size && keys.size <= Settings.MAX_PROFILES) {
                entryValues = keys.toTypedArray()
                entries = names.toTypedArray()
                isEnabled = keys.isNotEmpty()
                setSummary(if (isEnabled) R.string.system_vpnauto_profile_summary else R.string.system_vpnauto_no_profiles)
            } else {
                isEnabled = false
                if (!entryValues.isNullOrEmpty()) {
                    entryValues = null
                    entries = null
                }
                setSummary(when (value) {
                    "LOADING", "DISABLED" -> resource
                    else -> R.string.system_vpnauto_unavailable
                })
            }
        }
    }
}

@Composable
private fun WifiRuleEditor(initial: WifiIdentity?, existing: Boolean, dismiss: () -> Unit, save: (WifiIdentity?) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial?.ssid.orEmpty()) }
    var address by rememberSaveable { mutableStateOf(initial?.bssid.orEmpty()) }
    val binary = initial?.binary == true
    val bssid = address.trim().lowercase(Locale.ROOT).ifEmpty { null }
    val valid = (binary || WifiIdentity.validSsid(name)) && (bssid == null || WifiIdentity.validBssid(bssid))
    val submit = { if (valid) save(WifiIdentity(name, bssid, binary)) }
    SettingsInputDialog(stringResource(R.string.system_vpnauto_edit), dismiss, confirmButton = {
        TextButton(enabled = valid, onClick = submit) { Text(stringResource(android.R.string.ok)) }
    }, text = {
        Text(stringResource(R.string.system_vpnauto_wifi_summary))
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().testTag("vpn.ssid"),
            label = { Text(stringResource(R.string.system_vpnauto_ssid)) }, readOnly = binary, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
        OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth().testTag("vpn.bssid"),
            label = { Text(stringResource(R.string.system_vpnauto_bssid)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }))
        if (!valid && (name.isNotEmpty() || address.isNotEmpty())) Text(stringResource(R.string.system_vpnauto_invalid))
        if (existing) TextButton(onClick = { save(null) }) { Text(stringResource(R.string.system_vpnauto_delete)) }
    })
}
