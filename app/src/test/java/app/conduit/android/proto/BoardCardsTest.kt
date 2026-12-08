package app.conduit.android.proto

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plan 2 Task 2.6 slice B: the board kinds (iOS
 * `Cards/RichBoardCard.swift`, `RichBoardCardViews.swift`,
 * `RichChecklistMemory.swift`, rules in `RichCardSchema.swift`).
 */
class BoardCardsTest {

    private fun parse(vararg cards: String): List<RichCard> =
        Cards.cards(Json.parseToJsonElement("[${cards.joinToString(",")}]"))

    private fun card(json: String): RichCard = parse(json).single()

    private fun tool(output: String) =
        ToolStep(id = "tool-1", name = "conduit_show", input = null, output = output, done = true)

    // --- table ---

    @Test
    fun `table card checks a cell per column and prepares cells`() {
        val card = card(
            """
            {"type":"table","title":"Plans","table":{"columns":["Plan","Price",5],
             "rows":[["Pro","$1.2M",3],["","4.5%",null],["Short"]]}}
            """.trimIndent(),
        ) as TableCard
        assertEquals(listOf("Plan", "Price", "5"), card.table.columns)
        // A row with a cell missing is left out; blanks and numbers become text.
        assertEquals(2, card.table.rows.size)
        assertEquals(listOf("Pro", "$1.2M", "3"), card.table.rows[0])
        assertEquals(CardTable.blankCell, card.table.rows[1][0])
        assertEquals(CardTable.blankCell, card.table.rows[1][2])
    }

    @Test
    fun `a table with no full row is dropped`() {
        assertNull(Cards.boardFor(tool("""{"ok":true,"cards":[{"type":"table","table":{"columns":["A"],"rows":[["1","2"]]}}]}""")))
        assertNull(Cards.boardFor(tool("""{"ok":true,"cards":[{"type":"table","table":{"columns":[],"rows":[[]]}}]}""")))
    }

    @Test
    fun `table sorts numbers by value and text by language`() {
        assertEquals(1.2e6, CardTable.sortNumber("$1.2M")!!, 0.0)
        assertEquals(4.5, CardTable.sortNumber("4.5%")!!, 0.0)
        assertEquals(1250.0, CardTable.sortNumber("1,250 kg")!!, 0.0)
        assertEquals(-4.5e6, CardTable.sortNumber("-$4.5M")!!, 0.0)
        assertEquals(-4.5e6, CardTable.sortNumber("($4.5M)")!!, 0.0)
        assertEquals(950_000.0, CardTable.sortNumber("950K")!!, 0.0)
        assertEquals(512e9, CardTable.sortNumber("512GB")!!, 0.0)
        assertEquals(3.0, CardTable.sortNumber("3 kg")!!, 0.0)
        assertEquals(980.0, CardTable.sortNumber("980,00")!!, 0.0)
        assertEquals(1250.5, CardTable.sortNumber("1.250,5")!!, 0.0)
        // A letter before the first number, or another number after it, is text.
        assertNull(CardTable.sortNumber("Nov 3"))
        assertNull(CardTable.sortNumber("2026-11-03"))
        assertNull(CardTable.sortNumber("—"))
    }

    @Test
    fun `a numeric column sorts by value with blanks last and ties kept`() {
        val table = CardTable(
            columns = listOf("Name", "Price"),
            rows = listOf(
                listOf("B", "$2M"),
                listOf("A", CardTable.blankCell),
                listOf("C", "$1.2M"),
                listOf("D", "950K"),
            ),
        )
        assertTrue(table.isNumeric(1))
        assertFalse(table.isNumeric(0))
        assertEquals(
            listOf("D", "C", "B", "A"),
            table.sorted(by = 1, ascending = true).map { it[0] },
        )
        assertEquals(
            listOf("B", "C", "D", "A"),
            table.sorted(by = 1, ascending = false).map { it[0] },
        )
        // A sort naming a column this table lacks leaves it as it was.
        assertEquals(table.rows, table.sorted(by = 5, ascending = true))
    }

    // --- timeline ---

    @Test
    fun `timeline card reads days and their stops`() {
        val card = card(
            """
            {"type":"timeline","source":{"name":"Hermes"},"timeline":[
             {"label":"Day 1","title":"Arrive","stops":[
               {"time":"09:00","text":"Drive up","place":"Glacier Point, Yosemite","note":"Park early"},
               {"text":"Lunch"}]},
             {"label":"Day 2","stops":[]},
             {"title":"No label","stops":[{"text":"x"}]}]}
            """.trimIndent(),
        ) as TimelineCard
        assertEquals(1, card.timeline.size)
        val day = card.timeline.single()
        assertEquals("Day 1", day.label)
        assertEquals("Arrive", day.title)
        assertEquals(2, day.stops.size)
        assertEquals("Glacier Point, Yosemite", day.stops[0].place)
        assertEquals("Park early", day.stops[0].note)
        assertNull(day.stops[1].time)
    }

    @Test
    fun `a timeline needs a stop in a labelled day`() {
        assertNull(Cards.boardFor(tool("""{"ok":true,"cards":[{"type":"timeline","timeline":[]}]}""")))
        assertNull(Cards.boardFor(tool("""{"ok":true,"cards":[{"type":"timeline","timeline":[{"label":"Day","stops":[]}]}]}""")))
    }

    // --- checklist ---

    @Test
    fun `checklist keeps one item per text`() {
        val card = card(
            """
            {"type":"checklist","title":"Packing","live":"packing","checklist":[
             {"text":"Socks","group":"Clothes"},{"text":"socks","group":"Other"},{"text":"Passport"}]}
            """.trimIndent(),
        ) as ChecklistCard
        assertEquals("packing", card.live)
        assertEquals(2, card.checklist.size)
        assertEquals("Socks", card.checklist[0].text)
        assertEquals("Clothes", card.checklist[0].group)
        assertEquals("Passport", card.checklist[1].text)
        assertEquals("packing", ChecklistKey.of(card))
    }

    @Test
    fun `a checklist key falls back to its title then its kind`() {
        val titled = card("""{"type":"checklist","title":"Packing","checklist":[{"text":"Socks"}]}""") as ChecklistCard
        assertEquals("packing", ChecklistKey.of(titled))
        val plain = card("""{"type":"checklist","checklist":[{"text":"Socks"}]}""") as ChecklistCard
        assertEquals("checklist", ChecklistKey.of(plain))
    }

    // --- list ---

    @Test
    fun `list card reads items links photos and ranking`() {
        val card = card(
            """
            {"type":"list","title":"Companies","ranked":true,"list":[
             {"title":"A","detail":"Big","value":"$2.9T","url":"https://example.test/a",
              "photo":{"url":"https://example.test/a.jpg","source":"Site"}},
             {"title":"B","url":"javascript:alert(1)","photo":{"url":"http://example.test/b.jpg","source":"Site"}},
             {"detail":"No title"}]}
            """.trimIndent(),
        ) as ListCard
        assertTrue(card.ranked)
        assertEquals(2, card.list.size)
        assertEquals("$2.9T", card.list[0].value)
        assertEquals("https://example.test/a.jpg", card.list[0].photo!!.url)
        assertNull(card.list[1].url)
        // The phone loads photos over https only.
        assertNull(card.list[1].photo)
    }

    @Test
    fun `a list needs an item with a title`() {
        assertNull(Cards.boardFor(tool("""{"ok":true,"cards":[{"type":"list","list":[{"detail":"x"}]}]}""")))
    }

    // --- progress ---

    @Test
    fun `progress card reads goals and fractions`() {
        val card = card(
            """
            {"type":"progress","source":{"name":"Hermes"},"progress":[
             {"label":"Savings","value":1250,"goal":5000,"unit":"USD"},
             {"label":"Over","value":12,"goal":10},
             {"label":"No goal","value":1},{"label":"Negative","value":-1,"goal":10}]}
            """.trimIndent(),
        ) as ProgressCard
        assertEquals(2, card.progress.size)
        val savings = card.progress[0]
        assertEquals(1250.0, savings.value, 0.0)
        assertEquals(5000.0, savings.goal, 0.0)
        assertEquals("USD", savings.unit)
        assertEquals(0.25, savings.fraction, 0.0)
        // A goal passed is full.
        assertEquals(1.0, card.progress[1].fraction, 0.0)
    }

    @Test
    fun `a progress card needs a goal above zero`() {
        assertNull(Cards.boardFor(tool("""{"ok":true,"cards":[{"type":"progress","progress":[{"label":"A","value":1,"goal":0}]}]}""")))
        assertNull(Cards.boardFor(tool("""{"ok":true,"cards":[{"type":"progress","progress":[]}]}""")))
    }

    @Test
    fun `a board draws the new kinds beside the old ones`() {
        val board = Cards.boardFor(
            tool(
                """
                {"ok":true,"cards":[
                 {"type":"stats","stats":[{"label":"A","value":"1"}]},
                 {"type":"progress","progress":[{"label":"B","value":1,"goal":2}]},
                 {"type":"callout","callout":{"text":"Hi"}}]}
                """.trimIndent(),
            ),
        )
        assertNotNull(board)
        assertEquals(3, board!!.cards.size)
        assertTrue(board.cards[0] is StatsCard)
        assertTrue(board.cards[1] is ProgressCard)
    }
}
