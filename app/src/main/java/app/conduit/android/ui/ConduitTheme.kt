package app.conduit.android.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import app.conduit.android.ui.theme.ConduitColors

/**
 * Material 3 theme. Dark theme is the default (matches iOS). Dynamic color
 * is OFF: colors come from Conduit/Theme.swift.
 */
@Composable
fun ConduitTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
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
        )
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}