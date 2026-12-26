package tv.withaibuild.customiuizer

import android.content.Context
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import tv.withaibuild.customiuizer.utils.ReflectionFatality
import tv.withaibuild.customiuizer.utils.SettingsDiagnostics
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.withaibuild.customiuizer.settings.DismissKeyboardOnDrag
import tv.withaibuild.customiuizer.settings.settingsView
import tv.withaibuild.customiuizer.settings.SettingsSearchField
import tv.withaibuild.customiuizer.utils.AppData
import tv.withaibuild.customiuizer.utils.Helpers
import tv.withaibuild.customiuizer.utils.AppIconLoader
import tv.withaibuild.customiuizer.utils.searchTerms

data class AppSelectionRow(val app: AppData, val summary: String = "", val selected: Boolean? = null,
    val state: String = "", val enabled: Boolean = true) {
    val id: String = "${app.pkgName}|${app.actName}|${app.user}"
}

internal enum class AppTypeFilter(@StringRes val title: Int) {
    ALL(R.string.app_filter_all),
    SYSTEM(R.string.app_filter_system),
    THIRD_PARTY(R.string.app_filter_third_party)
}

/** Shared search/list presentation. Controllers retain ownership of persistence and trusted IPC. */
open class SubFragmentWithSearch : SubFragment() {
    protected var appRows by mutableStateOf<List<AppSelectionRow>>(emptyList())
    protected var loading by mutableStateOf(true)
    private var query by mutableStateOf("")
    private var appType by mutableStateOf(AppTypeFilter.ALL)
    @Composable protected open fun SelectionDialog() = Unit
    protected open fun selectApp(row: AppSelectionRow) = Unit

    protected fun selectorOwner(): SubFragment? {
        val args = arguments ?: return null
        return parentFragmentManager.getFragment(args, "selector.owner") as? SubFragment
    }

    internal fun returnSelection(app: AppData) {
        if (!isResumed || parentFragmentManager.isStateSaved || app.user < 0) return
        val owner = selectorOwner() ?: return
        owner.onAppSelected(requireArguments().getInt("selector.request"), app)
        finish()
    }

    protected open fun longSelectApp(row: AppSelectionRow): Boolean = false
    protected open val activityRows = false
    protected open val showAppTypeFilter = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        query = savedInstanceState?.getString("selector.query").orEmpty()
        if (showAppTypeFilter) {
            val savedType = savedInstanceState?.getString("selector.appType")
            appType = AppTypeFilter.entries.firstOrNull { it.name == savedType } ?: AppTypeFilter.ALL
        }
    }

    protected fun loadRows(operation: String, load: suspend (Context) -> List<AppSelectionRow>) {
        val context = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                appRows = withContext(Dispatchers.IO) { load(context) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                ReflectionFatality.rethrowIfFatal(error)
                SettingsDiagnostics.failure(operation, error)
            }
            loading = false
        }
    }

    override fun onDestroyView() {
        appRows = emptyList()
        loading = true
        super.onDestroyView()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("selector.query", query)
        if (showAppTypeFilter) outState.putString("selector.appType", appType.name)
        super.onSaveInstanceState(outState)
    }

    @OptIn(ExperimentalFoundationApi::class)
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View = settingsView {
        SelectionDialog()
        val source = appRows
        val search = query
        val filter = remember(search) { searchTerms(search) }
        val type = appType
        val rows = if (source.isEmpty() || filter.isEmpty() && type == AppTypeFilter.ALL) source else {
            // A selection refresh keeps the current list and scroll anchor. A new query clears its old results.
            var filtered by remember(filter, type) { mutableStateOf<List<AppSelectionRow>?>(null) }
            LaunchedEffect(source, filter, type) {
                filtered = withContext(Dispatchers.Default) {
                    filterAppSelectionRows(source, filter, activityRows, type)
                }
            }
            filtered
        }
        val listState = rememberLazyListState()
        DismissKeyboardOnDrag(listState)
        Column(Modifier.fillMaxSize()) {
            SettingsSearchField(search, { query = it; listState.requestScrollToItem(0) },
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).testTag("selector.search"))
            if (showAppTypeFilter) AppTypeFilters(type) { selected ->
                if (type != selected) {
                    appType = selected
                    listState.requestScrollToItem(0)
                }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("selector.loading"))
            if (!loading && rows?.isEmpty() == true) {
                Text(stringResource(R.string.app_filter_empty), Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LazyColumn(Modifier.fillMaxSize().testTag("selector.list"), state = listState,
                contentPadding = PaddingValues(bottom = 24.dp)) {
                items(rows.orEmpty(), key = { it.id }) { row ->
                    Row(Modifier.fillMaxWidth().combinedClickable(enabled = row.enabled,
                        onClick = { selectApp(row) }, onLongClick = if (activityRows) ({ longSelectApp(row) }) else null)
                        .semantics { if (row.selected != null) selected = row.selected; if (row.state.isNotEmpty()) stateDescription = row.state }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (!activityRows) AppSelectionIcon(row.app)
                        Column(Modifier.weight(1f)) {
                            Text(row.app.label, style = MaterialTheme.typography.bodyLarge,
                                color = if (row.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                            if (row.summary.isNotEmpty()) Text(row.summary, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (!row.app.enabled) Text(getString(R.string.app_disabled), style = MaterialTheme.typography.labelSmall)
                            if (row.app.user != 0) Text(getString(R.string.secondary_user), style = MaterialTheme.typography.labelSmall)
                        }
                        if (row.selected != null) Checkbox(row.selected, null, enabled = row.enabled)
                        if (row.state.isNotEmpty()) Text(row.state, Modifier.widthIn(max = 144.dp), style = MaterialTheme.typography.labelMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    HorizontalDivider(Modifier.padding(start = if (activityRows) 16.dp else 68.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppTypeFilters(selected: AppTypeFilter, onSelect: (AppTypeFilter) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).selectableGroup().testTag("selector.appType"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (type in AppTypeFilter.entries) FilterChip(
            selected = selected == type,
            onClick = { onSelect(type) },
            label = { Text(stringResource(type.title)) },
        )
    }
}

@Composable
private fun AppSelectionIcon(app: AppData) {
    val context = LocalContext.current.applicationContext
    val cached = remember(app.iconKey) { Helpers.memoryCache.get(app.iconKey) }
    val bitmap by produceState(cached, app.iconKey) {
        value = cached ?: withContext(AppIconLoader.dispatcher) { AppIconLoader.loadIcon(context, app) }
    }
    val image = bitmap
    if (image != null) Image(image.asImageBitmap(), null, Modifier.size(40.dp))
    else Spacer(Modifier.size(40.dp))
}

internal fun filterAppSelectionRows(
    source: List<AppSelectionRow>, terms: List<String>, activities: Boolean, type: AppTypeFilter = AppTypeFilter.ALL
): List<AppSelectionRow> {
    if (terms.isEmpty() && type == AppTypeFilter.ALL) return source
    return source.filter { row ->
        val app = row.app
        if (app.pkgName.isEmpty() && app.actName.isEmpty()) return@filter true
        if (type != AppTypeFilter.ALL && app.isSystemApp != (type == AppTypeFilter.SYSTEM)) return@filter false
        val identifier = if (activities) app.actName else app.pkgName
        terms.all { it in app.searchLabel || identifier.contains(it, ignoreCase = true) }
    }
}
