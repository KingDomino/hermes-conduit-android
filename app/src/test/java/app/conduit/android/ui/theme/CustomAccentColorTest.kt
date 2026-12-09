package app.conduit.android.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The custom accent's shades, after iOS AccentContrastTests. */
class CustomAccentColorTest {
    @Test
    fun `hex round trips and rejects anything else`() {
        val c = CustomAccentColor.fromHex("#E0604F")!!
        assertEquals("#E0604F", c.hex)
        assertEquals(CustomAccentColor.fromBytes(0xE0, 0x60, 0x4F), c)
        assertNull(CustomAccentColor.fromHex("amber"))
        assertNull(CustomAccentColor.fromHex("#12345"))
        assertNull(CustomAccentColor.fromHex("E0604F1"))
        assertNull(CustomAccentColor.fromHex("#GG0000"))
        assertNull(CustomAccentColor.fromHex(null))
    }

    @Test
    fun `every shade reads under WCAG AA whatever the pick`() {
        val picks = listOf(0x000000, 0xFFFFFF, 0xFFFF00, 0x00FFFF, 0xFF0000, 0x808080, 0x0000FF, 0xE0604F, 0xFFF3C4, 0x101010)
        for (v in picks) {
            val c = CustomAccentColor.fromBytes((v shr 16) and 255, (v shr 8) and 255, v and 255)
            assertTrue("dark ${c.hex}", CustomAccentColor.contrast(c.darkShade, CustomAccentColor.DARK_BACKDROP) >= 4.5)
            assertTrue("light ${c.hex}", CustomAccentColor.contrast(c.lightShade, CustomAccentColor.LIGHT_BACKDROP) >= 4.5)
            assertTrue("bubble ${c.hex}", CustomAccentColor.contrast(c.lightShade, CustomAccentColor.WHITE) >= 4.5)
        }
    }

    @Test
    fun `a pick that already reads is drawn as picked`() {
        // Mid blue: readable on dark already.
        val c = CustomAccentColor.fromBytes(0x54, 0x94, 0xFA)
        assertEquals(c.picked, c.darkShade)
    }

    @Test
    fun `storage reads presets, custom colours and falls back to amber`() {
        assertEquals(AccentChoice.TEAL, Accent.fromStorage("teal"))
        val custom = Accent.fromStorage("#336699")
        assertTrue(custom is CustomAccentColorPick)
        assertEquals("#336699", custom.storageValue)
        assertEquals(AccentChoice.AMBER, Accent.fromStorage("nonsense"))
        assertEquals(AccentChoice.AMBER, Accent.fromStorage(null))
        assertNotNull(BotFaceStyle.fromKey("circle"))
        assertEquals(BotFaceStyle.SQUIRCLE, BotFaceStyle.fromKey("zzz"))
    }
}
