package app.conduit.android.net

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.util.concurrent.atomic.AtomicInteger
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
        server.enqueue(MockResponse().setBody("""{"providers":[{"name":"basic","supports_password":true}]}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setHeader("Set-Cookie", "session=abc; Path=/").setBody("{}"),
        )
        server.enqueue(MockResponse().setBody("""{"done":[]}"""))
        val http = DashboardHttp(baseUrl(), AuthMode.Password("user", "pass"), client)

        http.json("GET", "/api/plugins/conduit_push/chats/done", listOf("profile" to "work"))

        assertEquals("/api/auth/providers", server.takeRequest().path)
        val login = server.takeRequest()
        assertEquals("/auth/password-login", login.path)
        val route = server.takeRequest()
        assertEquals("/api/plugins/conduit_push/chats/done?profile=work", route.path)
        assertEquals("session=abc", route.getHeader("Cookie"))
    }

    @Test
    fun `password sign-in uses the discovered non-basic provider`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"providers":[{"name":"local","supports_password":true}]}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setHeader("Set-Cookie", "session=xyz; Path=/").setBody("{}"),
        )
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        val http = DashboardHttp(baseUrl(), AuthMode.Password("user", "pass"), client)

        http.json("GET", "/api/status")

        assertEquals("/api/auth/providers", server.takeRequest().path)
        val login = server.takeRequest()
        assertEquals("/auth/password-login", login.path)
        val body = Json.parseToJsonElement(login.body.readUtf8()).jsonObject
        assertEquals("local", body["provider"]!!.jsonPrimitive.content)
    }

    @Test
    fun `password sign-in falls back to basic when providers returns 503`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(
            MockResponse().setResponseCode(200).setHeader("Set-Cookie", "session=fallback; Path=/").setBody("{}"),
        )
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        val http = DashboardHttp(baseUrl(), AuthMode.Password("user", "pass"), client)

        http.json("GET", "/api/status")

        assertEquals("/api/auth/providers", server.takeRequest().path)
        val login = server.takeRequest()
        val body = Json.parseToJsonElement(login.body.readUtf8()).jsonObject
        assertEquals("basic", body["provider"]!!.jsonPrimitive.content)
    }

    @Test
    fun `concurrent password requests share one login`() = runBlocking {
        val logins = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/api/auth/providers" ->
                    MockResponse().setBody("""{"providers":[{"name":"basic","supports_password":true}]}""")
                "/auth/password-login" -> {
                    logins.incrementAndGet()
                    Thread.sleep(40)
                    MockResponse().setHeader("Set-Cookie", "session=shared; Path=/").setBody("{}")
                }
                else -> MockResponse().setBody("""{"ok":true}""")
            }
        }
        val http = DashboardHttp(baseUrl(), AuthMode.Password("user", "pass"), client)

        val results = (1..4).map { async { http.json("GET", "/api/sessions/$it") } }.awaitAll()

        assertEquals(4, results.size)
        assertEquals(1, logins.get())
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
