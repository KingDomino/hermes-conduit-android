package app.conduit.android.voice.live

import app.conduit.android.net.DashboardHttpException
import app.conduit.android.push.DashboardRequest
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class GeminiLiveTokenTest {
    private class Fake(val answer: (String, String) -> JsonObject) : DashboardRequest {
        val calls = mutableListOf<Triple<String, String, String>>()
        override suspend fun request(method: String, path: String, profile: String, query: List<Pair<String, String>>, body: JsonObject?): JsonObject {
            calls += Triple(method, path, profile)
            return answer(method, path)
        }
    }

    private fun obj(vararg pairs: Pair<String, Any>) = buildJsonObject {
        pairs.forEach { (k, v) -> when (v) { is Boolean -> put(k, v); else -> put(k, v.toString()) } }
    }

    @Test fun availabilityReadsTheModel() = runBlocking {
        val fake = Fake { _, _ -> obj("ok" to true, "available" to true, "model" to "gemini-4-live") }
        val a = GeminiLiveTokenClient(fake) { "work" }.availability()
        assertEquals(GeminiLiveAvailability.Available("gemini-4-live"), a)
        assertEquals(Triple("GET", "/api/plugins/conduit_push/gemini-live/status", "work"), fake.calls.single())
    }

    @Test fun availabilityKeepsTheHostsReason() {
        val a = GeminiLiveTokenClient.availability(obj("ok" to true, "available" to false, "reason" to "no_api_key"))
        assertEquals(GeminiLiveAvailability.Unavailable("no_api_key"), a)
        assertEquals(false, a.isAvailable)
    }

    @Test fun aMissingRouteMeansThePluginIsMissing() = runBlocking {
        val client = GeminiLiveTokenClient(Fake { _, _ -> throw DashboardHttpException(404, "") }) { "p" }
        assertEquals(GeminiLiveAvailability.PluginMissing, client.availability())
        try { client.freshToken(); fail() } catch (e: GeminiLiveTokenException) { assertTrue(e.message!!.isNotEmpty()) }
    }

    @Test fun otherErrorsPropagate() = runBlocking {
        val client = GeminiLiveTokenClient(Fake { _, _ -> throw DashboardHttpException(500, "boom") }) { "p" }
        try { client.availability(); fail() } catch (e: DashboardHttpException) { assertEquals(500, e.status) }
    }

    @Test fun tokenNeedsAWssUrl() {
        val good = GeminiLiveTokenClient.token(obj("ok" to true, "token" to "tok", "websocket_url" to "wss://g.example/ws?x=1", "voice" to "Puck"))
        assertEquals("models/gemini-4-live", good.model)
        assertEquals("wss://g.example/ws?x=1&access_token=tok", good.connectUrl)
        assertEquals("Puck", good.voice)
        listOf(
            obj("ok" to true, "token" to "t", "websocket_url" to "ws://insecure"),
            obj("ok" to true, "websocket_url" to "wss://x"),
            obj("ok" to true, "token" to "", "websocket_url" to "wss://x"),
        ).forEach {
            try { GeminiLiveTokenClient.token(it); fail() } catch (_: GeminiLiveTokenException) {}
        }
        try { GeminiLiveTokenClient.token(obj("ok" to false, "reason" to "no_api_key")); fail() } catch (_: GeminiLiveTokenException) {}
    }

    @Test fun tokenUrlKeepsAnExistingAccessToken() {
        val t = GeminiLiveToken("tok", "m", "wss://g/ws?access_token=already", null)
        assertEquals("wss://g/ws?access_token=already", t.connectUrl)
        assertEquals("wss://g/ws?access_token=a%2Bb", GeminiLiveToken("a+b", "m", "wss://g/ws", null).connectUrl)
    }

    @Test fun personalityIsTrimmedAndBounded() {
        assertNull(GeminiLiveTokenClient.personality(obj("ok" to true, "available" to false, "text" to "x")))
        assertNull(GeminiLiveTokenClient.personality(obj("ok" to true, "available" to true, "text" to "   ")))
        assertEquals("kind", GeminiLiveTokenClient.personality(obj("ok" to true, "available" to true, "text" to "  kind \n")))
        val long = "a".repeat(9000)
        assertEquals(8000, GeminiLiveTokenClient.personality(obj("ok" to true, "available" to true, "text" to long))!!.length)
    }

    @Test fun personalityFailuresAreQuiet() = runBlocking {
        assertNull(GeminiLiveTokenClient(Fake { _, _ -> throw DashboardHttpException(404, "") }) { "p" }.personality())
    }
}
