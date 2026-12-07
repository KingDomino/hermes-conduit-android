package app.conduit.android.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Colors copied from /tmp/hc/Conduit/Theme.swift (iOS), dark-mode values.
 * Dark theme is the default on Android (matches iOS default appearance).
 */
object ConduitColors {
    // Backgrounds
    val Background = Color(0xFF0B0D12)        // 0.045,0.052,0.072
    val Surface = Color(0xFF1C1C1E)           // secondarySystemBackground dark
    val SurfaceVariant = Color(0xFF2C2C2E)

    // Accent (amber default)
    val Accent = Color(0xFFE0AA47)           // 0.88,0.67,0.28
    val AccentSoft = Color(0xFFFACF7A)       // 0.98,0.83,0.48
    val Aura = Color(0xFF6194FA)             // 0.38,0.58,0.98

    // Status
    val Attention = Color(0xFFF5A63D)        // 0.96,0.65,0.24
    val Success = Color(0xFF61CD80)          // 0.38,0.80,0.50
    val Scheduled = Color(0xFFAB8FFA)        // 0.67,0.56,0.98
    val Voice = Color(0xFFBD87FA)            // 0.74,0.53,0.98

    // Text
    val TextPrimary = Color(0xFFF5F5F7)
    val TextSecondary = Color(0xFF8E8E93)
    val TextTertiary = Color(0xFF48484A)

    // User bubble gradient stops: the light-mode accent, in dark mode too
    // (Theme.swift bubbleColor 0.55,0.37,0.13; the shade is *0.8).
    val UserBubble = Color(0xFF8C5E21)        // accent bubbleColor
    val UserBubbleShade = Color(0xFF704A1A)   // *0.8
}