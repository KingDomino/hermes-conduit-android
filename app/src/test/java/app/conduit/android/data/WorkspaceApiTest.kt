package app.conduit.android.data

import app.conduit.android.net.AuthMode
import app.conduit.android.net.DashboardHttp
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** The Folder tab's routes, after iOS `WorkspaceFilesClient` and `AppState+Workspace.swift`. */
class WorkspaceApiTest {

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

    private fun api() = WorkspaceApi(
        DashboardHttp(server.url("/").toString().trimEnd('/'), AuthMode.Token("tok"), OkHttpClient()),
    )

    @Test
    fun `a listing reads the plugin's route with the root and folder`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"ok":true,"path":"/w","entries":[{"name":"a.md","path":"/w/a.md","size":12,"mtime":1770000000}]}""",
            ),
        )
        val listing = api().list("/w", "/w", "default")
        assertEquals("/api/plugins/conduit_push/workspace/list?path=%2Fw&root=%2Fw", server.takeRequest().path)
        assertEquals("a.md", listing.entries.single().name)
        assertEquals(12L, listing.entries.single().size)
        assertEquals(1770000000.0, listing.entries.single().modified!!, 0.0)
    }

    @Test
    fun `a host without the plugin falls back to Hermes' own listing`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"detail":"Plugin not found"}"""))
        server.enqueue(
            MockResponse().setBody(
                """{"entries":[{"name":"b.txt","path":"/w/b.txt"},{"name":"src","path":"/w/src","isDirectory":true}]}""",
            ),
        )
        val listing = api().list("/w", "/w", "work")
        assertEquals("/api/plugins/conduit_push/workspace/list?path=%2Fw&root=%2Fw&profile=work", server.takeRequest().path)
        assertEquals("/api/fs/list?path=%2Fw&profile=work", server.takeRequest().path)
        assertEquals(listOf("src", "b.txt"), listing.entries.map { it.name })
    }

    @Test
    fun `a text read names the profile and keeps the host's fields`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"path":"/w/a.md","byteSize":3,"language":"markdown","text":"# a"}"""))
        val preview = api().readText("/w/a.md", "work")
        assertEquals("/api/fs/read-text?path=%2Fw%2Fa.md&profile=work", server.takeRequest().path)
        assertEquals("# a", preview.text)
        assertEquals("markdown", preview.language)
    }

    @Test
    fun `a picture is read as its data URL's bytes`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"dataUrl":"data:image/png;base64,AAEC"}"""))
        val bytes = api().imageBytes("/w/pic.png", "default")
        assertEquals("/api/fs/read-data-url?path=%2Fw%2Fpic.png", server.takeRequest().path)
        assertArrayEquals(byteArrayOf(0, 1, 2), bytes!!)
    }
}
