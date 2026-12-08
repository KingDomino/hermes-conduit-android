package app.conduit.android.push

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * The pairing flow iOS `PushNotificationService` runs: a relay code, the
 * plugin claim over the dashboard connection, then the encryption key.
 */
class PushServiceTest {

    private lateinit var server: MockWebServer
    private val now = 1_800_000_000_000L
    private val installation = "inst-1"
    private val credential = "inst-1.secret"

    private val e2ePath = "/api/plugins/conduit_push/e2e"
    private val pairPath = "/api/plugins/conduit_push/pair"

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun relayUrl(): String = server.url("/").toString().trimEnd('/')

    private class DashboardCall(
        val method: String,
        val path: String,
        val profile: String,
        val query: List<Pair<String, String>>,
        val body: JsonObject?,
    )

    private class FakeDashboard : DashboardRequest {
        val calls = mutableListOf<DashboardCall>()
        var status: JsonObject = JsonObject(emptyMap())
        var pair: JsonObject = JsonObject(emptyMap())
        var provision: (JsonObject) -> JsonObject = { body ->
            buildJsonObject {
                put("ok", true)
                put("kid", (body["kid"] as? JsonPrimitive)?.content ?: "")
            }
        }

        override suspend fun request(
            method: String,
            path: String,
            profile: String,
            query: List<Pair<String, String>>,
            body: JsonObject?,
        ): JsonObject {
            calls += DashboardCall(method, path, profile, query, body)
            return when (path) {
                "/api/plugins/conduit_push/e2e" -> if (method == "GET") status else provision(requireNotNull(body))
                "/api/plugins/conduit_push/pair" -> pair
                else -> JsonObject(emptyMap())
            }
        }
    }

    private class FakeToken(var value: String = "fcm:token-1") : MessagingToken {
        var deleted = false
        override suspend fun token(): String = value
        override suspend fun delete() {
            deleted = true
        }
    }

    private fun store(): InMemoryPushStore = InMemoryPushStore().apply {
        relayUrl = relayUrl()
        registration = RelayRegistration(relayUrl(), installation, credential, "fcm:token-1", NotificationPreferences())
    }

    private fun service(
        store: PushStore,
        dashboard: DashboardRequest,
        tokens: MessagingToken = FakeToken(),
        onPaired: suspend () -> Unit = {},
    ) = PushService(
        store = store,
        relay = RelayClient(OkHttpClient()),
        tokens = tokens,
        dashboard = dashboard,
        deviceName = "Pixel Test",
        baseUrl = { "https://dash.test" },
        now = { now },
        onPaired = onPaired,
    )

    private fun str(value: String): JsonPrimitive = JsonPrimitive(value)
    private fun obj(vararg pairs: Pair<String, JsonElement>): JsonObject = JsonObject(pairs.toMap())

    private fun statusFor(
        installationId: String = installation,
        gatewayId: String = "gw-1",
        kid: String? = null,
        rotate: Boolean = false,
        devices: List<JsonObject> = emptyList(),
    ): JsonObject = obj(
        "ok" to JsonPrimitive(true),
        "paired" to JsonPrimitive(true),
        "crypto" to JsonPrimitive(true),
        "installation_id" to str(installationId),
        "gateway_id" to str(gatewayId),
        "e2e" to (kid?.let { obj("kid" to str(it)) } ?: JsonObject(emptyMap())),
        "rotate" to JsonPrimitive(rotate),
        "devices" to JsonArray(devices),
    )

    private fun device(installationId: String, name: String, main: Boolean): JsonObject = obj(
        "installation_id" to str(installationId),
        "gateway_id" to str("gw-$installationId"),
        "device_name" to str(name),
        "main" to JsonPrimitive(main),
        "relay_rejected" to JsonPrimitive(false),
    )

    @Test
    fun `pair claims a relay code then hands over an encryption key`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(201)
                .setBody("""{"pairing_code":"ABCDE-FGHJK","expires_at":"2026-12-08T10:00:00Z"}"""),
        )
        val dashboard = FakeDashboard().apply {
            pair = obj(
                "ok" to JsonPrimitive(true),
                "paired" to JsonPrimitive(true),
                "installation_id" to str(installation),
                "gateway_id" to str("gw-1"),
            )
            status = statusFor(devices = listOf(device(installation, "Pixel Test", true)))
        }
        val store = store()
        var pairedCalls = 0

        service(store, dashboard, onPaired = { pairedCalls++ }).pair("work")

        // The relay minted the code for this phone, bound to the saved dashboard.
        val relayRequest = server.takeRequest()
        assertEquals("POST", relayRequest.method)
        assertEquals("/v1/installations/inst-1/pairings", relayRequest.path)
        assertEquals("Bearer inst-1.secret", relayRequest.getHeader("Authorization"))
        val dashboardId =
            Json.parseToJsonElement(relayRequest.body.readUtf8()).jsonObject["dashboard_id"]!!.jsonPrimitive.content
        assertTrue(Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$").matches(dashboardId))

        // The plugin claimed it over the signed-in connection, the way iOS asks.
        val claim = dashboard.calls.first { it.path == pairPath }
        assertEquals("POST", claim.method)
        assertEquals("work", claim.profile)
        val claimBody = claim.body!!
        assertEquals("ABCDE-FGHJK", claimBody["pairing_code"]!!.jsonPrimitive.content)
        assertEquals(relayUrl(), claimBody["relay_url"]!!.jsonPrimitive.content)
        assertTrue(claimBody["also"]!!.jsonPrimitive.boolean)
        assertFalse(claimBody["auto"]!!.jsonPrimitive.boolean)
        assertEquals(installation, claimBody["installation_id"]!!.jsonPrimitive.content)
        assertEquals("Pixel Test", claimBody["device_name"]!!.jsonPrimitive.content)

        // The key the pairing seals with, for this phone's own pairing.
        val status = dashboard.calls.first { it.path == e2ePath && it.method == "GET" }
        assertEquals(listOf("installation_id" to installation), status.query)
        val handover = dashboard.calls.first { it.path == e2ePath && it.method == "POST" }.body!!
        assertEquals(installation, handover["installation_id"]!!.jsonPrimitive.content)
        assertEquals("gw-1", handover["gateway_id"]!!.jsonPrimitive.content)
        val kid = handover["kid"]!!.jsonPrimitive.content
        assertTrue(Regex("^[0-9a-f]{32}$").matches(kid))
        val secret = NotificationE2E.base64UrlDecoded(handover["secret"]!!.jsonPrimitive.content)!!
        assertEquals(32, secret.size)

        // Saved only once the host confirmed that key, and relied on after.
        assertTrue(store.keysProvisioned)
        val records = store.keyRecords()
        assertEquals(1, records.size)
        assertEquals(kid, records[0].kid)
        assertEquals("gw-1", records[0].gatewayId)
        assertEquals("work", records[0].profile)
        assertEquals(installation, records[0].installationId)
        assertEquals(dashboardId, records[0].dashboardId)
        assertEquals(1, pairedCalls)
    }

    @Test
    fun `pair needs this phone registered`() = runBlocking {
        val store = InMemoryPushStore().apply { relayUrl = relayUrl() }
        try {
            service(store, FakeDashboard()).pair("work")
            fail("pairing without a registration should be refused")
        } catch (e: PushException) {
            assertTrue(e.message!!.contains("Turn on notifications"))
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a pairing the plugin doesn't confirm fails`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"pairing_code":"ABCDE-FGHJK"}"""))
        val dashboard = FakeDashboard().apply {
            pair = obj("ok" to JsonPrimitive(true), "installation_id" to str("another-device"))
        }
        try {
            service(store(), dashboard).pair("work")
            fail("a pairing for another device should be refused")
        } catch (e: PushException) {
            assertTrue(e.message!!.contains("didn't confirm"))
        }
        // No key is handed over for a pairing that isn't this phone's.
        assertTrue(dashboard.calls.none { it.path == e2ePath })
    }

    @Test
    fun `status says which device the profile notifies`() = runBlocking {
        val dashboard = FakeDashboard().apply {
            status = statusFor(devices = listOf(device(installation, "Pixel Test", true), device("other", "iPhone", false)))
        }
        val store = store()
        val status = service(store, dashboard).status("work")

        assertEquals(ProfilePairing.ThisDevice, status.pairing)
        assertEquals(2, status.devices.size)
        assertEquals("Pixel Test", status.devices[0].name)
        assertTrue(status.devices[0].isMain)
        assertEquals("iPhone", status.devices[1].name)
        assertFalse(status.devices[1].isMain)
        // The host already holds this phone's pairing but no key: one is made.
        assertTrue(dashboard.calls.any { it.path == e2ePath && it.method == "POST" })
    }

    @Test
    fun `status for another device routes nothing and hands over no key`() = runBlocking {
        val dashboard = FakeDashboard().apply { status = statusFor(installationId = "other") }

        val status = service(store(), dashboard).status("work")

        assertEquals(ProfilePairing.OtherDevice, status.pairing)
        assertTrue(dashboard.calls.none { it.path == e2ePath && it.method == "POST" })
    }

    @Test
    fun `status reports an unpaired profile`() = runBlocking {
        val dashboard = FakeDashboard().apply {
            status = obj("ok" to JsonPrimitive(true), "paired" to JsonPrimitive(false), "crypto" to JsonPrimitive(true))
        }

        val status = service(store(), dashboard).status("work")

        assertEquals(ProfilePairing.Unpaired, status.pairing)
        assertTrue(status.devices.isEmpty())
    }

    @Test
    fun `a key this phone already holds is left alone`() = runBlocking {
        val store = store()
        val held = NotificationE2E.KeyRecord(
            kid = "a".repeat(32),
            secret = ByteArray(32),
            installationId = installation,
            gatewayId = "gw-1",
            dashboardId = null,
            profile = "work",
            createdAt = now - 1000,
        )
        store.saveKey(held)
        val dashboard = FakeDashboard().apply { status = statusFor(kid = held.kid) }

        service(store, dashboard).status("work")

        assertTrue(dashboard.calls.none { it.path == e2ePath && it.method == "POST" })
        assertEquals(1, store.keyRecords().size)
    }

    @Test
    fun `status rotates the key when the host asks and keeps the old one`() = runBlocking {
        val store = store()
        val held = NotificationE2E.KeyRecord(
            kid = "b".repeat(32),
            secret = ByteArray(32),
            installationId = installation,
            gatewayId = "gw-1",
            dashboardId = null,
            profile = "work",
            createdAt = now - 1000,
        )
        store.saveKey(held)
        val dashboard = FakeDashboard().apply { status = statusFor(kid = held.kid, rotate = true) }

        service(store, dashboard).status("work")

        val handover = dashboard.calls.first { it.path == e2ePath && it.method == "POST" }
        assertNotNull(handover.body)
        val records = store.keyRecords()
        assertEquals(2, records.size)
        val replaced = records.first { it.kid == held.kid }
        assertEquals(now, replaced.retiredAt)
        val fresh = records.first { it.kid != held.kid }
        assertNull(fresh.retiredAt)
    }

    @Test
    fun `enable registers this phone at the relay`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(201)
                .setBody("""{"installation":{"id":"inst-9"},"credential":"inst-9.secret"}"""),
        )
        val store = InMemoryPushStore().apply { relayUrl = relayUrl() }
        val token = FakeToken("fcm:token-9")
        val push = service(store, FakeDashboard(), tokens = token)

        push.enable()

        val recorded = server.takeRequest()
        assertEquals("/v1/installations", recorded.path)
        assertEquals("fcm:token-9", Json.parseToJsonElement(recorded.body.readUtf8()).jsonObject["device_token"]!!.jsonPrimitive.content)
        assertTrue(push.isRegistered.value)
        assertEquals("inst-9", store.registration?.installationId)
        assertEquals("inst-9.secret", store.registration?.credential)
    }

    @Test
    fun `enable needs a relay to register with`() = runBlocking {
        val push = service(InMemoryPushStore(), FakeDashboard())
        try {
            push.enable()
            fail("enabling without a relay should be refused")
        } catch (e: PushException) {
            assertTrue(e.message!!.contains("relay's address"))
        }
    }

    @Test
    fun `an update the relay forgot remakes the registration`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"unauthorized"}"""))
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"installation":{"id":"inst-2"},"credential":"inst-2.secret"}"""))
        val store = store()
        val push = service(store, FakeDashboard())

        push.enable()

        assertEquals("PUT", server.takeRequest().method)
        assertEquals("POST", server.takeRequest().method)
        assertEquals("inst-2", store.registration?.installationId)
    }

    @Test
    fun `disable removes the registration and forgets the token`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(204))
        val store = store()
        val token = FakeToken()
        val push = service(store, FakeDashboard(), tokens = token)

        push.disable()

        val recorded = server.takeRequest()
        assertEquals("DELETE", recorded.method)
        assertEquals("/v1/installations/inst-1", recorded.path)
        assertNull(store.registration)
        assertFalse(push.isRegistered.value)
        assertTrue(token.deleted)
    }
}
