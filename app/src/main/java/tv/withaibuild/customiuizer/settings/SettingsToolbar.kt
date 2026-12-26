package tv.withaibuild.customiuizer.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tv.withaibuild.customiuizer.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsToolbar(title: String, back: Boolean, home: Boolean, edit: Boolean,
    onBack: () -> Unit, onAction: (Int) -> Unit,
) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        windowInsets = WindowInsets(0, 0, 0, 0),
        navigationIcon = {
            if (back) IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_settings_back),
                    stringResource(R.string.array_global_actions_goback))
            }
        },
        actions = {
            if (edit) {
                IconButton(onClick = { onAction(android.R.string.ok) }) {
                    Icon(painterResource(R.drawable.ic_actionbar_done), stringResource(android.R.string.ok))
                }
            } else if (home) {
                IconButton(
                    onClick = { onAction(R.string.search_input_description) }, modifier = Modifier.testTag("search.expand")
                ) {
                    Icon(painterResource(R.drawable.ic_settings_search),
                        stringResource(R.string.search_input_description))
                }
                SettingsOverflow(onAction)
            }
        }
    )
}

@Composable
private fun SettingsOverflow(action: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var restart by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.testTag("menu.expand")) {
            Icon(painterResource(R.drawable.ic_settings_more),
                stringResource(R.string.array_global_actions_menu))
        }
        DropdownMenu(expanded, { expanded = false; restart = false },
            shape = RoundedCornerShape(dimensionResource(R.dimen.preference_card_radius)), containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp, shadowElevation = 8.dp) {
            // Replacing the menu must also dispose the pressed item and its ripple.
            key(restart) {
                val padding = PaddingValues(horizontal = 16.dp)
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.restart_components), style = MaterialTheme.typography.bodyLarge) },
                    leadingIcon = if (restart) ({ Icon(painterResource(R.drawable.ic_settings_back), null) }) else null,
                    trailingIcon = if (restart) null else ({ SettingsChevron() }),
                    contentPadding = padding,
                    onClick = { restart = !restart }
                )
                val items = if (restart) {
                    listOf(R.string.restart_launcher, R.string.restart_systemui, R.string.restart_securitycenter, R.string.soft_reboot)
                } else {
                    listOf(R.string.backup_restore, R.string.reset_settings, R.string.app_about)
                }
                for (item in items) DropdownMenuItem(
                    text = { Text(stringResource(item), style = MaterialTheme.typography.bodyLarge) },
                    contentPadding = padding,
                    onClick = {
                        expanded = false
                        restart = false
                        action(item)
                    }
                )
            }
        }
    }
}
