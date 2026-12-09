package app.conduit.android.ui

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalContext
import app.conduit.android.ui.theme.AppearanceSettings
import app.conduit.android.ui.theme.ConduitColors

/**
 * Material 3 theme. The theme (Dark, Light or System) and accent come from
 * Settings > Appearance ([AppearanceSettings]); dark amber is the default.
 * Dynamic color is OFF: colors come from Conduit/Theme.swift.
 */
@Composable
fun ConduitTheme(
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val system = isSystemInDarkTheme()
    LaunchedEffect(system) { AppearanceSettings.systemDark = system }
    // Read here so the scheme follows the pick; the colors read the same state.
    val darkTheme = when (AppearanceSettings.preference) {
        app.conduit.android.ui.theme.ThemePreference.DARK -> true
        app.conduit.android.ui.theme.ThemePreference.LIGHT -> false
        app.conduit.android.ui.theme.ThemePreference.SYSTEM -> system
    }
    // The system bars' icons follow the app's theme, not the phone's.
    val activity = LocalContext.current as? ComponentActivity
    SideEffect {
        activity?.enableEdgeToEdge(
            statusBarStyle = if (darkTheme) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = if (darkTheme) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
    }
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = ConduitColors.Accent,
            onPrimary = ConduitColors.Background,
            secondary = ConduitColors.AccentSoft,
            background = ConduitColors.Background,
            onBackground = ConduitColors.TextPrimary,
            surface = ConduitColors.Surface,
            onSurface = ConduitColors.TextPrimary,
            surfaceVariant = ConduitColors.SurfaceVariant,
            onSurfaceVariant = ConduitColors.TextSecondary,
            error = ConduitColors.Attention,
        )
    } else {
        lightColorScheme(
            primary = ConduitColors.Accent,
            onPrimary = ConduitColors.Background,
            secondary = ConduitColors.AccentSoft,
            background = ConduitColors.Background,
            onBackground = ConduitColors.TextPrimary,
            surface = ConduitColors.Surface,
            onSurface = ConduitColors.TextPrimary,
            surfaceVariant = ConduitColors.SurfaceVariant,
            onSurfaceVariant = ConduitColors.TextSecondary,
            error = ConduitColors.Attention,
        )
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}
