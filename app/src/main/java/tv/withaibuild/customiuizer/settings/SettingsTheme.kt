package tv.withaibuild.customiuizer.settings

import android.view.View
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.style.TextMotion
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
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
    MaterialTheme(colorScheme = colors, typography = settingsTypography, content = content)
}

// Stable glyph advances during native scrolling/stretch and page translation; no extra layers.
private val settingsTypography = Typography().let { base ->
    Typography(
        displayLarge = base.displayLarge.copy(textMotion = TextMotion.Animated),
        displayMedium = base.displayMedium.copy(textMotion = TextMotion.Animated),
        displaySmall = base.displaySmall.copy(textMotion = TextMotion.Animated),
        headlineLarge = base.headlineLarge.copy(textMotion = TextMotion.Animated),
        headlineMedium = base.headlineMedium.copy(textMotion = TextMotion.Animated),
        headlineSmall = base.headlineSmall.copy(textMotion = TextMotion.Animated),
        titleLarge = base.titleLarge.copy(textMotion = TextMotion.Animated),
        titleMedium = base.titleMedium.copy(textMotion = TextMotion.Animated),
        titleSmall = base.titleSmall.copy(textMotion = TextMotion.Animated),
        bodyLarge = base.bodyLarge.copy(textMotion = TextMotion.Animated),
        bodyMedium = base.bodyMedium.copy(textMotion = TextMotion.Animated),
        bodySmall = base.bodySmall.copy(textMotion = TextMotion.Animated),
        labelLarge = base.labelLarge.copy(textMotion = TextMotion.Animated),
        labelMedium = base.labelMedium.copy(textMotion = TextMotion.Animated),
        labelSmall = base.labelSmall.copy(textMotion = TextMotion.Animated),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
internal fun PreferenceFragmentBase.settingsView(content: @Composable () -> Unit): View = ComposeView(requireContext()).apply {
    id = R.id.container
    consumeWindowInsets = false
    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
    setContent {
        SettingsTheme {
            val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
            val ripple = LocalRippleConfiguration.current.takeIf { state.isAtLeast(Lifecycle.State.RESUMED) }
            CompositionLocalProvider(LocalRippleConfiguration provides ripple) {
                Surface(Modifier.fillMaxSize().imePadding(), color = MaterialTheme.colorScheme.background) {
                    Column {
                        Toolbar()
                        content()
                    }
                }
            }
        }
    }
}
