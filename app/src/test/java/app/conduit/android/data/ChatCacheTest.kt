package app.conduit.android.data

import app.conduit.android.proto.ChatMessage
import app.conduit.android.proto.Role
import app.conduit.android.proto.SessionSummary
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Plan 2, task 2.8: the offline copy of the Chats list and opened chats. */
class ChatCacheTest {

    private lateinit var root: File

    @Before fun setUp() {
        root = Files.createTempDirectory("chat-cache-test").toFile()
    }

    @After fun tearDown() {
        root.deleteRecursively()
    }

    private fun cache(
        maxSessions: Int = 200,
        maxTranscripts: Int = 50,
        maxScopeBytes: Long = 4L * 1024 * 1024,
    ) = ChatCache(root, maxSessions, maxTranscripts, maxScopeBytes)

    private fun row(id: String, title: String = "Chat $id") = SessionSummary(
        id = id,
        title = title,
        preview = "preview",
        updatedAt = 100.0,
        profile = "default",
        archived = false,
        pinned = false,
    )

    private fun message(id: String, text: String, timestamp: Double = 1.0) = ChatMessage(
        id = id,
        role = Role.Assistant,
        text = text,
        timestamp = timestamp,
    )

    @Test
    fun `the list is kept per dashboard and profile`() {
        val cache = cache()
        cache.saveList("https://one.example", "default", listOf(row("a")))
        cache.saveList("https://two.example", "default", listOf(row("b")))
        cache.saveList("https://one.example", "work", listOf(row("c")))

        assertEquals(listOf("a"), cache.loadList("https://one.example", "default")!!.sessions.map { it.id })
        assertEquals(listOf("b"), cache.loadList("https://two.example", "default")!!.sessions.map { it.id })
        assertEquals(listOf("c"), cache.loadList("https://one.example", "work")!!.sessions.map { it.id })
        assertNull(cache.loadList("https://three.example", "default"))
    }

    @Test
    fun `a transcript round-trips its rows`() {
        val cache = cache()
        val kept = listOf(
            message("u1", "hello", timestamp = 1.0),
            message("a1", "there", timestamp = 2.0),
        )

        assertTrue(cache.saveTranscript("https://one.example", "default", "s1", kept))
        val loaded = cache.loadTranscript("https://one.example", "default", "s1")!!

        assertEquals(kept, loaded.messages)
        assertEquals("s1", loaded.sessionId)
        assertNull(cache.loadTranscript("https://one.example", "work", "s1"))
    }

    @Test
    fun `a corrupt file reads as missing and is removed`() {
        val cache = cache()
        cache.saveTranscript("https://one.example", "default", "s1", listOf(message("a1", "hi")))
        val file = root.walk().first { it.isFile && it.name.startsWith("chat-") }
        file.writeText("{not json")

        assertNull(cache.loadTranscript("https://one.example", "default", "s1"))
        assertFalse(file.exists())
    }

    @Test
    fun `a stale snapshot never replaces newer rows`() {
        val cache = cache()
        val newer = listOf(message("a1", "newest", timestamp = 200.0))
        val stale = listOf(message("a1", "older", timestamp = 100.0))

        assertTrue(cache.saveTranscript("https://one.example", "default", "s1", newer))
        assertFalse(cache.saveTranscript("https://one.example", "default", "s1", stale))
        assertEquals("newest", cache.loadTranscript("https://one.example", "default", "s1")!!.messages.single().text)
    }

    @Test
    fun `the scope keeps at most its transcript count`() {
        val cache = cache(maxTranscripts = 2)
        cache.saveTranscript("https://one.example", "default", "old", listOf(message("a", "old")))
        Thread.sleep(20)
        cache.saveTranscript("https://one.example", "default", "middle", listOf(message("b", "middle")))
        Thread.sleep(20)
        cache.saveTranscript("https://one.example", "default", "new", listOf(message("c", "new")))

        assertNull(cache.loadTranscript("https://one.example", "default", "old"))
        assertTrue(cache.loadTranscript("https://one.example", "default", "middle") != null)
        assertTrue(cache.loadTranscript("https://one.example", "default", "new") != null)
    }

    @Test
    fun `the list keeps at most its row count`() {
        val cache = cache(maxSessions = 2)
        cache.saveList("https://one.example", "default", listOf(row("a"), row("b"), row("c")))

        assertEquals(listOf("a", "b"), cache.loadList("https://one.example", "default")!!.sessions.map { it.id })
    }

    @Test
    fun `sign out wipes every dashboard`() {
        val cache = cache()
        cache.saveList("https://one.example", "default", listOf(row("a")))
        cache.saveTranscript("https://one.example", "default", "s1", listOf(message("a1", "hi")))
        cache.saveList("https://two.example", "default", listOf(row("b")))

        cache.wipeAll()

        assertNull(cache.loadList("https://one.example", "default"))
        assertNull(cache.loadTranscript("https://one.example", "default", "s1"))
        assertNull(cache.loadList("https://two.example", "default"))
    }

    @Test
    fun `remove dashboard wipes only its cache`() {
        val cache = cache()
        cache.saveList("https://one.example", "default", listOf(row("a")))
        cache.saveList("https://two.example", "default", listOf(row("b")))

        cache.wipeDashboard("https://one.example")

        assertNull(cache.loadList("https://one.example", "default"))
        assertTrue(cache.loadList("https://two.example", "default") != null)
    }
}
