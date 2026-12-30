package tv.withaibuild.customiuizer.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.net.toUri
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.utils.AppHelper
import tv.withaibuild.customiuizer.utils.PrefPair

data class NetworkSelectionRow(val id: String, val name: String, val selected: Boolean = false, val current: Boolean = false)

internal inline fun <T> networkSelectionRows(saved: Set<String>, available: List<T>,
    address: (T) -> String?, name: (T) -> String, current: (String) -> Boolean,
): List<NetworkSelectionRow> = buildList {
    // Keep the original label and spelling. Compare addresses as the trust check does.
    val known = HashSet<String>()
    for (entry in saved) {
        val id = entry.substringBefore('|')
        val key = id.lowercase()
        if (known.add(key)) add(NetworkSelectionRow(id, entry.substringAfter('|', ""), selected = true, current = current(key)))
    }
    for (item in available) {
        val id = address(item) ?: continue
        val key = id.lowercase()
        if (known.add(key)) add(NetworkSelectionRow(id, name(item), current = current(key)))
    }
}

// Re-read before a tap so an old screen cannot overwrite a restored or edited list.
internal fun saveNetworkSelection(key: String, row: NetworkSelectionRow) {
    val prefs = AppHelper.appPrefs ?: return
    val saved = prefs.getStringSet(key, emptySet()).orEmpty()
    if (PrefPair.containsFirst(saved, row.id) != row.selected) return
    val next = saved.toMutableSet()
    if (row.selected) AppHelper.removeStringPair(next, row.id)
    else AppHelper.addStringPair(next, row.id, row.name)
    prefs.edit {
        if (next.isEmpty()) remove(key) else putStringSet(key, next)
    }
}

internal fun Context.openNetworkSettings(intent: Intent) {
    val opened = try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
    if (!opened) Toast.makeText(this, R.string.preference_unavailable, Toast.LENGTH_SHORT).show()
}

@Composable
fun SettingsNetworkList(actionTitle: String, actionSummary: String, action: () -> Unit,
    selectedTitle: String, availableTitle: String, rows: List<NetworkSelectionRow>, loading: Boolean,
    toggle: (NetworkSelectionRow) -> Unit,
    refresh: (() -> Unit)? = null,
    permissionHint: String? = null,
) {
    val (selected, available) = remember(rows) { rows.partition { it.selected } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item {
            if (permissionHint == null) {
                SettingsActionRow(actionTitle, actionSummary, onClick = action)
            } else {
                val context = LocalContext.current
                SettingsActionRow(stringResource(R.string.system_notifrowmenu_appinfo), permissionHint) {
                    context.openNetworkSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        "package:${context.packageName}".toUri()))
                }
            }
        }
        item { SettingsSection(selectedTitle) }
        items(selected, key = { "selected:" + it.id }) { row ->
            SettingsActionRow(row.name.ifBlank { row.id }, row.id, value = "−", tag = "network.selected:" + row.id, onClick = { toggle(row) })
        }
        if (permissionHint != null) return@LazyColumn
        item { SettingsSection(availableTitle) }
        if (refresh != null) item {
            TextButton(onClick = refresh, enabled = !loading, modifier = Modifier.testTag("network.refresh")) {
                Text(stringResource(R.string.wifi_refresh))
            }
        }
        if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth().testTag("network.loading")) }
        items(available, key = { "available:" + it.id }) { row ->
            SettingsActionRow(row.name.ifBlank { row.id }, row.id, value = if (row.current) "●" else "+", tag = "network.available:" + row.id,
                onClick = { toggle(row) })
        }
    }
}
