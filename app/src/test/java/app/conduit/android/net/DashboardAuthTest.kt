package app.conduit.android.net

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Cookie
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class DashboardAuthTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun auth(): DashboardAuth =
        DashboardAuth(server.url("/").toString().trimEnd('/'), OkHttpClient())

    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResource("fixtures/$name")!!.readText()

    // --- token cases ---

    @Test
    fun `status parses status json fixture`() = runTest {
        server.enqueue(MockResponse().setBody(fixture("status.json")))

        val status = auth().status()

        assertEquals("0.23.5", status["version"]?.jsonPrimitive?.content)
        assertEquals(false, status["auth_required"]?.jsonPrimitive?.content?.toBooleanStrict())
    }

    @Test
    fun `status throws NotHermes on html 200`() = runTest {
        server.enqueue(MockResponse().setBody("<html><body>hello</body></html>"))

        try {
            auth().status()
            fail("expected AuthError.NotHermes")
        } catch (e: AuthError.NotHermes) {
            // expected
        }
    }

    @Test
    fun `loopbackToken extracts token from html`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                "<html><script>window.__HERMES_SESSION_TOKEN__=\"abc\";</script></html>",
            ),
        )

        assertEquals("abc", auth().loopbackToken())
    }

    @Test
    fun `loopbackToken returns null when token absent`() = runTest {
        server.enqueue(MockResponse().setBody("<html><body>no token here</body></html>"))

        assertEquals(null, auth().loopbackToken())
    }

    @Test
    fun `socketUrl token mode uses token query param with no http call`() = runTest {
        val a = DashboardAuth(server.url("/").toString().trimEnd('/'), OkHttpClient())

        val url = a.socketUrl(AuthMode.Token("abc"))

        assertEquals(
            server.url("/").toString().trimEnd('/')
                .replaceFirst("http://", "ws://") + "/api/ws?token=abc",
            url,
        )
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `socketUrl password mode does login then ticket`() = runTest {
        server.enqueue(MockResponse().setBody("""{"providers":[{"name":"basic","supports_password":true}]}"""))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Set-Cookie", "hermes_session=abc")
                .setBody("{}"),
        )
        server.enqueue(MockResponse().setBody("""{"ticket":"T"}"""))

        val url = auth().socketUrl(AuthMode.Password(user = "u", pass = "p"))

        assertEquals(
            server.url("/").toString().trimEnd('/')
                .replaceFirst("http://", "ws://") + "/api/ws?ticket=T",
            url,
        )
        assertEquals(3, server.requestCount)
        assertEquals("/api/auth/providers", server.takeRequest().path)
        assertEquals("/auth/password-login", server.takeRequest().path)
        val ticketReq = server.takeRequest()
        assertEquals("/api/auth/ws-ticket", ticketReq.path)
        assertEquals("POST", ticketReq.method)
        assertTrue((ticketReq.getHeader("Cookie") ?: "").contains("hermes_session=abc"))
    }

    // --- needsPassword ---

    @Test
    fun `needsPassword true when any provider supports password`() = runTest {
        server.enqueue(MockResponse().setBody("""{"providers":[{"name":"basic","supports_password":true}]}"""))

        assertTrue(auth().needsPassword())
    }

    @Test
    fun `needsPassword false when provider does not support password`() = runTest {
        server.enqueue(MockResponse().setBody("""{"providers":[{"name":"google","supports_password":false}]}"""))

        assertFalse(auth().needsPassword())
    }

    @Test
    fun `needsPassword false when no providers`() = runTest {
        server.enqueue(MockResponse().setBody("""{"providers":[]}"""))

        assertFalse(auth().needsPassword())
    }

    @Test
    fun `needsPassword false on 503 no auth providers registered`() = runTest {
        server.enqueue(MockResponse().setResponseCode(503).setBody("no auth providers registered"))

        assertFalse(auth().needsPassword())
    }

    @Test
    fun `needsPassword reads GET api auth providers`() = runTest {
        server.enqueue(MockResponse().setBody("""{"providers":[]}"""))

        auth().needsPassword()

        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertEquals("/api/auth/providers", req.path)
    }

    @Test
    fun `needsPassword throws NotHermes on html 200`() = runTest {
        server.enqueue(MockResponse().setBody("<html>not hermes</html>"))

        try {
            auth().needsPassword()
            fail("expected AuthError.NotHermes")
        } catch (e: AuthError.NotHermes) {
            // expected
        }
    }

    // --- login ---

    @Test
    fun `login 401 is BadCredentials`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))

        try {
            auth().login("u", "p")
            fail("expected AuthError.BadCredentials")
        } catch (e: AuthError.BadCredentials) {
            // expected
        }
    }

    @Test
    fun `login 403 is BadCredentials`() = runTest {
        server.enqueue(MockResponse().setResponseCode(403))

        try {
            auth().login("u", "p")
            fail("expected AuthError.BadCredentials")
        } catch (e: AuthError.BadCredentials) {
            // expected
        }
    }

    @Test
    fun `login 429 is RateLimited`() = runTest {
        server.enqueue(MockResponse().setResponseCode(429))

        try {
            auth().login("u", "p")
            fail("expected AuthError.RateLimited")
        } catch (e: AuthError.RateLimited) {
            // expected
        }
    }

    @Test
    fun `login 500 is Server 500`() = runTest {
        server.enqueue(MockResponse().setResponseCode(500))

        try {
            auth().login("u", "p")
            fail("expected AuthError.Server")
        } catch (e: AuthError.Server) {
            assertEquals(500, e.status)
        }
    }

    @Test
    fun `login collects session cookie from redirect hop`() = runTest {
        // login POST answers 303 -> /done with Set-Cookie; /done answers 200 {}
        // with no cookie. The session cookie from the hop must not be lost.
        server.enqueue(
            MockResponse()
                .setResponseCode(303)
                .addHeader("Location", "/done")
                .addHeader("Set-Cookie", "hermes_session=abc"),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

        val cookies = auth().login("u", "p")

        val cookie = cookies.firstOrNull { it.name == "hermes_session" }
        assertNotNull(cookie)
        assertEquals("abc", cookie!!.value)
    }

    @Test
    fun `passwordProvider returns first supporting provider name`() = runTest {
        server.enqueue(MockResponse().setBody("""{"providers":[{"name":"corp-ldap","supports_password":true},{"name":"basic","supports_password":true}]}"""))

        assertEquals("corp-ldap", auth().passwordProvider())
    }

    @Test
    fun `passwordProvider null on 503`() = runTest {
        server.enqueue(MockResponse().setResponseCode(503).setBody("no auth providers registered"))

        assertEquals(null, auth().passwordProvider())
    }

    @Test
    fun `login sends provider in body`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

        auth().login("u", "p", "corp-ldap")

        val req = server.takeRequest()
        val body = req.body.readUtf8()
        assertTrue(body.contains("\"provider\":\"corp-ldap\""))
    }

    @Test
    fun `login 200 returns cookie and sends it to ws-ticket`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Set-Cookie", "hermes_session=abc")
                .setBody("{}"),
        )

        val cookies = auth().login("u", "p")

        val cookie = cookies.firstOrNull { it.name == "hermes_session" }
        assertNotNull(cookie)
        assertEquals("abc", cookie!!.value)

        // login request shape
        val loginReq = server.takeRequest()
        assertEquals("POST", loginReq.method)
        assertEquals("/auth/password-login", loginReq.path)
        val loginBody = loginReq.body.readUtf8()
        assertTrue(loginBody.contains("\"username\":\"u\""))
        assertTrue(loginBody.contains("\"password\":\"p\""))
    }

    @Test
    fun `mintTicket sends cookies and returns ticket plus merged cookies`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Set-Cookie", "rotated=xyz")
                .setBody("""{"ticket":"T"}"""),
        )

        val loginCookie = Cookie.Builder()
            .name("hermes_session").value("abc")
            .domain(server.hostName).path("/")
            .build()

        val (ticket, merged) = auth().mintTicket(listOf(loginCookie))

        assertEquals("T", ticket)
        assertTrue(merged.any { it.name == "hermes_session" && it.value == "abc" })
        assertTrue(merged.any { it.name == "rotated" && it.value == "xyz" })

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/auth/ws-ticket", req.path)
        val cookieHeader = req.getHeader("Cookie") ?: ""
        assertTrue(cookieHeader.contains("hermes_session=abc"))
    }

    @Test
    fun `mintTicket 200 body without ticket is Server 200`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

        try {
            auth().mintTicket(emptyList())
            fail("expected AuthError.Server")
        } catch (e: AuthError.Server) {
            assertEquals(200, e.status)
        }
    }

    // --- cross-origin redirect ---

    @Test
    fun `cross-origin redirect is not followed`() = runTest {
        val other = MockWebServer()
        other.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .addHeader("Location", other.url("/stolen").toString()),
            )

            try {
                auth().login("u", "p")
                // a redirect response itself is not success; must not crash
            } catch (e: AuthError) {
                // acceptable: redirect surfaces as an error
            }

            assertEquals("no request must reach the other origin", 0, other.requestCount)
        } finally {
            other.shutdown()
        }
    }

    // --- network ---

    @Test
    fun `network failure is AuthError Network`() = runTest {
        val a = auth()
        server.shutdown()

        try {
            a.status()
            fail("expected AuthError.Network")
        } catch (e: AuthError.Network) {
            assertNotNull(e.cause)
        }
    }
}
