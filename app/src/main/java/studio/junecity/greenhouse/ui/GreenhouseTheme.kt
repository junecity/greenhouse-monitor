package studio.junecity.greenhouse.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

internal val greenhouseColors = with(DashboardTokens) {
    darkColorScheme(
        primary = Amber, onPrimary = Background,
        primaryContainer = PanelRaised, onPrimaryContainer = AmberBright,
        inversePrimary = AmberDark,
        secondary = Amber, onSecondary = Background,
        secondaryContainer = Amber, onSecondaryContainer = Background,
        tertiary = AmberBright, onTertiary = Background,
        tertiaryContainer = PanelRaised, onTertiaryContainer = AmberBright,
        primaryFixed = AmberBright, primaryFixedDim = Amber,
        onPrimaryFixed = Background, onPrimaryFixedVariant = Panel,
        secondaryFixed = AmberBright, secondaryFixedDim = Amber,
        onSecondaryFixed = Background, onSecondaryFixedVariant = Panel,
        tertiaryFixed = AmberBright, tertiaryFixedDim = Amber,
        onTertiaryFixed = Background, onTertiaryFixedVariant = Panel,
        background = Background, onBackground = White,
        surface = Panel, onSurface = White, surfaceTint = Amber,
        surfaceVariant = PanelRaised, onSurfaceVariant = Muted,
        surfaceDim = Background, surfaceBright = PanelRaised,
        surfaceContainerLowest = BackgroundDeep, surfaceContainerLow = Panel,
        surfaceContainer = Panel, surfaceContainerHigh = PanelRaised,
        surfaceContainerHighest = PanelRaised, inverseSurface = White, inverseOnSurface = Background,
        outline = MutedDark, outlineVariant = PanelEdge
    )
}

internal fun ComponentActivity.setGreenhouseContent(content: @Composable () -> Unit) {
    setContent {
        MaterialTheme(colorScheme = greenhouseColors) {
            CompositionLocalProvider(LocalContentColor provides greenhouseColors.onBackground, content = content)
        }
    }
}
