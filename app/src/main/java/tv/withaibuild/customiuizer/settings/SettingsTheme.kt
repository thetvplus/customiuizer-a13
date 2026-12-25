package tv.withaibuild.customiuizer.settings

import android.view.View
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.colorResource
import tv.withaibuild.customiuizer.PreferenceFragmentBase
import tv.withaibuild.customiuizer.R

/** Settings-only theme. No Compose types are referenced by Hook entry points. */
@Composable
fun SettingsTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val background = colorResource(R.color.color_window_background)
    val foreground = colorResource(R.color.preference_primary_text_color)
    val secondary = colorResource(R.color.preference_secondary_text_color)
    val context = androidx.compose.ui.platform.LocalContext.current
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val surface = colorResource(R.color.preference_card_background)
    val colors = remember(context, configuration, dark, background, foreground, secondary, surface) {
        val base = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        val selection = base.primary.copy(alpha = .16f).compositeOver(background)
        base.copy(
            primaryContainer = selection, secondaryContainer = selection,
            onPrimaryContainer = foreground, onSecondaryContainer = foreground,
            background = background, onBackground = foreground, surface = surface,
            surfaceContainerLow = surface, surfaceContainer = surface,
            surfaceContainerHigh = surface, surfaceContainerHighest = surface,
            onSurface = foreground, onSurfaceVariant = secondary)
    }
    MaterialTheme(colorScheme = colors, content = content)
}

internal fun PreferenceFragmentBase.settingsView(content: @Composable () -> Unit): View = ComposeView(requireContext()).apply {
    id = R.id.container
    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
    setContent {
        SettingsTheme {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column {
                    Toolbar()
                    content()
                }
            }
        }
    }
}
