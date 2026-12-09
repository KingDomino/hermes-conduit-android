package app.conduit.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Dropping a portrait on Bots Home. */
class BotDropTest {
    private val bounds = mapOf(
        BotDrop.botKey("a") to DragBounds(0f, 0f, 100f, 100f),
        BotDrop.botKey("b") to DragBounds(100f, 0f, 200f, 100f),
        BotDrop.headingKey("work") to DragBounds(0f, 100f, 200f, 140f),
    )

    @Test
    fun `the tile under the finger is the target, never the dragged one`() {
        assertEquals("b:b", BotDrop.targetKey(bounds, 150f, 50f, "a"))
        assertNull(BotDrop.targetKey(bounds, 50f, 50f, "a"))
        assertEquals("h:work", BotDrop.targetKey(bounds, 50f, 120f, "a"))
        assertNull(BotDrop.targetKey(bounds, 500f, 500f, "a"))
        assertNull(BotDrop.targetKey(bounds, 200f, 50f, "a"))
    }

    @Test
    fun `a key reads as a move before a bot or a filing under a heading`() {
        assertEquals(BotDrop.Before("b"), BotDrop.of("b:b"))
        assertEquals(BotDrop.File("work"), BotDrop.of("h:work"))
        assertNull(BotDrop.of(null))
        assertNull(BotDrop.of("x:y"))
    }

    @Test
    fun `a heading files under its own name and Other under none`() {
        val sections = listOf(BotCategorySection("Work", listOf(1)), BotCategorySection(null, listOf(2)))
        assertEquals(true to "Work", BotDrop.categoryFor("work", sections))
        assertEquals(true to null, BotDrop.categoryFor(BotCategories.OTHER_KEY, sections))
        assertEquals(false to null, BotDrop.categoryFor("zzz", sections))
        assertEquals(false to null, BotDrop.categoryFor("work", null))
    }
}
