package app.conduit.android.proto

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plan 2 Task 2.6 slice A: rich cards as Hermes' `conduit_show` sends them
 * (iOS `Cards/RichCard.swift`, `RichCardSchema.swift`).
 */
class CardsTest {

    private fun tool(
        output: String? = null,
        input: String? = null,
        name: String = "conduit_show",
        done: Boolean = true,
    ) = ToolStep(id = "tool-1", name = name, input = input, output = output, done = done)

    private fun parse(vararg cards: String): List<RichCard> =
        Cards.cards(Json.parseToJsonElement("[${cards.joinToString(",")}]"))

    // --- Failing-test-first: an unusable card falls back to the step row ---

    @Test
    fun `badCardFallsBackToText`() {
        // Not JSON at all.
        assertNull(Cards.boardFor(tool(output = "not json at all")))
        // A JSON string that doesn't parse.
        assertNull(Cards.boardFor(tool(output = """{"ok":true,"cards":"{oops"}""")))
        // An unknown kind.
        assertNull(Cards.boardFor(tool(output = """{"ok":true,"cards":[{"type":"mystery","title":"x"}]}""")))
        // A known kind missing the part it needs.
        assertNull(Cards.boardFor(tool(output = """{"ok":true,"cards":[{"type":"place"}]}""")))
        assertNull(Cards.boardFor(tool(output = """{"ok":true,"cards":[{"type":"callout","callout":{}}]}""")))
        // Not a conduit_show row, and not a finished one.
        assertNull(Cards.boardFor(tool(name = "read_file", output = """{"ok":true,"cards":[{"type":"callout","callout":{"text":"Hi"}}]}""")))
        assertNull(Cards.boardFor(tool(done = false, output = """{"ok":true,"cards":[{"type":"callout","callout":{"text":"Hi"}}]}""")))
        // Nothing at all.
        assertNull(Cards.boardFor(tool(output = null)))
        // A bad card among good ones is left out; the rest of the board draws.
        val board = Cards.boardFor(
            tool(output = """{"ok":true,"cards":[{"type":"callout","callout":{"text":"Hi"}},{"type":"callout"}]}"""),
        )
        assertNotNull(board)
        assertEquals(1, board!!.cards.size)
    }

    // --- map ---

    @Test
    fun `map card reads its places and route`() {
        val board = Cards.boardFor(
            tool(
                output = """
                {"ok":true,"cards":[{"type":"MAP","title":"Coffee","places":[
                  {"name":"One","address":"1 St","lat":51.5,"lon":-0.1,
                   "rating":{"value":4.6,"count":120,"source":"Google"},
                   "price":{"text":"$$","source":"Yelp"},
                   "hours":{"text":"Open until 22:00","source":"Site"},
                   "note":"Try the flat white"},
                  {"name":"Two","lat":52.0,"lon":-1.0,
                   "photo":{"url":"http://example.test/p.jpg","source":"Site"}}],
                 "route":{"to":1,"mode":"walking"}}]}
                """.trimIndent(),
            ),
        )
        assertNotNull(board)
        val card = board!!.cards.single() as MapCard
        assertEquals("Coffee", card.title)
        assertEquals(2, card.places.size)
        val one = card.places[0]
        assertEquals("One", one.name)
        assertEquals(51.5, one.latitude!!, 0.0)
        assertEquals(4.6, one.rating!!.value, 0.0)
        assertEquals(120, one.rating!!.count)
        assertEquals("Yelp", one.price!!.source)
        assertEquals("Open until 22:00", one.hours!!.text)
        assertEquals("Try the flat white", one.note)
        // The phone loads photos over https only.
        assertNull(card.places[1].photo)
        assertEquals(1, card.route!!.to)
        assertNull(card.route!!.from)
        assertEquals(TravelMode.Walking, card.route!!.mode)
    }

    @Test
    fun `a place card keeps its first place and no source`() {
        val board = Cards.boardFor(
            tool(
                output = """
                {"ok":true,"cards":[{"type":"place","title":"Lunch","source":{"name":"Hermes"},"places":[
                  {"name":"One","address":"1 St"},{"name":"Two","address":"2 St"}]}]}
                """.trimIndent(),
            ),
        )
        val card = board!!.cards.single() as PlaceCard
        assertEquals("Lunch", card.title)
        assertNull(card.source)
        assertEquals(1, card.places.size)
        assertEquals("One", card.places.single().name)
    }

    @Test
    fun `places card reads its places`() {
        val card = parse(
            """{"type":"places","title":"Dinner","places":[{"name":"A","address":"1"},{"name":"B","rating":{"value":3.2,"source":"Yelp"}}]}""",
        ).single() as PlacesCard
        assertEquals("Dinner", card.title)
        assertEquals(listOf("A", "B"), card.places.map { it.name })
        assertEquals("Yelp", card.places[1].rating!!.source)
    }

    @Test
    fun `a route naming a missing place is dropped`() {
        val card = parse(
            """{"type":"map","places":[{"name":"A"},{"name":"B"}],"route":{"to":5}}""",
        ).single() as MapCard
        assertNull(card.route)
    }

    // --- contact ---

    @Test
    fun `contact card checks phones emails and messages`() {
        val card = parse(
            """
            {"type":"contact","title":"People","source":{"name":"Hermes","url":"https://example.test"},
             "people":[
              {"name":"Ada Lovelace","detail":"Engineer","phone":"+44 20 7946 0018","email":"ada@example.com",
               "message":"Hello","url":"https://example.test/ada","address":"1 St","note":"Met at a talk",
               "photo":{"url":"https://example.test/a.jpg","source":"Site","page_url":"https://example.test/post"}},
              {"name":"Bad","phone":"call me","message":"Dropped"},
              {"phone":"123"}]}
            """.trimIndent(),
        ).single() as ContactCard
        assertEquals("Hermes", card.source!!.name)
        assertEquals(2, card.people.size)
        val ada = card.people[0]
        assertEquals("+44 20 7946 0018", ada.phone)
        assertEquals("ada@example.com", ada.email)
        assertEquals("Hello", ada.message)
        assertEquals("+442079460018", ada.dialable)
        assertEquals("+442079460018", ada.textRecipient)
        assertEquals("https://example.test/a.jpg", ada.photo!!.url)
        val bad = card.people[1]
        assertNull(bad.phone)
        // A text needs a number or an email to go to.
        assertNull(bad.message)
    }

    // --- status ---

    @Test
    fun `status card reads its phase progress and milestones`() {
        val card = parse(
            """
            {"type":"status","title":"Order","status":{"state":"Out for delivery","progress":0.6,
             "detail":"Two stops away","eta":"14:20","milestones":[{"label":"Packed","done":true},{"label":"Shipped"}]}}
            """.trimIndent(),
        ).single() as StatusCard
        assertEquals("Out for delivery", card.status.state)
        assertEquals(CardStatusPhase.Active, card.status.phase)
        assertEquals(0.6, card.status.progress!!, 0.0)
        assertEquals("14:20", card.status.eta)
        assertEquals(2, card.status.milestones.size)
        assertTrue(card.status.milestones[0].done)
        assertFalse(card.status.milestones[1].done)
        assertEquals(0.6, card.status.shownProgress!!, 0.0)
    }

    @Test
    fun `status phase matches without regard to case and a done bar is full`() {
        val card = parse(
            """{"type":"status","status":{"state":"Done","phase":"DONE","progress":1.7}}""",
        ).single() as StatusCard
        assertEquals(CardStatusPhase.Done, card.status.phase)
        assertNull(card.status.progress)
        assertNull(card.status.shownProgress)
    }

    // --- callout ---

    @Test
    fun `callout card reads its text and tone`() {
        val note = parse("""{"type":"callout","callout":{"text":"Wear a coat"}}""").single() as CalloutCard
        assertEquals("Wear a coat", note.callout.text)
        assertEquals(CardCalloutTone.Note, note.callout.tone)
        val warning = parse("""{"type":"callout","callout":{"text":"Careful","tone":"WARNING"}}""").single() as CalloutCard
        assertEquals(CardCalloutTone.Warning, warning.callout.tone)
    }

    // --- arrival ---

    @Test
    fun `cards are opened from a wrapper and a JSON string`() {
        val wrapped = Cards.boardFor(
            tool(output = """{"ok":true,"cards":[[{"type":"callout","callout":{"text":"Hi"}}]]}"""),
        )
        assertEquals("Hi", (wrapped!!.cards.single() as CalloutCard).callout.text)

        val string = Cards.boardFor(
            tool(output = """{"ok":true,"cards":"[{\"type\":\"callout\",\"callout\":{\"text\":\"Hi\"}}]"}"""),
        )
        assertEquals("Hi", (string!!.cards.single() as CalloutCard).callout.text)
    }

    @Test
    fun `a finished answer without cards falls back to the call's arguments`() {
        val board = Cards.boardFor(
            tool(
                input = """{"cards":[{"type":"callout","callout":{"text":"From args"}}]}""",
                output = """{"ok":true}""",
            ),
        )
        assertEquals("From args", (board!!.cards.single() as CalloutCard).callout.text)
    }

    @Test
    fun `a board it cannot draw every card of shows its Markdown`() {
        val board = Cards.boardFor(
            tool(
                output = """
                {"ok":true,"cards":[{"type":"mystery"}],"markdown":"## Hello","layout":"tabs"}
                """.trimIndent(),
            ),
        )
        assertNotNull(board)
        assertTrue(board!!.cards.isEmpty())
        assertEquals("## Hello", board.markdown)
        assertFalse(board.tabs)
    }

    @Test
    fun `tabs layout needs more than one card`() {
        val two = Cards.boardFor(
            tool(
                output = """
                {"layout":"tabs","cards":[
                 {"type":"callout","title":"A","callout":{"text":"One"}},
                 {"type":"callout","title":"B","callout":{"text":"Two"}}]}
                """.trimIndent(),
            ),
        )
        assertTrue(two!!.tabs)
        val one = Cards.boardFor(
            tool(output = """{"layout":"tabs","cards":[{"type":"callout","title":"A","callout":{"text":"One"}}]}"""),
        )
        assertFalse(one!!.tabs)
    }

    @Test
    fun `follow ups drop commands and duplicates`() {
        val board = Cards.boardFor(
            tool(
                output = """
                {"cards":[{"type":"callout","callout":{"text":"Hi"}}],
                 "next":["Ask one","/command","Ask one","use `x`","Ask two"]}
                """.trimIndent(),
            ),
        )
        assertEquals(listOf("Ask one", "Ask two"), board!!.followUps)
    }

    // --- live cards ---

    @Test
    fun `a repeated live name is kept on the first card only`() {
        val cards = parse(
            """{"type":"status","live":"deploy","status":{"state":"Building"}}""",
            """{"type":"status","live":"deploy","status":{"state":"Built"}}""",
        )
        assertEquals("deploy", cards[0].live)
        assertNull(cards[1].live)
    }

    @Test
    fun `a later row with the same live name replaces an earlier one`() {
        val first = ChatMessage(
            id = "m1",
            role = Role.Assistant,
            text = "",
            tools = listOf(tool(output = """{"ok":true,"cards":[{"type":"status","live":"deploy","status":{"state":"Building"}}]}""")),
        )
        val second = ChatMessage(
            id = "m2",
            role = Role.Assistant,
            text = "",
            tools = listOf(tool(output = """{"ok":true,"cards":[{"type":"status","live":"deploy","status":{"state":"Done","phase":"done"}}]}""")),
        )
        val latest = Cards.latestLiveRows(listOf(first, second))
        assertEquals("m2", latest["deploy"])
        assertTrue(Cards.current(Cards.boardFor(first.tools.single())!!.cards, first.id, latest).isEmpty())
        val now = Cards.current(Cards.boardFor(second.tools.single())!!.cards, second.id, latest)
        assertEquals("Done", (now.single() as StatusCard).status.state)
    }

    @Test
    fun `a card with no live name is never replaced`() {
        val cards = parse("""{"type":"callout","callout":{"text":"Hi"}}""")
        assertEquals(1, Cards.current(cards, "any", mapOf("deploy" to "m2")).size)
    }
}
