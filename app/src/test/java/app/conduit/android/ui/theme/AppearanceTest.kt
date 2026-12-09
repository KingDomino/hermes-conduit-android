package app.conduit.android.ui.theme

import androidx.compose.ui.graphics.Color
import app.conduit.android.ui.markColor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** Settings > Appearance: theme and accent, after iOS Theme.swift. */
class AppearanceTest {

    @After
    fun reset() {
        AppearanceSettings.apply(ThemePreference.DARK, AccentChoice.AMBER)
        AppearanceSettings.systemDark = true
    }

    @Test
    fun `unknown or missing keys fall back to dark amber`() {
        assertEquals(ThemePreference.DARK, ThemePreference.fromKey(null))
        assertEquals(ThemePreference.DARK, ThemePreference.fromKey("sepia"))
        assertEquals(AccentChoice.AMBER, AccentChoice.fromKey(null))
        assertEquals(AccentChoice.AMBER, AccentChoice.fromKey("#E0604F"))
        assertEquals(ThemePreference.SYSTEM, ThemePreference.fromKey("system"))
        assertEquals(AccentChoice.PINK, AccentChoice.fromKey("pink"))
    }

    @Test
    fun `the default look is the original dark amber one`() {
        assertEquals(Color(0xFF0B0D12), ConduitColors.Background)
        assertEquals(Color(0xFFE0AA47), ConduitColors.Accent)
        assertEquals(Color(0xFFFACF7A), ConduitColors.AccentSoft)
        assertEquals(Color(0xFFF5F5F7), ConduitColors.TextPrimary)
        assertEquals(Color(0xFF8E8E93), ConduitColors.TextSecondary)
    }

    @Test
    fun `light theme swaps the backgrounds, text and status colors`() {
        AppearanceSettings.apply(ThemePreference.LIGHT, AccentChoice.AMBER)
        assertEquals(Color(0xFFFFFFFF), ConduitColors.Background)
        assertEquals(Color(0xFFF2F2F7), ConduitColors.Surface)
        assertEquals(Color(0xFF000000), ConduitColors.TextPrimary)
        assertEquals(Color(0xFF8C5E21), ConduitColors.Accent)
        assertNotEquals(Color(0xFF61CD80), ConduitColors.Success)
    }

    @Test
    fun `system theme follows the device`() {
        AppearanceSettings.apply(ThemePreference.SYSTEM, AccentChoice.AMBER)
        AppearanceSettings.systemDark = true
        assertEquals(Color(0xFF0B0D12), ConduitColors.Background)
        AppearanceSettings.systemDark = false
        assertEquals(Color(0xFFFFFFFF), ConduitColors.Background)
    }

    @Test
    fun `the accent pick recolors highlights and the sent bubble`() {
        AppearanceSettings.apply(ThemePreference.DARK, AccentChoice.BLUE)
        assertEquals(Color(0xFF5494FA), ConduitColors.Accent)
        // The bubble carries white text, so it takes the light-mode accent in dark mode too.
        assertEquals(Color(0xFF1F5CCC), ConduitColors.UserBubble)
        val shade = ConduitColors.UserBubbleShade
        assertEquals(ConduitColors.UserBubble.red * 0.8f, shade.red, 0.001f)
        assertEquals(1f, shade.alpha, 0f)
    }

    @Test
    fun `overlay is white on dark and black on light`() {
        assertEquals(Color.White.copy(alpha = 0.05f), ConduitColors.overlay(0.05f))
        AppearanceSettings.apply(ThemePreference.LIGHT, AccentChoice.AMBER)
        assertEquals(Color.Black.copy(alpha = 0.05f), ConduitColors.overlay(0.05f))
    }

    @Test
    fun `every sent bubble keeps white text readable`() {
        // iOS AccentContrastTests: the bubble accent against white holds WCAG AA (4.5:1).
        for (choice in AccentChoice.entries) {
            val l = relativeLuminance(choice.color(false))
            assertEquals("${choice.title} bubble contrast", true, 1.05 / (l + 0.05) >= 4.5)
        }
    }

    @Test
    fun `the mark on a swatch is black or white, whichever contrasts more`() {
        assertEquals(Color.Black, markColor(Color(0xFFFACF7A)))
        assertEquals(Color.White, markColor(Color(0xFF1F5CCC)))
    }

    private fun relativeLuminance(c: Color): Double {
        fun lin(v: Float): Double = if (v <= 0.03928f) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        return 0.2126 * lin(c.red) + 0.7152 * lin(c.green) + 0.0722 * lin(c.blue)
    }
}
