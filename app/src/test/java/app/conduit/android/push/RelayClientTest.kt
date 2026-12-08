package app.conduit.android.push

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** The relay's HTTP API as the app calls it (`relay/src/server.mjs`). */
class RelayClientTest {

    private lateinit var server: MockWebServer
    private val client = RelayClient(OkHttpClient())

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun relayUrl(): String = server.url("/").toString().trimEnd('/')

    @Test
    fun `relay calls time out and refuse to follow redirects off https`() {
        val shared = OkHttpClient.Builder().readTimeout(0, java.util.concurrent.TimeUnit.MILLISECONDS).build()
        val derived = RelayClient(shared).client

        assertEquals(RelayClient.CALL_TIMEOUT_SECONDS * 1000, derived.readTimeoutMillis.toLong())
        assertEquals(RelayClient.CALL_TIMEOUT_SECONDS * 1000, derived.callTimeoutMillis.toLong())
        assertFalse(derived.followSslRedirects)
        assertEquals(0, shared.readTimeoutMillis)
    }

    @Test
    fun `registration posts the app id, token and preferences`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(201).setBody(
                """{"installation":{"id":"inst-1"},"credential":"inst-1.secret","relay_url":"https://relay.test"}""",
            ),
        )

        val registration = client.register(relayUrl(), "abc123:APA91bTOKEN", NotificationPreferences())

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/v1/installations", recorded.path)
        val body = Json.parseToJsonElement(recorded.body.readUtf8()).jsonObject
        assertEquals(RelayClient.BUNDLE_ID, body["bundle_id"]!!.jsonPrimitive.content)
        assertEquals("abc123:APA91bTOKEN", body["device_token"]!!.jsonPrimitive.content)
        assertEquals("production", body["environment"]!!.jsonPrimitive.content)
        assertTrue(body["preferences"]!!.jsonObject["enabled"]!!.jsonPrimitive.content.toBoolean())
        assertEquals("inst-1", registration.installationId)
        assertEquals("inst-1.secret", registration.credential)
        assertEquals("https://relay.test", registration.relayUrl)
    }

    @Test
    fun `an update carries the bearer credential`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"installation":{"voip":false}}"""))

        val accepted = client.update(relayUrl(), "inst-1", "inst-1.secret", "new-token", NotificationPreferences())

        assertTrue(accepted)
        val recorded = server.takeRequest()
        assertEquals("PUT", recorded.method)
        assertEquals("/v1/installations/inst-1", recorded.path)
        assertEquals("Bearer inst-1.secret", recorded.getHeader("Authorization"))
        assertEquals(
            "new-token",
            Json.parseToJsonElement(recorded.body.readUtf8()).jsonObject["device_token"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun `an update the relay no longer knows says so instead of throwing`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"unauthorized"}"""))

        assertFalse(client.update(relayUrl(), "inst-1", "inst-1.secret", "new-token", NotificationPreferences()))
    }

    @Test
    fun `disable deletes the installation`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(204))

        client.delete(relayUrl(), "inst-1", "inst-1.secret")

        val recorded = server.takeRequest()
        assertEquals("DELETE", recorded.method)
        assertEquals("/v1/installations/inst-1", recorded.path)
        assertEquals("Bearer inst-1.secret", recorded.getHeader("Authorization"))
    }

    @Test
    fun `a pairing code is bound to the saved dashboard`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(201)
                .setBody("""{"pairing_code":"ABCDE-FGHJK","expires_at":"2026-12-08T10:00:00Z"}"""),
        )

        val pairing = client.createPairing(
            relayUrl = relayUrl(),
            installationId = "inst-1",
            credential = "inst-1.secret",
            dashboardId = "11111111-2222-3333-4444-555555555555",
        )

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/v1/installations/inst-1/pairings", recorded.path)
        assertEquals("Bearer inst-1.secret", recorded.getHeader("Authorization"))
        assertEquals(
            "11111111-2222-3333-4444-555555555555",
            Json.parseToJsonElement(recorded.body.readUtf8()).jsonObject["dashboard_id"]!!.jsonPrimitive.content,
        )
        assertEquals("ABCDE-FGHJK", pairing.code)
        assertEquals("2026-12-08T10:00:00Z", pairing.expiresAt)
    }

    @Test
    fun `a credential is never sent over a plain transport`() = runBlocking {
        try {
            client.register("http://example.com", "token", NotificationPreferences())
            fail("registration should have been refused")
        } catch (e: PushException) {
            assertTrue(e.message!!.contains("HTTPS"))
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `loopback http is allowed, as iOS allows it for development`() {
        assertTrue(RelayClient.allowsCredentialTransport("http://127.0.0.1:9120".toHttpUrl()))
        assertFalse(RelayClient.allowsCredentialTransport("http://192.168.1.10:9120".toHttpUrl()))
        assertTrue(RelayClient.allowsCredentialTransport("https://relay.test".toHttpUrl()))
    }

    @Test
    fun `a refusal a person can act on keeps its words`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":"token_proof_required"}"""))

        try {
            client.register(relayUrl(), "token", NotificationPreferences())
            fail("registration should have been refused")
        } catch (e: PushException) {
            assertTrue(e.message!!.contains("RELAY_TOKEN_PROOF=optional"))
        }
    }
}
