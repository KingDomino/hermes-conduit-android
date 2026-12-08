package app.conduit.android.proto

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plan 2 Task 2.6 slice D: the media card (iOS `Cards/RichMediaCard.swift:17-45`,
 * rules in `RichCardSchema.swift:439-452` and card-schema.json's `media`).
 */
class MediaCardsTest {

    private fun parse(vararg cards: String): List<RichCard> =
        Cards.cards(Json.parseToJsonElement("[${cards.joinToString(",")}]"))

    private fun card(json: String): RichCard = parse(json).single()

    private fun tool(output: String) =
        ToolStep(id = "tool-1", name = "conduit_show", input = null, output = output, done = true)

    private val pictures =
        """
        {"type":"media","title":"Photos from the walk","source":{"name":"Flickr","url":"https://flickr.com"},
         "media":[
           {"kind":"image","url":"https://live.staticflickr.com/1/a.jpg","title":"The bridge","by":"Ana",
            "caption":"Just after sunrise","duration":90,"artwork":"https://live.staticflickr.com/1/cover.jpg",
            "page":"https://flickr.com/photos/ana/1"},
           {"kind":"video","url":"https://cdn.example.com/clip.mp4","title":"Crossing","duration":125,
            "artwork":"https://cdn.example.com/clip.jpg"},
           {"kind":"audio","url":"https://cdn.example.com/talk.m4a","title":"Interview","by":"Ana",
            "duration":3725}]}
        """.trimIndent()

    // --- the card ---

    @Test
    fun `a media card reads its items in order`() {
        val card = card(pictures) as MediaCard
        assertEquals("Photos from the walk", card.title)
        assertEquals("Flickr", card.source?.name)
        assertEquals("https://flickr.com", card.source?.url)
        assertEquals(3, card.media.size)
        assertEquals(CardMediaKind.Image, card.media[0].kind)
        assertEquals("https://live.staticflickr.com/1/a.jpg", card.media[0].url)
        assertEquals("The bridge", card.media[0].title)
        assertEquals("Ana", card.media[0].by)
        assertEquals("Just after sunrise", card.media[0].caption)
        assertEquals("https://flickr.com/photos/ana/1", card.media[0].page)
        assertEquals(CardMediaKind.Video, card.media[1].kind)
        assertEquals(125, card.media[1].duration)
        assertEquals("https://cdn.example.com/clip.jpg", card.media[1].artwork)
        assertEquals(CardMediaKind.Audio, card.media[2].kind)
        assertEquals(3725, card.media[2].duration)
        assertEquals("Interview", card.media[2].title)
        assertEquals("Ana", card.media[2].by)
    }

    @Test
    fun `an image keeps no duration or artwork`() {
        // `RichCardSchema.swift:444-449`.
        val image = (card(pictures) as MediaCard).media[0]
        assertNull(image.duration)
        assertNull(image.artwork)
    }

    @Test
    fun `the kinds are the schema's three`() {
        assertEquals(3, CardMediaKind.entries.size)
        assertEquals("image", CardMediaKind.Image.wire)
        assertEquals("video", CardMediaKind.Video.wire)
        assertEquals("audio", CardMediaKind.Audio.wire)
    }

    @Test
    fun `a media card draws in a board`() {
        val board = Cards.boardFor(tool("""{"ok":true,"cards":[$pictures]}"""))
        assertNotNull(board)
        assertTrue(board!!.cards.single() is MediaCard)
    }

    // --- what the schema drops ---

    @Test
    fun `a media card needs a source`() {
        assertTrue(
            parse(
                """{"type":"media","title":"Photos","media":[
                   {"kind":"image","url":"https://example.com/a.jpg"}]}""",
            ).isEmpty(),
        )
    }

    @Test
    fun `a source without a name drops the card`() {
        assertTrue(
            parse(
                """{"type":"media","source":{"url":"https://flickr.com"},"media":[
                   {"kind":"image","url":"https://example.com/a.jpg"}]}""",
            ).isEmpty(),
        )
    }

    @Test
    fun `only https items and artwork are kept`() {
        val card = card(
            """
            {"type":"media","source":{"name":"Hermes"},"media":[
              {"kind":"image","url":"http://example.com/a.jpg"},
              {"kind":"video","url":"https://example.com/b.mp4","artwork":"http://example.com/b.jpg"},
              {"kind":"image","url":"https://example.com/c.jpg"}]}
            """.trimIndent(),
        ) as MediaCard
        // The http-only card's item is dropped; the video's http artwork is too.
        assertEquals(2, card.media.size)
        assertNull(card.media[0].artwork)
        assertEquals("https://example.com/c.jpg", card.media[1].url)
    }

    @Test
    fun `a media card with no https item is dropped`() {
        assertTrue(
            parse(
                """{"type":"media","source":{"name":"Hermes"},"media":[
                   {"kind":"image","url":"http://example.com/a.jpg"}]}""",
            ).isEmpty(),
        )
    }

    @Test
    fun `an item needs its kind and url`() {
        val card = card(
            """
            {"type":"media","source":{"name":"Hermes"},"media":[
              {"url":"https://example.com/a.jpg"},
              {"kind":"document","url":"https://example.com/a.pdf"},
              {"kind":"image"},
              {"kind":"image","url":"https://example.com/kept.jpg"}]}
            """.trimIndent(),
        ) as MediaCard
        assertEquals(1, card.media.size)
        assertEquals("https://example.com/kept.jpg", card.media[0].url)
    }

    @Test
    fun `an out of range duration is dropped but the item stays`() {
        val card = card(
            """
            {"type":"media","source":{"name":"Hermes"},"media":[
              {"kind":"audio","url":"https://example.com/a.m4a","duration":0},
              {"kind":"audio","url":"https://example.com/b.m4a","duration":86401},
              {"kind":"audio","url":"https://example.com/c.m4a","duration":86400}]}
            """.trimIndent(),
        ) as MediaCard
        assertEquals(3, card.media.size)
        assertNull(card.media[0].duration)
        assertNull(card.media[1].duration)
        assertEquals(86_400, card.media[2].duration)
    }

    @Test
    fun `no more than twelve items are read`() {
        val items = (1..13).joinToString(",") {
            """{"kind":"image","url":"https://example.com/$it.jpg"}"""
        }
        val card = card("""{"type":"media","source":{"name":"Hermes"},"media":[$items]}""") as MediaCard
        assertEquals(12, card.media.size)
        assertEquals("https://example.com/12.jpg", card.media.last().url)
    }

    // --- text ---

    @Test
    fun `text is cleaned and cut to its schema length`() {
        val long = "x".repeat(400)
        val card = card(
            """
            {"type":"media","title":"${"t".repeat(100)}","source":{"name":"Hermes"},"media":[
              {"kind":"image","url":"https://example.com/a.jpg","title":"${"i".repeat(130)}",
               "by":"${"b".repeat(90)}","caption":"$long"}]}
            """.trimIndent(),
        ) as MediaCard
        assertEquals(80, card.title!!.length)
        val item = card.media[0]
        assertEquals(120, item.title!!.length)
        assertEquals(80, item.by!!.length)
        assertEquals(300, item.caption!!.length)
    }

    @Test
    fun `empty text is no text`() {
        val card = card(
            """
            {"type":"media","source":{"name":"Hermes"},"media":[
              {"kind":"image","url":"https://example.com/a.jpg","title":"  ","by":"","caption":"\u0000"}]}
            """.trimIndent(),
        ) as MediaCard
        assertNull(card.media[0].title)
        assertNull(card.media[0].by)
        assertNull(card.media[0].caption)
    }

    @Test
    fun `a page and artwork must be a web link`() {
        val card = card(
            """
            {"type":"media","source":{"name":"Hermes"},"media":[
              {"kind":"video","url":"https://example.com/a.mp4","artwork":"javascript:alert(1)",
               "page":"not a link"}]}
            """.trimIndent(),
        ) as MediaCard
        assertNull(card.media[0].artwork)
        assertNull(card.media[0].page)
    }
}
