package app.conduit.android.data

import app.conduit.android.proto.BotCategoryTag
import app.conduit.android.proto.BotProfile
import app.conduit.android.proto.BotRosterParse
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BotHomeLogicTest {

    @Test
    fun `search folds case and accents and matches the shown name too`() {
        val bot = BotProfile(name = "curie", botTitle = "Genix Lab · Qualidade (Curie)")
        assertTrue(BotSearch.matches(bot, "CURIE"))
        assertTrue(BotSearch.matches(bot, "qualid"))
        assertTrue(BotSearch.matches(BotProfile(name = "josé"), "jose"))
        assertFalse(BotSearch.matches(bot, "nope"))
        assertTrue(BotSearch.matches(bot, "   "))
    }

    @Test
    fun `search is offered from three bots`() {
        assertFalse(BotSearch.offered(2))
        assertTrue(BotSearch.offered(3))
        assertFalse(BotSearch.isActive("  "))
    }

    @Test
    fun `an order puts named bots first as named, the rest after as they came`() {
        val order = BotOrder(listOf("Beta", "alpha"))
        assertEquals(listOf("b", "a", "c", "d"), order.arrange(listOf("a", "c", "b", "d")) { if (it == "b") "beta" else it })
        assertEquals(listOf("x", "y"), BotOrder().arrange(listOf("x", "y")) { it })
    }

    @Test
    fun `an order drops duplicates in any case`() {
        assertEquals(listOf("A", "b"), BotOrder(listOf("A", "a", "", "b")).names)
    }

    @Test
    fun `moving a bot before another keeps unshown names in place`() {
        val order = BotOrder(listOf("a", "hidden", "b", "c"))
        val moved = order.moving("c", before = "a", shown = listOf("a", "b", "c"))
        assertEquals(listOf("c", "a", "hidden", "b"), moved.names)
        val toEnd = BotOrder().moving("a", before = null, shown = listOf("a", "b"))
        assertEquals(listOf("b", "a"), toEnd.names)
    }

    @Test
    fun `a category tag needs both its id and its name`() {
        fun tag(json: String) = BotCategories.tag(Json.parseToJsonElement(json).jsonObject)
        assertEquals(BotCategoryTag("s", "Biz"), tag("""{"sectionId":"s","sectionName":" Biz "}"""))
        assertNull(tag("""{"sectionId":"s"}"""))
        assertNull(tag("""{"sectionName":"Biz"}"""))
        assertNull(BotCategories.tag(null))
    }

    @Test
    fun `sections group by name in any case, in order, with Other last`() {
        val bots = listOf("a" to "Home", "b" to null, "c" to "business", "d" to "HOME", "e" to "Business")
        val sections = BotCategories.sections(bots, BotOrder(listOf("Business"))) { it.second }!!
        assertEquals(listOf("business", "Home", null), sections.map { it.name })
        assertEquals(listOf("c", "e"), sections[0].items.map { it.first })
        assertEquals(listOf("a", "d"), sections[1].items.map { it.first })
        assertEquals(listOf("b"), sections[2].items.map { it.first })
    }

    @Test
    fun `with no category at all there are no headings`() {
        assertNull(BotCategories.sections(listOf("a", "b"), BotOrder()) { null })
        assertNull(BotCategories.sections(listOf("a"), BotOrder()) { "  " })
    }

    @Test
    fun `a roster parse files bots by the category in their ui_meta`() {
        val snapshot = BotRosterParse.roster(
            Json.parseToJsonElement(
                """{"profiles":[
                    {"name":"a","ui_meta":{"hermes-bots":{"sectionId":"1","sectionName":"Work"}}},
                    {"name":"b"}]}""",
            ),
        )!!
        val sections = BotCategories.sections(snapshot.bots, BotOrder()) { it.category?.name }!!
        assertEquals(listOf("Work", null), sections.map { it.name })
    }
}
