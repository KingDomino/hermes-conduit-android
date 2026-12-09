package app.conduit.android.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Colors copied from /tmp/hc/Conduit/Theme.swift (iOS). Dark is the default;
 * the light values are iOS's light-mode ones. Each color reads
 * [AppearanceSettings] (Compose state), so a new theme or accent redraws
 * whatever read it while composing.
 */
object ConduitColors {
    private val dark: Boolean get() = AppearanceSettings.isDark

    // Backgrounds
    val Background: Color get() = if (dark) Color(0xFF0B0D12) else Color(0xFFFFFFFF)   // systemBackground
    val Surface: Color get() = if (dark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)      // secondarySystemBackground
    val SurfaceVariant: Color get() = if (dark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)

    /** A quiet fill or hairline over the backdrop: white in dark mode, black in light (iOS `.white.opacity` on glass). */
    fun overlay(alpha: Float): Color = if (dark) Color.White.copy(alpha = alpha) else Color.Black.copy(alpha = alpha)

    // Accent (amber by default; Settings > Appearance picks another)
    val Accent: Color get() = AppearanceSettings.accent.color(dark)
    val AccentSoft: Color get() = AppearanceSettings.accent.softColor(dark)
    val Aura = Color(0xFF6194FA)             // 0.38,0.58,0.98

    // Status
    val Attention: Color get() = if (dark) Color(0xFFF5A63D) else Color(0xFFBD6B0A)
    val Success: Color get() = if (dark) Color(0xFF61CD80) else Color(0xFF218745)
    val Scheduled: Color get() = if (dark) Color(0xFFAB8FFA) else Color(0xFF7052CC)
    val Voice: Color get() = if (dark) Color(0xFFBD87FA) else Color(0xFF824FD1)

    // Text
    val TextPrimary: Color get() = if (dark) Color(0xFFF5F5F7) else Color(0xFF000000)
    val TextSecondary: Color get() = if (dark) Color(0xFF8E8E93) else Color(0xFF6C6C70)
    val TextTertiary: Color get() = if (dark) Color(0xFF48484A) else Color(0xFFC7C7CC)

    // User bubble gradient stops: the light-mode accent, in dark mode too
    // (Theme.swift bubbleColor; the shade is *0.8).
    val UserBubble: Color get() = AppearanceSettings.accent.color(false)
    val UserBubbleShade: Color
        get() {
            val c = UserBubble
            return Color(c.red * 0.8f, c.green * 0.8f, c.blue * 0.8f, 1f)
        }
}
