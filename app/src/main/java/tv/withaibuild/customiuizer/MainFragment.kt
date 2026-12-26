package tv.withaibuild.customiuizer

import android.content.ActivityNotFoundException
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.withaibuild.customiuizer.prefs.ListPreferenceEx
import tv.withaibuild.customiuizer.settings.*
import tv.withaibuild.customiuizer.utils.AppHelper
import tv.withaibuild.customiuizer.utils.AppLocaleController
import tv.withaibuild.customiuizer.utils.BackupRestore
import tv.withaibuild.customiuizer.utils.Helpers
import tv.withaibuild.customiuizer.utils.ModData

class MainFragment : PreferenceFragmentBase() {
    // Null closes search. An empty string keeps the input open without filtering.
    private var query by mutableStateOf<String?>(null)

    private val transfer by lazy(LazyThreadSafetyMode.NONE) { ViewModelProvider(this)[SettingsTransfer::class.java] }
    private val saveBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        if (it != null) transfer.backup(requireActivity().application, it)
    }
    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) transfer.restore(requireActivity().application, it)
    }

    private var pendingLocale by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        query = savedInstanceState?.getString("search.query")
        createSettings(savedInstanceState, R.xml.prefs_main)

        // The non-persistent list may have just restored the value shown before a backup or reset.
        val locale = requireNotNull(findPreference<ListPreferenceEx>(AppLocaleController.LOCALE_PREF_KEY))
        val (labels, tags) = AppLocaleController.buildLocaleDisplayData(locale.context)
        locale.entries = labels
        locale.entryValues = tags
        locale.value = AppLocaleController.getUserLocale(locale.sharedPreferences)
        pendingLocale = savedInstanceState?.getString("locale.pending")?.takeIf { it in tags && it != locale.value }
        locale.setOnPreferenceChangeListener { _, value ->
            if (value is String && value in tags && value != locale.value) pendingLocale = value
            false // Only confirmation may persist the new language and exit.
        }
        SettingsComponent.Launcher.bind(this)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (savedInstanceState == null && parentFragmentManager.backStackEntryCount == 0) {
            viewLifecycleOwner.lifecycleScope.launch {
                delay(800)
                if (isResumed && transfer.dialog == 0 && AppHelper.shouldReportModuleInactive()) showXposedDialog(activity as? AppCompatActivity)
            }
        }
    }

    internal override val searching get() = query != null

    override fun onToolbarAction(action: Int) {
        when (action) {
            R.string.search_input_description -> query = ""
            R.string.backup_restore, R.string.reset_settings -> transfer.show(action)
            else -> super.onToolbarAction(action)
        }
    }

    private fun pickDocument(backup: Boolean) {
        transfer.show(0)
        try {
            if (backup) saveBackup.launch(BackupRestore.generateBackupFilename())
            else openBackup.launch(arrayOf("application/octet-stream"))
        } catch (_: ActivityNotFoundException) {
            transfer.show(R.string.storage_unavailable)
        }
    }

    @Composable
    private fun TransferDialog() {
        val message = transfer.dialog
        if (message == 0) return
        val choose = message == R.string.backup_restore
        val reset = message == R.string.reset_settings
        val busy = message == SettingsTransfer.BUSY
        fun dismiss() {
            transfer.show(0)
            if (message == R.string.restore_ok || message == R.string.reset_settings_done ||
                message == R.string.component_update_failed) {
                val host = requireActivity()
                if (!AppLocaleController.apply(AppHelper.getSharedPrefs(host), host)) host.recreate()
            }
        }
        AlertDialog(
            onDismissRequest = { if (!busy) dismiss() },
            title = { if (choose || reset) Text(stringResource(message)) },
            text = {
                when {
                    busy -> LinearProgressIndicator()
                    choose -> Text(stringResource(R.string.backup_restore_choose))
                    reset -> Text(stringResource(R.string.reset_settings_confirm))
                    else -> Text(stringResource(message))
                }
            },
            dismissButton = {
                if (choose) TextButton(onClick = { pickDocument(true) }) { Text(stringResource(R.string.do_backup)) }
                if (reset) TextButton(onClick = ::dismiss) { Text(stringResource(android.R.string.cancel)) }
            },
            confirmButton = {
                if (!busy) TextButton(onClick = {
                    when {
                        choose -> pickDocument(false)
                        reset -> transfer.reset(requireActivity().application)
                        else -> dismiss()
                    }
                }) { Text(stringResource(if (choose) R.string.do_restore else android.R.string.ok)) }
            }
        )
    }

    @Composable
    internal override fun SettingsContent(model: SettingsPreferenceList) {
        val locales = LocalConfiguration.current.locales
        var index by remember(locales) { mutableStateOf<List<ModData>?>(null) }
        val text = query
        if (text == null) {
            super.SettingsContent(model)
            TransferDialog()
            pendingLocale?.let { tag ->
                AlertDialog(
                    onDismissRequest = { pendingLocale = null },
                    title = { Text(stringResource(R.string.dialog_change_locale_title)) },
                    text = { Text(stringResource(R.string.dialog_change_locale_message)) },
                    dismissButton = {
                        TextButton(onClick = { pendingLocale = null }) { Text(stringResource(android.R.string.cancel)) }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            pendingLocale = null
                            val prefs = preferenceScreen?.sharedPreferences
                            if (prefs != null && AppLocaleController.setUserLocale(prefs, tag)) {
                                AppLocaleController.exitApplicationAfterLocaleSave(requireActivity())
                            } else {
                                Toast.makeText(requireContext(), R.string.dialog_change_locale_save_failed, Toast.LENGTH_SHORT).show()
                            }
                        }) { Text(stringResource(R.string.dialog_change_locale_confirm)) }
                    }
                )
            }
            return
        }
        BackHandler { query = null }
        val resources = LocalResources.current
        LaunchedEffect(locales) {
            if (index == null) index = withContext(Dispatchers.Default) { searchIndex(resources::getString) }
        }
        SettingsSearch(text, index, { query = it }, { query = null }) { mod ->
            val opened = if (mod.pageResId == 0) openCategory(mod.category, mod.sub, mod.key)
                else openDetailResult(mod)
            if (opened) query = null
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        query?.let { outState.putString("search.query", it) }
        pendingLocale?.let { outState.putString("locale.pending", it) }
        super.onSaveInstanceState(outState)
    }

    override fun onPreferenceTreeClick(preference: Preference): Boolean =
        preference.key?.let { openCategory(it) } == true

    private fun openDetailResult(mod: ModData): Boolean {
        if (!isAdded || parentFragmentManager.isStateSaved) return false
        val page = SettingsPages.details.firstOrNull { it.xml == mod.pageResId } ?: return false
        if (page.xml == R.xml.prefs_system_airplanemode && !Helpers.checkSettingsPerm(activity as? AppCompatActivity)) return false
        val args = Bundle().apply {
            putString("mod", mod.key)
            if (page.standalone) {
                putBoolean("isStandalone", true)
                putString("sub", page.entry)
                putBundle("catInfo", Bundle().apply { putBoolean("isDynamic", page.dynamic) })
            }
        }
        openSubFragment(page.create(), args, Helpers.SettingsType.Preference,
            Helpers.ActionBarType.HomeUp, mod.pageTitle.orEmpty(), page.xml)
        return true
    }
}
