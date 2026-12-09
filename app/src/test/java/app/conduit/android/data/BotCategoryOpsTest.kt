package app.conduit.android.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Category management, after iOS BotCategories moving / renaming / refolding. */
class BotCategoryOpsTest {
    private val shown = listOf("Work", "Home", "Play")

    @Test
    fun `moving a heading later puts it before the one after its neighbour`() {
        val order = BotCategoryOps.moving(BotOrder(), "Work", 1, shown)
        assertEquals(listOf("Home", "Work", "Play"), order.arrange(shown) { it })
        val end = BotCategoryOps.moving(BotOrder(), "Home", 1, shown)
        assertEquals(listOf("Work", "Play", "Home"), end.arrange(shown) { it })
    }

    @Test
    fun `moving a heading earlier goes before its neighbour`() {
        val order = BotCategoryOps.moving(BotOrder(), "Play", -1, shown)
        assertEquals(listOf("Work", "Play", "Home"), order.arrange(shown) { it })
    }

    @Test
    fun `moving past either end or an unknown name changes nothing`() {
        val start = BotOrder(listOf("a"))
        assertEquals(start, BotCategoryOps.moving(start, "Work", -1, shown))
        assertEquals(start, BotCategoryOps.moving(start, "Play", 1, shown))
        assertEquals(start, BotCategoryOps.moving(start, "Nope", 1, shown))
        assertEquals(listOf("Home", "Work", "Play"), BotCategoryOps.moving(BotOrder(), "work", 1, shown).arrange(shown) { it })
    }

    @Test
    fun `renaming keeps the place and merging into an ordered name keeps that name's place`() {
        val order = BotOrder(listOf("Work", "Home", "Play"))
        assertEquals(listOf("Job", "Home", "Play"), BotCategoryOps.renaming(order, "work", "Job").names)
        assertEquals(listOf("home", "Play"), BotCategoryOps.renaming(order, "Work", "home").names)
        assertEquals(order, BotCategoryOps.renaming(order, "Missing", "X"))
    }

    @Test
    fun `refolding follows the new key and lists a merge once`() {
        assertEquals(setOf("job", "home"), BotCategoryOps.refolding(setOf("work", "home"), "Work", "Job"))
        assertEquals(setOf("home"), BotCategoryOps.refolding(setOf("work", "home"), "Work", "Home"))
        assertEquals(setOf("x"), BotCategoryOps.refolding(setOf("x"), "Work", "Job"))
    }

    @Test
    fun `toggling folds and unfolds by key`() {
        assertEquals(setOf("work"), BotCategoryOps.toggled(emptySet(), "work"))
        assertEquals(emptySet<String>(), BotCategoryOps.toggled(setOf("work"), "work"))
    }

    @Test
    fun `sections follow the category order and other stays last`() {
        val items = listOf("a" to "Work", "b" to "Home", "c" to null, "d" to "Work")
        val sections = BotCategories.sections(items, BotOrder(listOf("Home", "Work"))) { it.second }!!
        assertEquals(listOf("Home", "Work", null), sections.map { it.name })
        assertEquals(listOf("a", "d"), sections[1].items.map { it.first })
        assertEquals(listOf("Home", "Work"), BotCategoryOps.names(sections))
    }
}
