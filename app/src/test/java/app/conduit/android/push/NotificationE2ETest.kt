package app.conduit.android.push

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The port against vectors produced by the host's own implementation
 * (`~/.hermes/plugins/conduit_push/e2e.py`), compressed and uncompressed, so
 * the two sides can't drift apart.
 */
class NotificationE2ETest {

    private val vectors: JsonObject = Json.parseToJsonElement(
        checkNotNull(javaClass.classLoader?.getResource("fixtures/e2e_vectors.json")) { "e2e vectors missing" }
            .readText(),
    ).jsonObject

    private val secret = NotificationE2E.base64UrlDecoded(vectors["secret"]!!.jsonPrimitive.content)!!
    private val kid = vectors["kid"]!!.jsonPrimitive.content
    private val installationId = vectors["installation_id"]!!.jsonPrimitive.content
    private val gatewayId = vectors["gateway_id"]!!.jsonPrimitive.content
    private val iat = vectors["iat"]!!.jsonPrimitive.content.toLong()

    private val record = NotificationE2E.KeyRecord(
        kid = kid,
        secret = secret,
        installationId = installationId,
        gatewayId = gatewayId,
        dashboardId = "11111111-1111-1111-1111-111111111111",
        profile = "default",
        createdAt = iat * 1000,
    )

    private fun case(name: String): JsonObject = vectors[name]!!.jsonObject
    private fun payload(name: String): JsonObject = case(name)["payload"]!!.jsonObject
    private fun content(name: String): JsonObject = case(name)["content"]!!.jsonObject

    private fun evaluate(name: String, now: Long, records: List<NotificationE2E.KeyRecord> = listOf(record)) =
        NotificationE2E.evaluate(
            userInfo = payload(name),
            records = records,
            knownGatewayIds = emptySet(),
            keysProvisioned = true,
            now = now,
        )

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    @Test
    fun `derived keys match the plugin's`() {
        val keys = NotificationE2E.keys(secret)
        val expected = vectors["keys"]!!.jsonObject
        assertEquals(expected["push"]!!.jsonPrimitive.content, keys.push.toHex())
        assertEquals(expected["answer"]!!.jsonPrimitive.content, keys.answer.toHex())
    }

    @Test
    fun `an uncompressed push verifies and decrypts`() {
        assertEquals(0, case("uncompressed")["payload"]!!.jsonObject["conduit_e2e"]!!.jsonObject["z"]!!.jsonPrimitive.content.toInt())
        val evaluation = evaluate("uncompressed", now = iat * 1000 + 1_000)
        assertTrue(evaluation is NotificationE2E.Evaluation.Verified)
        val verified = evaluation as NotificationE2E.Evaluation.Verified
        assertEquals("response.ready", verified.type)
        assertEquals(content("uncompressed"), verified.content)
        // Routing carries the pairing it was provisioned for, and no banner text.
        val routed = verified.routingPayload()
        assertEquals(gatewayId, routed["gateway_id"]!!.jsonPrimitive.content)
        assertEquals("durable-789", routed["stored_session_id"]!!.jsonPrimitive.content)
        assertNull(routed["title"])
        assertNull(routed["body"])
    }

    @Test
    fun `a compressed push verifies and decrypts`() {
        assertEquals(1, case("compressed")["payload"]!!.jsonObject["conduit_e2e"]!!.jsonObject["z"]!!.jsonPrimitive.content.toInt())
        val evaluation = evaluate("compressed", now = iat * 1000 + 1_000)
        assertTrue(evaluation is NotificationE2E.Evaluation.Verified)
        val verified = evaluation as NotificationE2E.Evaluation.Verified
        assertEquals("approval.needed", verified.type)
        assertEquals(content("compressed"), verified.content)
    }

    @Test
    fun `a tampered ciphertext is untrusted`() {
        val envelope = payload("uncompressed")["conduit_e2e"]!!.jsonObject
        val ciphertext = NotificationE2E.base64UrlDecoded(envelope["ct"]!!.jsonPrimitive.content)!!
        ciphertext[0] = (ciphertext[0].toInt() xor 0x01).toByte()
        val tampered = JsonObject(
            payload("uncompressed").toMutableMap().apply {
                put(
                    "conduit_e2e",
                    JsonObject(
                        envelope.toMutableMap().apply {
                            put("ct", kotlinx.serialization.json.JsonPrimitive(NotificationE2E.base64Url(ciphertext)))
                        },
                    ),
                )
            },
        )
        val evaluation = NotificationE2E.evaluate(
            userInfo = tampered,
            records = listOf(record),
            knownGatewayIds = emptySet(),
            keysProvisioned = true,
            now = iat * 1000 + 1_000,
        )
        assertEquals(NotificationE2E.Evaluation.Untrusted("response.ready"), evaluation)
    }

    @Test
    fun `a push past its freshness window is untrusted`() {
        assertTrue(evaluate("uncompressed", now = iat * 1000 + NotificationE2E.maxAgeMs + 1) is NotificationE2E.Evaluation.Untrusted)
    }

    @Test
    fun `a push from too far in the future is untrusted`() {
        assertTrue(evaluate("uncompressed", now = iat * 1000 - NotificationE2E.maxClockSkewMs - 1) is NotificationE2E.Evaluation.Untrusted)
    }

    @Test
    fun `a push sealed with a key this phone doesn't hold is untrusted`() {
        assertTrue(evaluate("uncompressed", now = iat * 1000, records = emptyList()) is NotificationE2E.Evaluation.Untrusted)
    }

    @Test
    fun `plaintext is legacy before any key is stored`() {
        val plaintext = JsonObject(mapOf("conduit" to JsonObject(mapOf("type" to kotlinx.serialization.json.JsonPrimitive("response.ready")))))
        assertEquals(
            NotificationE2E.Evaluation.Legacy,
            NotificationE2E.evaluate(plaintext, emptyList(), emptySet(), keysProvisioned = false),
        )
    }

    @Test
    fun `plaintext naming a keyed pairing is untrusted once a key is held`() {
        val plaintext = JsonObject(
            mapOf(
                "conduit" to JsonObject(
                    mapOf(
                        "type" to kotlinx.serialization.json.JsonPrimitive("response.ready"),
                        "gateway_id" to kotlinx.serialization.json.JsonPrimitive(gatewayId),
                    ),
                ),
            ),
        )
        assertEquals(
            NotificationE2E.Evaluation.Untrusted("response.ready"),
            NotificationE2E.evaluate(plaintext, listOf(record), emptySet(), keysProvisioned = true),
        )
    }

    @Test
    fun `plaintext from a pairing known before the first key stays trusted`() {
        val keyless = "aaaaaaaa-0000-0000-0000-000000000000"
        val plaintext = JsonObject(
            mapOf(
                "conduit" to JsonObject(
                    mapOf(
                        "type" to kotlinx.serialization.json.JsonPrimitive("response.ready"),
                        "gateway_id" to kotlinx.serialization.json.JsonPrimitive(keyless),
                    ),
                ),
            ),
        )
        assertEquals(
            NotificationE2E.Evaluation.Legacy,
            NotificationE2E.evaluate(plaintext, listOf(record), setOf(keyless), keysProvisioned = true),
        )
    }

    @Test
    fun `a redelivered push is a replay only once`() {
        val seen = MemorySeenStore()
        val replayKey = "${kid}:response.ready:0123456789abcdef0123456789abcdef"
        assertTrue(seen.insert(replayKey, "delivered", now = iat * 1000))
        assertFalse(seen.insert(replayKey, "delivered", now = iat * 1000 + 5_000))
    }

    @Test
    fun `an envelope with a malformed key id is not read`() {
        val envelope = payload("uncompressed")["conduit_e2e"]!!.jsonObject
        val bad = JsonObject(envelope.toMutableMap().apply { put("kid", kotlinx.serialization.json.JsonPrimitive("nope")) })
        assertNull(NotificationE2E.Envelope.parse(bad))
    }

    @Test
    fun `base64url round trips without padding`() {
        val bytes = ByteArray(32) { it.toByte() }
        val encoded = NotificationE2E.base64Url(bytes)
        assertFalse(encoded.contains('='))
        assertArrayEquals(bytes, NotificationE2E.base64UrlDecoded(encoded))
    }
}
