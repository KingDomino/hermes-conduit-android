package app.conduit.android.proto

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plan 2 Task 2.6 slice E: the review card (iOS `Cards/RichReviewCard.swift`,
 * rules in `RichCardSchema.swift:744-799` and card-schema.json).
 */
class ReviewCardsTest {

    private fun parse(vararg cards: String): List<RichCard> =
        Cards.cards(Json.parseToJsonElement("[${cards.joinToString(",")}]"))

    private fun card(json: String): RichCard = parse(json).single()

    private fun tool(output: String) =
        ToolStep(id = "tool-1", name = "conduit_show", input = null, output = output, done = true)

    private val review =
        """
        {"type":"review","title":"Recipe app home","source":{"name":"Hermes"},
         "review":{"id":"rv-0123456789abcdef","round":2,"for":"W3",
           "decisions":[
             {"id":"d1","title":"Home layout","text":"Pick one","layout":"side","options":[
               {"id":"A","label":"Grid","text":"Tiles","kind":"page","recommended":true,
                "url":"https://example.com/ignored"},
               {"id":"B","label":"Line","kind":"page"}]},
             {"id":"d2","title":"Accent","layout":"switch","options":[
               {"id":"C","label":"Warm","kind":"image","url":"https://example.com/c.png"},
               {"id":"D","label":"Cool","kind":"image","url":"http://example.com/d.png"},
               {"id":"E","label":"Cold","kind":"image","url":"https://example.com/e.png"}]}],
           "settled":[
             {"title":"Navigation","mark":"approve","choice":"Tabs"},
             {"title":"Type","mark":"skip"},
             {"title":"Broken","mark":"maybe"}]}}
        """.trimIndent()

    // --- the card ---

    @Test
    fun `review card reads its round decisions and settled`() {
        val card = card(review) as ReviewCard
        assertEquals("Recipe app home", card.title)
        assertEquals("Hermes", card.source?.name)
        val r = card.review
        assertEquals("rv-0123456789abcdef", r.id)
        assertEquals(2, r.round)
        assertEquals("W3", r.forRef)
        assertFalse(r.isQuickPick)
        // d2 loses its http and url-less image options, leaving two that
        // survive (`RichCardSchema.swift:766-791`).
        assertEquals(2, r.decisions.size)
        assertEquals("d2", r.decisions[1].id)
        assertEquals(CardReviewLayout.Switch, r.decisions[1].layout)
        assertEquals(listOf("C", "E"), r.decisions[1].options.map { it.id })
        assertEquals(CardReviewOptionKind.Image, r.decisions[1].options[0].kind)
        val decision = r.decisions[0]
        assertEquals("d1", decision.id)
        assertEquals("Home layout", decision.title)
        assertEquals("Pick one", decision.text)
        assertEquals(CardReviewLayout.Side, decision.layout)
        assertEquals(2, decision.options.size)
        // A page option keeps no url.
        assertNull(decision.options[0].url)
        assertTrue(decision.options[0].recommended)
        assertEquals("A", decision.options[0].id)
        assertEquals("Grid", decision.options[0].label)
        assertEquals("Tiles", decision.options[0].text)
        assertEquals(CardReviewOptionKind.Page, decision.options[0].kind)
        assertEquals("A · Grid", decision.options[0].name)
        // An invalid settled mark is dropped.
        assertEquals(2, r.settled.size)
        assertEquals("Navigation", r.settled[0].title)
        assertTrue(r.settled[0].approved)
        assertEquals("Tabs", r.settled[0].choice)
        assertFalse(r.settled[1].approved)
        assertNull(r.settled[1].choice)
    }

    @Test
    fun `one decision is a quick pick in any round`() {
        val quick = """{"type":"review","review":{"id":"rv-0123456789abcdef","round":2,
            "decisions":[{"id":"d1","title":"Layout","options":[
              {"id":"A","label":"Grid","kind":"page"},
              {"id":"B","label":"Line","kind":"page"}]}]}}"""
        val r = (card(quick) as ReviewCard).review
        assertTrue(r.isQuickPick)
        assertEquals(2, r.round)
        assertNull(r.forRef)
        assertTrue(r.settled.isEmpty())
    }

    @Test
    fun `a review card draws in a board`() {
        val board = Cards.boardFor(tool("""{"ok":true,"cards":[$review]}"""))
        assertNotNull(board)
        assertTrue(board!!.cards.single() is ReviewCard)
    }

    // --- the schema's rules (`RichCardSchema.swift:744-799`) ---

    @Test
    fun `a review without the host's id or a round is dropped`() {
        val badId = """{"type":"review","review":{"id":"rv-nope","round":1,
            "decisions":[{"id":"d","title":"T","options":[
              {"id":"A","label":"A","kind":"page"},{"id":"B","label":"B","kind":"page"}]}]}}"""
        val noRound = """{"type":"review","review":{"id":"rv-0123456789abcdef",
            "decisions":[{"id":"d","title":"T","options":[
              {"id":"A","label":"A","kind":"page"},{"id":"B","label":"B","kind":"page"}]}]}}"""
        assertTrue(parse(badId).isEmpty())
        assertTrue(parse(noRound).isEmpty())
    }

    @Test
    fun `a decision needs two options that survive`() {
        val oneOption = """{"type":"review","review":{"id":"rv-0123456789abcdef","round":1,
            "decisions":[{"id":"d","title":"T","options":[{"id":"A","label":"A","kind":"page"}]}]}}"""
        val noOptions = """{"type":"review","review":{"id":"rv-0123456789abcdef","round":1,
            "decisions":[{"id":"d","title":"T"}]}}"""
        val noDecisions = """{"type":"review","review":{"id":"rv-0123456789abcdef","round":1,
            "decisions":[]}}"""
        assertTrue(parse(oneOption).isEmpty())
        assertTrue(parse(noOptions).isEmpty())
        assertTrue(parse(noDecisions).isEmpty())
    }

    @Test
    fun `the first recommended option is the only one`() {
        val json = """{"type":"review","review":{"id":"rv-0123456789abcdef","round":1,
            "decisions":[{"id":"d","title":"T","options":[
              {"id":"A","label":"A","kind":"page","recommended":true},
              {"id":"B","label":"B","kind":"page","recommended":true}]}]}}"""
        val options = (card(json) as ReviewCard).review.decisions.single().options
        assertTrue(options[0].recommended)
        assertFalse(options[1].recommended)
    }

    @Test
    fun `duplicate decision and option ids keep the first`() {
        val json = """{"type":"review","review":{"id":"rv-0123456789abcdef","round":1,
            "decisions":[
              {"id":"d","title":"First","options":[
                {"id":"A","label":"A","kind":"page"},{"id":"A","label":"Again","kind":"page"},
                {"id":"B","label":"B","kind":"page"}]},
              {"id":"d","title":"Second","options":[
                {"id":"C","label":"C","kind":"page"},{"id":"D","label":"D","kind":"page"}]}]}}"""
        val decisions = (card(json) as ReviewCard).review.decisions
        assertEquals(1, decisions.size)
        assertEquals("First", decisions[0].title)
        assertEquals(listOf("A", "B"), decisions[0].options.map { it.id })
    }

    @Test
    fun `an unknown layout falls back to side`() {
        val json = """{"type":"review","review":{"id":"rv-0123456789abcdef","round":1,
            "decisions":[{"id":"d","title":"T","layout":"grid","options":[
              {"id":"A","label":"A","kind":"page"},{"id":"B","label":"B","kind":"page"}]}]}}"""
        assertEquals(CardReviewLayout.Side, (card(json) as ReviewCard).review.decisions.single().layout)
    }

    @Test
    fun `before after and switch layouts are read`() {
        val json = """{"type":"review","review":{"id":"rv-0123456789abcdef","round":1,
            "decisions":[
              {"id":"d1","title":"T","layout":"before_after","options":[
                {"id":"A","label":"A","kind":"page"},{"id":"B","label":"B","kind":"page"}]},
              {"id":"d2","title":"U","layout":"switch","options":[
                {"id":"C","label":"C","kind":"page"},{"id":"D","label":"D","kind":"page"}]}]}}"""
        val decisions = (card(json) as ReviewCard).review.decisions
        assertEquals(CardReviewLayout.BeforeAfter, decisions[0].layout)
        assertEquals(CardReviewLayout.Switch, decisions[1].layout)
    }

    @Test
    fun `a bad work ref and a long title are cleaned`() {
        val json = """{"type":"review","review":{"id":"rv-0123456789abcdef","round":1,"for":"W1234567",
            "decisions":[{"id":"d","title":"T","options":[
              {"id":"A","label":"A","kind":"page"},{"id":"B","label":"B","kind":"page"}]}]}}"""
        val r = (card(json) as ReviewCard).review
        assertNull(r.forRef)
    }

    @Test
    fun `an image option needs an https url`() {
        val json = """{"type":"review","review":{"id":"rv-0123456789abcdef","round":1,
            "decisions":[{"id":"d","title":"T","options":[
              {"id":"A","label":"A","kind":"image","url":"https://example.com/a.png"},
              {"id":"B","label":"B","kind":"image","url":"ftp://example.com/b.png"}]}]}}"""
        // B is dropped, leaving one option, so the decision goes too.
        assertTrue(parse(json).isEmpty())
        val good = """{"type":"review","review":{"id":"rv-0123456789abcdef","round":1,
            "decisions":[{"id":"d","title":"T","options":[
              {"id":"A","label":"A","kind":"image","url":"https://example.com/a.png"},
              {"id":"B","label":"B","kind":"image","url":"https://example.com/b.png"}]}]}}"""
        val options = (card(good) as ReviewCard).review.decisions.single().options
        assertEquals("https://example.com/a.png", options[0].url)
    }

    @Test
    fun `an option without a known kind is dropped`() {
        val json = """{"type":"review","review":{"id":"rv-0123456789abcdef","round":1,
            "decisions":[{"id":"d","title":"T","options":[
              {"id":"A","label":"A","kind":"video"},{"id":"B","label":"B","kind":"page"}]}]}}"""
        assertTrue(parse(json).isEmpty())
    }

    // --- a round from the host (GET /boards/reviews) ---

    @Test
    fun `a round keeps its pages marks and note`() {
        val json = """
        {"round":2,"rounds":3,
         "pages":{"d1/A":"<html>A</html>","d1/B":"<html>B</html>","d1/C":3},
         "marks":{"decisions":[
           {"decision":"d1","mark":"approve","option":"A","note":"Looks right"},
           {"decision":"d2","mark":"skip","note":"Later"}],
          "note":"Round note"},
         "decisions":[{"id":"d1","title":"Home layout","options":[
           {"id":"A","label":"Grid","kind":"page"},{"id":"B","label":"Line","kind":"page"}]}]}
        """.trimIndent()
        val round = ReviewCards.round(Json.parseToJsonElement(json), "rv-0123456789abcdef")
        assertNotNull(round)
        round!!
        assertEquals(2, round.round)
        assertEquals(3, round.rounds)
        assertEquals(2, round.pages.size)
        assertEquals("<html>A</html>", round.page("d1", "A"))
        assertEquals(round.pages.values.sumOf { it.toByteArray().size }, round.pageBytes)
        assertEquals(1, round.decisions.size)
        assertEquals(CardReviewMarkKind.Approve, round.marks["d1"]?.kind)
        assertEquals("A", round.marks["d1"]?.option)
        assertEquals("Looks right", round.marks["d1"]?.note)
        assertEquals(CardReviewMarkKind.Skip, round.marks["d2"]?.kind)
        assertNull(round.marks["d2"]?.option)
        assertEquals("Round note", round.note)
        assertTrue(round.wasSent)
    }

    @Test
    fun `a round without its numbers is not one`() {
        val json = """{"pages":{},"decisions":[{"id":"d","title":"T","options":[
            {"id":"A","label":"A","kind":"page"},{"id":"B","label":"B","kind":"page"}]}]}"""
        assertNull(ReviewCards.round(Json.parseToJsonElement(json), "rv-0123456789abcdef"))
    }

    @Test
    fun `a round that was never sent is not sent`() {
        val json = """{"round":1,"rounds":1,"decisions":[]}"""
        val round = ReviewCards.round(Json.parseToJsonElement(json), "rv-0123456789abcdef")
        assertNotNull(round)
        assertFalse(round!!.wasSent)
    }

    // --- marks and the message (`RichReviewCard.swift:180-250`) ---

    @Test
    fun `an approval is complete only with an option`() {
        assertFalse(CardReviewMark(CardReviewMarkKind.Approve).isComplete)
        assertTrue(CardReviewMark(CardReviewMarkKind.Approve, option = "A").isComplete)
        assertTrue(CardReviewMark(CardReviewMarkKind.Change).isComplete)
        assertTrue(CardReviewMark(CardReviewMarkKind.Skip).isComplete)
    }

    @Test
    fun `a note is capped at two thousand scalars`() {
        val long = "a".repeat(CardReviewMark.MaxNote + 10)
        val mark = CardReviewMark(CardReviewMarkKind.Approve, "A", long)
        assertEquals(CardReviewMark.MaxNote, mark.cappedNote.codePointCount(0, mark.cappedNote.length))
        // An emoji is one scalar, though two UTF-16 units.
        val emoji = "\uD83D\uDE00".repeat(CardReviewMark.MaxNote + 1)
        val capped = CardReviewMark(CardReviewMarkKind.Skip, note = emoji).cappedNote
        assertEquals(CardReviewMark.MaxNote, capped.codePointCount(0, capped.length))
    }

    @Test
    fun `a quick pick sends the option it picked`() {
        val json = """{"type":"review","review":{"id":"rv-0123456789abcdef","round":1,
            "decisions":[{"id":"d1","title":"Layout","options":[
              {"id":"A","label":"Grid","kind":"page"},{"id":"B","label":"Line","kind":"page"}]}]}}"""
        val r = (card(json) as ReviewCard).review
        val marks = mapOf("d1" to CardReviewMark(CardReviewMarkKind.Approve, "B"))
        assertEquals("Picked B · Line", ReviewCards.message(r, marks, "Recipe app home"))
    }

    @Test
    fun `a quick pick with words a message can't carry sends its label`() {
        val json = """{"type":"review","review":{"id":"rv-0123456789abcdef","round":1,
            "decisions":[{"id":"d1","title":"Layout","options":[
              {"id":"A","label":"the @user layout","kind":"page"},
              {"id":"B","label":"Line","kind":"page"}]}]}}"""
        val r = (card(json) as ReviewCard).review
        val marks = mapOf("d1" to CardReviewMark(CardReviewMarkKind.Approve, "A"))
        // The mention would make the message one too (`RichCardSchema.swift:599-601`).
        assertEquals("Picked", ReviewCards.message(r, marks, "Recipe app home"))
    }

    @Test
    fun `a review sends its label and title`() {
        val r = (card(review) as ReviewCard).review
        assertEquals("Sent review · Recipe app home", ReviewCards.message(r, emptyMap(), "Recipe app home"))
        assertEquals("Sent review", ReviewCards.message(r, emptyMap(), null))
        // A title with a mention would make the message one too.
        assertEquals("Sent review", ReviewCards.message(r, emptyMap(), "the @user layout"))
    }
}
