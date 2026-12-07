package app.conduit.android.data

import app.conduit.android.net.AuthMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * `::preview`'s host file read: `/api/fs/read-data-url?path=…`, as iOS
 * (`AppState+ChatSupport.swift:133-163`).
 */
class ConnectionPreviewTest {

    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private lateinit var store: InMemoryCredentialStore
    private lateinit var connection: Connection

    private val htmlUrl = "data:text/html;base64,PGgxPkhpPC9oMT4="   // <h1>Hi</h1>

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        store = InMemoryCredentialStore()
        store.save(Credentials(server.url("/").toString().trimEnd('/'), AuthMode.Token("tok"), profile = "default"))
        connection = Connection(store, OkHttpClient(), scope)
    }

    @After fun tearDown() {
        scope.cancel()
        runCatching { server.shutdown() }
    }

    @Test
    fun `the read names the path as a query parameter`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"dataUrl":"$htmlUrl"}"""))

        val answer = connection.readPreviewDataUrl("/home/me/x.html")

        assertEquals(PreviewRead.DataUrl(htmlUrl), answer)
        val recorded = server.takeRequest()
        assertEquals("GET", recorded.method)
        assertEquals("/api/fs/read-data-url?path=%2Fhome%2Fme%2Fx.html", recorded.path)
        assertEquals("tok", recorded.getHeader(app.conduit.android.net.DashboardHttp.HEADER_SESSION_TOKEN))
    }

    @Test
    fun `a non-default profile rides the read`() = runBlocking {
        store.save(Credentials(server.url("/").toString().trimEnd('/'), AuthMode.Token("tok"), profile = "work"))
        server.enqueue(MockResponse().setBody("""{"dataUrl":"$htmlUrl"}"""))

        connection.readPreviewDataUrl("/x.html")

        assertEquals("/api/fs/read-data-url?path=%2Fx.html&profile=work", server.takeRequest().path)
    }

    @Test
    fun `a refusal means the file is gone`() = runBlocking {
        for (status in listOf(400, 401, 403, 404, 410)) {
            server.enqueue(MockResponse().setResponseCode(status).setBody("""{"detail":"no"}"""))
            assertEquals("status $status", PreviewRead.Gone, connection.readPreviewDataUrl("/x.html"))
        }
    }

    @Test
    fun `the gateway being in trouble is a failed read, not a gone file`() = runBlocking {
        for (status in listOf(408, 429, 500, 502)) {
            server.enqueue(MockResponse().setResponseCode(status).setBody("""{"detail":"busy"}"""))
            assertEquals("status $status", PreviewRead.Failed, connection.readPreviewDataUrl("/x.html"))
        }
    }

    @Test
    fun `an answer without a bounded base64 data URL is gone`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"dataUrl":"not-a-data-url"}"""))
        assertEquals(PreviewRead.Gone, connection.readPreviewDataUrl("/x.html"))

        server.enqueue(MockResponse().setBody("""{"nothing":true}"""))
        assertEquals(PreviewRead.Gone, connection.readPreviewDataUrl("/x.html"))
    }

    @Test
    fun `the rendered page read returns the decoded document`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"dataUrl":"$htmlUrl"}"""))

        val html = connection.readPreview("/home/me/x.html")

        assertEquals("<h1>Hi</h1>", html)
        assertTrue(server.requestCount >= 1)
    }
}
