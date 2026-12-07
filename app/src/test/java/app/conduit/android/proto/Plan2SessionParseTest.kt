package app.conduit.android.proto

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plan 2, task 2.2 payloads, against the recorded fixtures in `fixtures/plan2/`. */
class Plan2SessionParseTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResource("fixtures/plan2/$name")!!.readText()

    // --- session.list ---

    @Test
    fun `the recorded list reads 39 rows, none pinned or archived`() {
        val rows = Parse.sessions(json.parseToJsonElement(fixture("session_list.json")))
        assertEquals(39, rows.size)
        assertTrue(rows.none { it.pinned })
        assertTrue(rows.none { it.archived })
        assertTrue(rows.all { it.title.isNotEmpty() })
    }

    @Test
    fun `a row carries its pinned and archived flag`() {
        val row = Parse.sessions(
            json.parseToJsonElement(
                """{"sessions":[{"id":"a","title":"T","pinned":true,"archived":true}]}""",
            ),
        ).single()
        assertTrue(row.pinned)
        assertTrue(row.archived)
    }

    // --- mutation identity ---

    @Test
    fun `mutation snapshot from fixture gives the revision and generation`() {
        val identity = Parse.mutationIdentity(json.parseToJsonElement(fixture("mutation_snapshot.json")))
        assertNotNull(identity)
        assertEquals(0L, identity!!.revision)
        assertEquals(0L, identity.generation)
        assertTrue(identity.requestId.isNotBlank())
    }

    @Test
    fun `a snapshot without a revision is no identity`() {
        assertNull(Parse.mutationIdentity(json.parseToJsonElement("""{"session_id":"a","exists":true}""")))
    }

    // --- session mutations ---

    @Test
    fun `pin unpin and archive answers read what they set`() {
        val pinned = Parse.sessionMutation(json.parseToJsonElement(fixture("http_pin.json")))
        assertTrue(pinned.pinned == true)
        assertEquals(1L, pinned.revision)

        val unpinned = Parse.sessionMutation(json.parseToJsonElement(fixture("http_unpin.json")))
        assertFalse(unpinned.pinned == true)
        assertEquals(4L, unpinned.revision)

        val archived = Parse.sessionMutation(json.parseToJsonElement(fixture("http_archive.json")))
        assertTrue(archived.archived == true)
        assertEquals(2L, archived.revision)

        val restored = Parse.sessionMutation(json.parseToJsonElement(fixture("http_restore.json")))
        assertFalse(restored.archived == true)
        assertEquals(3L, restored.revision)
    }

    @Test
    fun `a delete answer reads its revision`() {
        val deleted = Parse.sessionMutation(json.parseToJsonElement(fixture("http_delete.json")))
        assertEquals(5L, deleted.revision)
        assertNull(deleted.pinned)
    }

    @Test
    fun `a refused mutation's detail is readable`() {
        val refused = json.parseToJsonElement(fixture("http_rename.json")) as kotlinx.serialization.json.JsonObject
        val detail = (refused["detail"] as kotlinx.serialization.json.JsonPrimitive).content
        assertEquals("request_failed", detail)
    }

    // --- session.title ---

    @Test
    fun `rename answer from fixture reads the title kept`() {
        assertEquals("Plan2TestChat", Parse.keptTitle(json.parseToJsonElement(fixture("session_title.json"))))
    }

    @Test
    fun `rename answer without a title is null`() {
        assertNull(Parse.keptTitle(json.parseToJsonElement("""{"pending":true}""")))
    }

    // --- done marks ---

    @Test
    fun `done marks read every id the plugin lists`() {
        val marks = Parse.doneMarks(
            json.parseToJsonElement(
                """{"done":[{"ids":["a","b"],"at":1.0,"by":"user"},{"ids":["c"],"at":2.0,"by":"agent"}]}""",
            ),
        )
        assertEquals(setOf("a", "b", "c"), marks)
    }

    @Test
    fun `an answer without marks is null so a caller keeps its own`() {
        assertNull(Parse.doneMarks(json.parseToJsonElement("""{"ok":true}""")))
    }
}
