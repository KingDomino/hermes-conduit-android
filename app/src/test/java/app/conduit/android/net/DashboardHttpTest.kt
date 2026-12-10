package app.conduit.android.net

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Plan 2, task 2.2: the REST routes the session mutations live on. */
class DashboardHttpTest {

    private lateinit var server: MockWebServer
    private val client = OkHttpClient()

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun baseUrl(): String = server.url("/").toString().trimEnd('/')

    @Test
    fun `patch sends the session token and the change as JSON`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"ok":true,"pinned":true,"revision":1}"""))
        val http = DashboardHttp(baseUrl(), AuthMode.Token("tok"), client)

        val answer = http.json(
            "PATCH",
            "/api/sessions/20261201_144719_e8aa35",
            emptyList(),
            buildJsonObject { put("pinned", true) },
        )

        val recorded = server.takeRequest()
        assertEquals("PATCH", recorded.method)
        assertEquals("/api/sessions/20261201_144719_e8aa35", recorded.path)
        assertEquals("tok", recorded.getHeader(DashboardHttp.HEADER_SESSION_TOKEN))
        assertEquals("""{"pinned":true}""", recorded.body.readUtf8())
        assertTrue(answer["pinned"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun `delete carries the mutation identity in its query`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"ok":true,"revision":5}"""))
        val http = DashboardHttp(baseUrl(), AuthMode.Token("tok"), client)

        http.json(
            "DELETE",
            "/api/sessions/abc",
            listOf("request_id" to "r1", "expected_revision" to "4", "expected_generation" to "0"),
        )

        val recorded = server.takeRequest()
        assertEquals("DELETE", recorded.method)
        assertEquals("/api/sessions/abc?request_id=r1&expected_revision=4&expected_generation=0", recorded.path)
    }

    @Test
    fun `password sign-in sends the login cookies on the route`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setHeader("Set-Cookie", "session=abc; Path=/").setBody("{}"),
        )
        server.enqueue(MockResponse().setBody("""{"done":[]}"""))
        val http = DashboardHttp(baseUrl(), AuthMode.Password("user", "pass"), client)

        http.json("GET", "/api/plugins/conduit_push/chats/done", listOf("profile" to "work"))

        val login = server.takeRequest()
        assertEquals("/auth/password-login", login.path)
        val route = server.takeRequest()
        assertEquals("/api/plugins/conduit_push/chats/done?profile=work", route.path)
        assertEquals("session=abc", route.getHeader("Cookie"))
    }

    @Test
    fun `a refused write reads as Hermes's own words`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"detail":"not_found"}"""))
        val http = DashboardHttp(baseUrl(), AuthMode.Token("tok"), client)

        try {
            http.json("DELETE", "/api/sessions/gone")
            fail("expected a refusal")
        } catch (e: DashboardHttpException) {
            assertEquals(404, e.status)
            assertEquals("not_found", e.userMessage)
        }
    }

    @Test
    fun `a refusal without words says the server does not support it`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404).setBody("Not Found"))
        val http = DashboardHttp(baseUrl(), AuthMode.Token("tok"), client)

        try {
            http.json("GET", "/api/plugins/conduit_push/chats/done")
            fail("expected a refusal")
        } catch (e: DashboardHttpException) {
            assertEquals(
                "Your Hermes server doesn't support this yet. Update Hermes, then try again.",
                e.userMessage,
            )
        }
    }

    @Test
    fun `a sign-in refused with 502 reads as the dashboard being unreachable`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(502).setBody("Bad Gateway"))
        val http = DashboardHttp(baseUrl(), AuthMode.Password("user", "pass"), client)

        try {
            http.json("GET", "/api/plugins/conduit_push/chats/done")
            fail("expected a refusal")
        } catch (e: DashboardHttpException) {
            assertEquals(502, e.status)
            assertEquals(
                "The Hermes dashboard isn't reachable (HTTP 502). Check that it is running.",
                e.userMessage,
            )
        }
    }
}
