package app.conduit.android.data

import app.conduit.android.net.AuthMode
import app.conduit.android.net.DashboardHttp
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The Kanban plugin's routes, after iOS KanbanService.swift / KanbanStore.createTask. */
class KanbanApiTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun api() = KanbanApi(
        DashboardHttp(server.url("/").toString().trimEnd('/'), AuthMode.Token("tok"), OkHttpClient()),
    )

    @Test
    fun `the board is read by slug`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"columns":[{"name":"todo","tasks":[{"id":"a","title":"A","status":"todo"}]}]}"""))
        val board = api().board("work")
        val req = server.takeRequest()
        assertEquals("/api/plugins/kanban/board?board=work", req.path)
        assertEquals("a", board.columns.single().tasks.single().id)
    }

    @Test
    fun `a task made in Ready is created then moved`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"resolved_default_assignee":"ana"}"""))
        server.enqueue(MockResponse().setBody("""{"task":{"id":"n1","title":"New","status":"todo"}}"""))
        server.enqueue(MockResponse().setBody("""{"task":{"id":"n1","title":"New","status":"ready"}}"""))
        server.enqueue(MockResponse().setBody("{}")) // dispatch nudge

        val task = api().createTask("b", "New", null, 0, "ready")

        assertEquals("ready", task?.status)
        assertEquals("/api/plugins/kanban/orchestration", server.takeRequest().path)
        val create = server.takeRequest()
        assertEquals("POST", create.method)
        assertEquals("/api/plugins/kanban/tasks?board=b", create.path)
        assertTrue(create.body.readUtf8().contains(""""assignee":"ana""""))
        val move = server.takeRequest()
        assertEquals("PATCH", move.method)
        assertEquals("/api/plugins/kanban/tasks/n1?board=b", move.path)
        assertTrue(move.body.readUtf8().contains(""""status":"ready""""))
        assertEquals("/api/plugins/kanban/dispatch?board=b", server.takeRequest().path)
    }

    @Test
    fun `a failed follow-up move says the task was created`() = runBlocking {
        server.enqueue(MockResponse().setBody("{}"))
        server.enqueue(MockResponse().setBody("""{"task":{"id":"n2","title":"New","status":"todo"}}"""))
        server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
        server.enqueue(MockResponse().setBody("{}"))

        val e = try {
            api().createTask(null, "New", null, 0, "done")
            null
        } catch (e: KanbanCreateMoveException) {
            e
        }
        assertEquals("n2", e?.taskId)
        assertTrue(e!!.message!!.contains("It was not duplicated"))
    }

    @Test
    fun `a locked lane is refused before any request`() = runBlocking {
        val e = try { api().move("t", null, "running"); null } catch (e: IllegalArgumentException) { e }
        assertEquals(
            "Hermes controls Running; use the dispatcher/claim path instead of setting it manually.",
            e?.message,
        )
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `an id that would climb the url is refused`() = runBlocking {
        val e = try { api().deleteTask("..", null); null } catch (e: IllegalArgumentException) { e }
        assertTrue(e != null)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a comment is posted as conduit and a blank one is not`() = runBlocking {
        server.enqueue(MockResponse().setBody("{}"))
        api().addComment("t1", "b", "  ")
        api().addComment("t1", "b", " hello ")
        val req = server.takeRequest()
        assertEquals("/api/plugins/kanban/tasks/t1/comments?board=b", req.path)
        val body = req.body.readUtf8()
        assertTrue(body, body.contains(""""author":"conduit"""") && body.contains(""""body":"hello""""))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a new board is posted with switch false`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"board":{"slug":"beta","name":"Beta"}}"""))
        val created = api().createBoard(
            "beta",
            KanbanBoardEditorDraft(" Beta ", "Words", null, KanbanDefaultWorkspace.None),
        )
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/plugins/kanban/boards", req.path)
        val body = req.body.readUtf8()
        assertTrue(body, body.contains(""""slug":"beta""""))
        assertTrue(body, body.contains(""""name":"Beta""""))
        assertTrue(body, body.contains(""""switch":false""""))
        assertEquals("beta", created.slug)
        assertEquals("Beta", created.name)
    }

    @Test
    fun `a malformed board slug is refused before any request`() = runBlocking {
        val e = try {
            api().createBoard("Bad Slug", KanbanBoardEditorDraft("Bad", "", null, KanbanDefaultWorkspace.None))
            null
        } catch (e: IllegalArgumentException) {
            e
        }
        assertEquals(
            "Invalid board slug — use 1-64 lowercase letters or numbers with hyphens/underscores.",
            e?.message,
        )
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `board settings patch the concrete board and adopt the echo`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"board":{"slug":"alpha","name":"Renamed","description":"","default_workdir":""}}""",
            ),
        )
        val baseline = KanbanBoardInfo("alpha", "Alpha", null, false, false, "", null, null)
        val updated = api().updateBoard(
            "alpha",
            baseline,
            KanbanBoardEditorDraft("Renamed", "", null, KanbanDefaultWorkspace.None),
            emptyList(),
        )
        val req = server.takeRequest()
        assertEquals("PATCH", req.method)
        assertEquals("/api/plugins/kanban/boards/alpha", req.path)
        assertTrue(req.body.readUtf8().contains(""""name":"Renamed""""))
        assertEquals("Renamed", updated.name)
    }

    @Test
    fun `an unchanged board is never patched`() = runBlocking {
        val baseline = KanbanBoardInfo("alpha", "Alpha", null, false, false, "", null, null)
        val e = try {
            api().updateBoard("alpha", baseline, KanbanBoardEditorDraft("Alpha", "", null, KanbanDefaultWorkspace.None), emptyList())
            null
        } catch (e: IllegalArgumentException) {
            e
        }
        assertEquals("No board changes to save.", e?.message)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `the project roster is read for the board scope picker`() = runBlocking {
        server.enqueue(
            MockResponse().setBody("""{"projects":[{"id":"p1","slug":"shop","name":"Shop","primary_path":"/repos/shop"}]}"""),
        )
        val projects = api().projects()
        assertEquals("/api/plugins/kanban/projects", server.takeRequest().path)
        assertEquals("/repos/shop", projects.single().primaryPath)
    }

    @Test
    fun `a parked task is made without an assignee or the orchestration read`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"task":{"id":"n3","title":"New","status":"todo"}}"""))
        server.enqueue(MockResponse().setBody("{}")) // dispatch nudge

        api().createTask(null, "New", null, 0, "todo", assigneeSelection = KanbanAssigneeSelection.Parked)

        val create = server.takeRequest()
        assertEquals("POST", create.method)
        assertEquals("/api/plugins/kanban/tasks", create.path)
        assertFalse(create.body.readUtf8().contains(""""assignee""""))
        assertEquals("POST", server.takeRequest().method)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a profile task names its assignee without the orchestration read`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"task":{"id":"n4","title":"New","status":"todo"}}"""))
        server.enqueue(MockResponse().setBody("{}")) // dispatch nudge

        api().createTask(null, "New", null, 0, "todo", assigneeSelection = KanbanAssigneeSelection.Profile("bo"))

        val create = server.takeRequest()
        assertEquals("/api/plugins/kanban/tasks", create.path)
        assertTrue(create.body.readUtf8().contains(""""assignee":"bo""""))
        assertEquals(2, server.requestCount)
    }
}
