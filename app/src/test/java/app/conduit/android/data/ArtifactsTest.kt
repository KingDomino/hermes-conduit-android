package app.conduit.android.data

import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Artifacts list's parsers and rules, after iOS `Artifacts.swift` and `V2ArtifactsViews.swift`. */
class ArtifactsTest {

    private fun page(json: String) = ArtifactParse.page(Json.parseToJsonElement(json))

    private val fileRow = """
        {"kind":"image","source":"delivered","name":"chart.png","path":"/home/u/chart.png",
         "exists":true,"size":2048,"session_id":"s1","session_title":"A chat","message_id":7,
         "timestamp":1770000000}
    """

    @Test
    fun `a page keeps the host's rows, cursor and size`() {
        val parsed = page("""{"ok":true,"next_before":120,"items":[$fileRow]}""")!!
        assertEquals(120, parsed.nextBefore)
        val item = parsed.items.single()
        assertEquals(ArtifactKind.Image, item.kind)
        assertEquals(ArtifactSource.Delivered, item.source)
        assertEquals("chart.png", item.name)
        assertEquals("/home/u/chart.png", item.path)
        assertEquals(2048L, item.size)
        assertEquals("s1", item.sessionId)
        assertEquals("A chat", item.sessionTitle)
        assertEquals(7, item.messageId)
        assertEquals(1770000000.0, item.date, 0.0)
        assertTrue(item.exists)
        assertEquals("/home/u/chart.png", item.openPath)
        assertTrue(item.isVisual)
        assertEquals("/home/u/chart.png", item.id)
    }

    @Test
    fun `a malformed answer is not a page`() {
        assertNull(page("""{"ok":false,"items":[]}"""))
        assertNull(page("""{"ok":true}"""))
        assertNull(page("""[]"""))
    }

    @Test
    fun `a file needs its path and a link needs a web address`() {
        val rows = Json.parseToJsonElement(
            """
            {"ok":true,"items":[
              {"kind":"file","source":"written","name":"no path","session_id":"s","message_id":1,"timestamp":1},
              {"kind":"link","source":"link","name":"bad","url":"ftp://x/y","session_id":"s","message_id":2,"timestamp":2},
              {"kind":"link","source":"link","name":"","url":"https://example.com/a","host":"example.com",
               "session_id":"s","message_id":3,"timestamp":3},
              {"kind":"sticker","source":"written","path":"/a","session_id":"s","message_id":4,"timestamp":4},
              {"kind":"file","source":"written","path":"/b","name":"  ","session_id":"s","message_id":5,"timestamp":5}
            ]}
            """,
        )
        val items = ArtifactParse.page(rows)!!.items
        assertEquals(2, items.size)
        val link = items.first { it.kind == ArtifactKind.Link }
        assertEquals("example.com", link.name)
        assertEquals("example.com", link.host)
        assertTrue(link.exists)
        assertNull(link.openPath)
        assertTrue(link.canOpen)
        // A blank name takes the file's own name.
        assertEquals("b", items.last { it.kind == ArtifactKind.File }.name)
    }

    @Test
    fun `missing files are hidden when asked`() {
        val rows = """
            {"ok":true,"items":[
              {"kind":"file","source":"written","path":"/gone.pdf","exists":false,"session_id":"s","message_id":1,"timestamp":2},
              {"kind":"file","source":"written","path":"/here.pdf","session_id":"s","message_id":2,"timestamp":1}
            ]}
        """
        assertEquals(2, page(rows)!!.items.size)
        val shown = ArtifactParse.page(Json.parseToJsonElement(rows), showMissing = false)!!
        assertEquals(listOf("/here.pdf"), shown.items.map { it.path })
    }

    @Test
    fun `one path is one artifact, newest mention first`() {
        val items = listOf(
            item(id = "/a.png", messageId = 2, date = 20.0),
            item(id = "/b.txt", messageId = 3, date = 15.0),
        )
        val older = listOf(
            item(id = "/a.png", messageId = 1, date = 10.0),
            item(id = "/c.md", messageId = 4, date = 9.0),
        )
        val merged = ArtifactParse.merge(items, older)
        assertEquals(listOf("/a.png", "/b.txt", "/c.md"), merged.map { it.id })
        assertEquals(2, merged.first().messageId)
    }

    @Test
    fun `rows group by their day, newest first`() {
        val zone = ZoneId.of("UTC")
        val items = listOf(
            item(id = "/a", messageId = 1, date = at(2026, 12, 9, 18)),
            item(id = "/b", messageId = 2, date = at(2026, 12, 9, 1)),
            item(id = "/c", messageId = 3, date = at(2026, 12, 8, 23)),
        )
        val days = ArtifactParse.days(items, zone)
        assertEquals(2, days.size)
        assertEquals(listOf("/a", "/b"), days.first().items.map { it.id })
        assertEquals(listOf("/c"), days.last().items.map { it.id })
    }

    @Test
    fun `a day's heading is today, yesterday, else its date`() {
        val zone = ZoneId.of("UTC")
        val today = atMs(2026, 12, 9, 12)
        val startOfToday = atMs(2026, 12, 9, 0)
        assertEquals("Today", ArtifactLogic.dayTitle(startOfToday, today, Locale.US, zone))
        assertEquals("Yesterday", ArtifactLogic.dayTitle(atMs(2026, 12, 8, 0), today, Locale.US, zone))
        assertEquals("Monday, December 7", ArtifactLogic.dayTitle(atMs(2026, 12, 7, 0), today, Locale.US, zone))
        assertEquals(
            "December 7, 2025",
            ArtifactLogic.dayTitle(atMs(2025, 12, 7, 0), today, Locale.US, zone),
        )
    }

    @Test
    fun `a tap opens each kind the way its file is read`() {
        assertEquals(ArtifactOpenKind.Link, ArtifactLogic.openKind(ArtifactKind.Link, "site"))
        assertEquals(ArtifactOpenKind.Image, ArtifactLogic.openKind(ArtifactKind.Image, "p.png"))
        assertEquals(ArtifactOpenKind.Page, ArtifactLogic.openKind(ArtifactKind.Page, "chart"))
        assertEquals(ArtifactOpenKind.Page, ArtifactLogic.openKind(ArtifactKind.File, "index.html"))
        assertEquals(ArtifactOpenKind.Markdown, ArtifactLogic.openKind(ArtifactKind.Document, "README.md"))
        assertEquals(ArtifactOpenKind.Text, ArtifactLogic.openKind(ArtifactKind.File, "notes.txt"))
        assertEquals(ArtifactOpenKind.Text, ArtifactLogic.openKind(ArtifactKind.Document, "data.csv"))
        assertEquals(ArtifactOpenKind.File, ArtifactLogic.openKind(ArtifactKind.Document, "report.pdf"))
        assertEquals(ArtifactOpenKind.File, ArtifactLogic.openKind(ArtifactKind.Audio, "voice.mp3"))
        assertEquals(ArtifactOpenKind.File, ArtifactLogic.openKind(ArtifactKind.Video, "clip.mp4"))
    }

    @Test
    fun `the kind chips include what iOS' do`() {
        assertTrue(ArtifactFilter.includes(ArtifactFilter.Images, ArtifactKind.Video))
        assertTrue(ArtifactFilter.includes(ArtifactFilter.Files, ArtifactKind.Audio))
        assertTrue(ArtifactFilter.includes(ArtifactFilter.Pages, ArtifactKind.Page))
        assertFalse(ArtifactFilter.includes(ArtifactFilter.Links, ArtifactKind.File))
        assertEquals(listOf("all", "images", "pages", "files", "links"), ArtifactFilter.legacy.map { it.name.lowercase() })
        assertNull(ArtifactFilter.All.hostKind)
        assertEquals("videos", ArtifactFilter.Videos.hostKind)
    }

    @Test
    fun `a text file decodes from its data URL`() {
        assertEquals("hello\n", ArtifactLogic.decodedText("data:text/plain;base64,aGVsbG8K"))
        assertNull(ArtifactLogic.decodedText("data:text/plain;base64,//79"))
        assertNull(ArtifactLogic.decodedText("not a data url"))
        assertEquals("application/pdf", ArtifactLogic.mimeType("report.pdf"))
        assertEquals("text/markdown", ArtifactLogic.mimeType("notes.md"))
        assertEquals("application/octet-stream", ArtifactLogic.mimeType("blob"))
    }

    private fun item(id: String, messageId: Int, date: Double) = ArtifactItem(
        kind = ArtifactKind.File,
        source = ArtifactSource.Written,
        name = id.trimStart('/'),
        path = id,
        url = null,
        host = null,
        exists = true,
        size = null,
        sessionId = "s",
        sessionTitle = "chat",
        messageId = messageId,
        date = date,
    )

    private fun atMs(year: Int, month: Int, day: Int, hour: Int): Long = (at(year, month, day, hour) * 1000).toLong()

    private fun at(year: Int, month: Int, day: Int, hour: Int): Double =
        ZonedDateTime.of(year, month, day, hour, 0, 0, 0, ZoneId.of("UTC")).toEpochSecond().toDouble()
}
