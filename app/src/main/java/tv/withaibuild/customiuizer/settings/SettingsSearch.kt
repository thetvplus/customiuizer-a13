package tv.withaibuild.customiuizer.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.utils.ModData
import tv.withaibuild.customiuizer.utils.matching
import tv.withaibuild.customiuizer.utils.searchTerms

@Composable
internal fun DismissKeyboardOnDrag(list: LazyListState) {
    val keyboard = LocalSoftwareKeyboardController.current ?: return
    LaunchedEffect(list, keyboard) {
        list.interactionSource.interactions.collect { if (it is DragInteraction.Start) keyboard.hide() }
    }
}

@Composable
internal fun SettingsSearch(
    query: String, index: List<ModData>?, onChange: (String) -> Unit,
    close: () -> Unit, select: (ModData) -> Unit,
) {
    val terms = remember(query) { searchTerms(query) }
    val matches = remember(index, terms) { index?.matching(terms).orEmpty() }
    val accent = MaterialTheme.colorScheme.primary
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            SettingsSearchField(query, onChange, Modifier.fillMaxWidth().padding(12.dp).testTag("home.search"),
                requestFocus = true, onClose = close)
            if (matches.isEmpty()) {
                val status = when {
                    terms.isEmpty() -> R.string.search_settings_hint
                    index == null -> R.string.search_settings_preparing
                    else -> R.string.search_settings_no_results
                }
                Text(stringResource(status), Modifier.padding(20.dp).semantics { liveRegion = LiveRegionMode.Polite })
            } else key(terms) {
                val scroll = rememberLazyListState()
                DismissKeyboardOnDrag(scroll)
                LazyColumn(Modifier.weight(1f), state = scroll) {
                    items(matches, key = { it.key }) { mod ->
                        Surface(Modifier.fillMaxWidth().padding(bottom = 2.dp).clickable { select(mod) }) {
                            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                                val title = remember(mod, terms, accent) { highlightSearchText(mod.title, terms, accent) }
                                val path = remember(mod, terms, accent) { highlightSearchText(mod.breadcrumbs, terms, accent) }
                                Text(title, style = MaterialTheme.typography.bodyLarge)
                                Text(path, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}
