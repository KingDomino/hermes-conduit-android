package app.conduit.android.data

import app.conduit.android.net.AuthMode
import app.conduit.android.net.DashboardHttp
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** The Artifacts list's routes, after iOS `ArtifactsClient` and `GatewayMediaDataURLResolver`. */
class ArtifactsApiTest {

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

    private fun api() = ArtifactsApi(
        DashboardHttp(server.url("/").toString().trimEnd('/'), AuthMode.Token("tok"), OkHttpClient()),
    )

    @Test
    fun `a list reads the plugin's route with the chat's ids and the kind`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"ok":true,"items":[{"kind":"image","source":"delivered","path":"/a.png",
                   "session_id":"s1","message_id":1,"timestamp":2}],"next_before":40}""",
            ),
        )
        val page = api().page(
            profile = "work",
            sessionIds = listOf("s2", "s1"),
            filter = ArtifactFilter.Images,
            query = " chart ",
            showMissing = false,
            before = 100,
        )
        assertEquals(
            "/api/plugins/conduit_push/artifacts?limit=60&session_id=s1&session_id=s2&kind=images" +
                "&q=chart&missing=hide&before=100&profile=work",
            server.takeRequest().path,
        )
        assertEquals(1, page.items.size)
        assertEquals(40, page.nextBefore)
    }

    @Test
    fun `the first page names no cursor and lists every kind`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"ok":true,"items":[]}"""))
        val page = api().page(profile = "default")
        assertEquals("/api/plugins/conduit_push/artifacts?limit=60&profile=default", server.takeRequest().path)
        assertEquals(0, page.items.size)
        assertNull(page.nextBefore)
    }

    @Test
    fun `a failed answer names the plugin's malformed words`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"ok":false}"""))
        val failure = runCatching { api().page(profile = "default") }.exceptionOrNull()
        assertEquals(ArtifactsApi.MALFORMED, failure?.message)
    }

    @Test
    fun `a file read is the host's bounded data URL`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"dataUrl":"data:image/png;base64,AAEC"}"""))
        val dataUrl = api().dataUrl("/home/u/a.png", "work")
        assertEquals(
            "/api/fs/read-data-url?path=%2Fhome%2Fu%2Fa.png&profile=work",
            server.takeRequest().path,
        )
        assertEquals("data:image/png;base64,AAEC", dataUrl)
    }
}
