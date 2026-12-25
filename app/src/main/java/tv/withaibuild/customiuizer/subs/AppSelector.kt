@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
package tv.withaibuild.customiuizer.subs

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import tv.withaibuild.customiuizer.settings.SettingsInputDialog
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import tv.withaibuild.customiuizer.AppSelectionRow
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.SubFragmentWithSearch
import tv.withaibuild.customiuizer.utils.*

class AppSelector : SubFragmentWithSearch() {
    override val showAppTypeFilter = true
    private var security: SecuritySelection? = null
    private var standalone = false
    private var multi = false
    private var bwlist = false
    private var privacy = false
    private var applock = false
    private var customTitles = false
    private var share = false
    private var openwith = false
    private var isActivity = false
    private lateinit var key: String
    private var editingId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        editingId = savedInstanceState?.getString("selector.editor")
        val args = arguments ?: Bundle()
        standalone = args.getBoolean("standalone")
        multi = args.getBoolean("multi")
        bwlist = args.getBoolean("bw")
        privacy = args.getBoolean("privacy")
        applock = args.getBoolean("applock")
        customTitles = args.getBoolean("custom_titles")
        share = args.getBoolean("share")
        openwith = args.getBoolean("openwith")
        isActivity = args.getBoolean("activity")
        key = args.getString("key").orEmpty()
    }

    @Suppress("WrongConstant")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val source = when {
            openwith -> AppSource.OPEN_WITH
            share -> AppSource.SHARE
            multi || isActivity || privacy || applock -> AppSource.INSTALLED
            else -> AppSource.LAUNCHABLE
        }
        loadRows("AppSelector.loadApps") { context ->
            val apps = Helpers.apps(context, source)
            val service = if (privacy || applock) {
                SecuritySelection(checkNotNull(context.getSystemService("security")), privacy)
            } else null
            val selected = if (multi) choices(key) else emptySet()
            val blocked = if (bwlist) choices(key + "_black") else emptySet()
            val current = if (standalone) AppHelper.getStringOfAppPrefs(key, "") else null
            val user = if (standalone) AppHelper.getIntOfAppPrefs(key + "_user", 0) else 0
            val primaryOnly = multi && !share && !openwith || key.contains("pref_key_system_applock_skip_activities")
            val rows = ArrayList<AppSelectionRow>(apps.size)
            val job = currentCoroutineContext()
            for (app in apps) {
                job.ensureActive()
                if (app.user != 0 && primaryOnly) continue
                rows += when {
                    service != null -> {
                        val checked = service.checked(app)
                        AppSelectionRow(app, app.pkgName, checked,
                            enabled = checked != null && !(applock && app.pkgName == "com.miui.securitycenter"))
                    }
                    multi -> multiRow(context, app, selected, blocked)
                    customTitles -> titleRow(app)
                    standalone -> AppSelectionRow(app, app.pkgName, current == app.iconKey && app.user == user)
                    else -> AppSelectionRow(app, app.pkgName)
                }
            }
            val ordered = selectedAppsFirst(rows) { it.selected == true || it.state.isNotEmpty() }
            if (standalone) {
                val reset = AppData(context.getString(R.string.array_default), "", "", true, false)
                ordered.add(0, AppSelectionRow(reset, selected = current.isNullOrEmpty()))
            }
            job.ensureActive()
            security = service
            ordered
        }
    }

    private fun choices(key: String) = AppHelper.getStringSetOfAppPrefs(key, emptySet()).orEmpty()

    private fun multiRow(context: Context, app: AppData, selected: Set<String>, blocked: Set<String>): AppSelectionRow {
        val checked = app.isChosen(selected)
        if (!bwlist) return AppSelectionRow(app, app.pkgName, checked)
        val state = when {
            checked -> context.getString(R.string.selection_allow)
            app.pkgName in blocked -> context.getString(R.string.selection_block)
            else -> ""
        }
        return AppSelectionRow(app, app.pkgName, state = state)
    }

    private fun titleKey(app: AppData) = "$key:${app.iconKey}|${app.user}"

    private fun titleRow(app: AppData): AppSelectionRow {
        val title = AppHelper.getStringOfAppPrefs(titleKey(app), "").orEmpty()
        return AppSelectionRow(app, app.pkgName, state = title)
    }

    private fun update(row: AppSelectionRow) {
        val index = appRows.indexOfFirst { it.id == row.id }
        if (index >= 0 && appRows[index] != row) appRows = appRows.toMutableList().also { it[index] = row }
    }

    override fun selectApp(row: AppSelectionRow) {
        val app = row.app
        when {
            multi && key.isNotEmpty() -> {
                val selected = choices(key).toMutableSet()
                val blocked = if (bwlist) choices(key + "_black").toMutableSet() else null
                val added = app.changeChoice(selected, blocked, share || openwith)
                AppHelper.appPrefs?.edit()?.apply {
                    putStringSet(key, selected)
                    if (blocked != null) putStringSet(key + "_black", blocked)
                }?.apply()
                update(multiRow(requireContext(), app, selected, blocked.orEmpty()))
                if (added && openwith) editingId = row.id
            }
            isActivity -> {
                val args = Bundle().apply {
                    putString("key", key)
                    putString("package", app.pkgName)
                    putInt("user", app.user)
                }
                val selector = ActivitySelector().apply { setTargetFragment(this@AppSelector, this@AppSelector.targetRequestCode) }
                openSubFragment(selector, args, Helpers.SettingsType.Edit, Helpers.ActionBarType.HomeUp, R.string.select_activity)
            }
            privacy || applock -> try {
                val checked = security?.toggle(app) ?: return
                update(row.copy(selected = checked))
                if (privacy) requireContext().contentResolver.notifyChange(
                    Uri.parse("content://com.miui.securitycenter.provider/update_privacyapps_icon"), null
                )
            } catch (error: Throwable) {
                ReflectionFatality.rethrowIfFatal(error)
                SettingsDiagnostics.failure(if (privacy) "AppSelector.privacy.toggle" else "AppSelector.applock.toggle", error)
            }
            customTitles -> editingId = row.id
            SelectorResultDelivery.canDeliverFromSource(isAdded, targetFragment != null) -> {
                val result = Intent().putExtra("app", app.iconKey).putExtra("user", app.user)
                targetFragment?.onActivityResult(targetRequestCode, Activity.RESULT_OK, result)
                finish()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        editingId?.let { outState.putString("selector.editor", it) }
        super.onSaveInstanceState(outState)
    }

    @Composable
    override fun SelectionDialog() {
        val id = editingId ?: return
        val app = appRows.firstOrNull { it.id == id }?.app ?: return
        val dismiss = { editingId = null }
        if (customTitles) {
            val titleKey = titleKey(app)
            var name by rememberSaveable(id) { mutableStateOf(AppHelper.getStringOfAppPrefs(titleKey, "").orEmpty()) }
            SettingsInputDialog(stringResource(R.string.launcher_renameapps_modified), dismiss,
                confirmButton = {
                    TextButton(onClick = {
                        AppHelper.appPrefs?.edit()?.putString(titleKey, name.ifEmpty { null })?.apply()
                        update(titleRow(app))
                        dismiss()
                    }) { Text(stringResource(android.R.string.ok)) }
                },
                text = { OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true) })
        } else if (openwith) {
            val mimeKey = "${key}_${app.pkgName}|${app.user}"
            var flags by rememberSaveable(id) { mutableIntStateOf(AppHelper.getIntOfAppPrefs(mimeKey, Helpers.MimeType.ALL)) }
            SettingsInputDialog(stringResource(R.string.system_cleanopenwith_datatype), dismiss,
                confirmButton = {
                    TextButton(onClick = {
                        AppHelper.appPrefs?.edit()?.putInt(mimeKey, flags)?.apply()
                        dismiss()
                    }) { Text(stringResource(android.R.string.ok)) }
                },
                text = {
                    Column {
                        stringArrayResource(R.array.mimetypes).forEachIndexed { index, label ->
                            val bit = 1 shl index
                            val checked = flags and bit != 0
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .toggleable(checked, role = Role.Checkbox) { flags = flags xor bit },
                                verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked, null)
                                Text(label, Modifier.padding(start = 12.dp))
                            }
                        }
                    }
                })
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (resultCode == Activity.RESULT_OK && requestCode == targetRequestCode) {
            @Suppress("DEPRECATION")
            if (SelectorResultDelivery.canAcceptAtBackStackTarget(targetFragment != null, isAdded)) {
                targetFragment?.onActivityResult(targetRequestCode, Activity.RESULT_OK, data)
                finish()
            }
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

}

// Earlier releases stored primary-user entries both with and without the |0 suffix.
internal fun AppData.isChosen(selected: Set<String>) = "$pkgName|$user" in selected || user == 0 && pkgName in selected

internal fun AppData.changeChoice(selected: MutableSet<String>, blocked: MutableSet<String>?, perUser: Boolean): Boolean {
    if (isChosen(selected)) {
        selected.remove("$pkgName|$user")
        if (user == 0) selected.remove(pkgName)
        blocked?.add(pkgName)
        return false
    }
    if (blocked?.remove(pkgName) == true) return false
    return selected.add(if (perUser) "$pkgName|$user" else pkgName)
}
