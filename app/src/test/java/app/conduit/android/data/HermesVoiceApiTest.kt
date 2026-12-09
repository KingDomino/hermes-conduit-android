package app.conduit.android.data

import app.conduit.android.push.DashboardRequest
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.Base64

class HermesVoiceApiTest {
    private class Fake(val answer: JsonObject) : DashboardRequest {
        var method = ""; var path = ""; var profile = ""; var body: JsonObject? = null
        override suspend fun request(method: String, path: String, profile: String, query: List<Pair<String, String>>, body: JsonObject?): JsonObject {
            this.method = method; this.path = path; this.profile = profile; this.body = body
            return answer
        }
    }

    @Test fun transcribePostsTheClipAndTrimsTheWords() = runBlocking {
        val fake = Fake(buildJsonObject { put("transcript", "  hello there \n") })
        val text = HermesVoiceApi(fake, { "work" }).transcribe("data:audio/wav;base64,AAAA")
        assertEquals("hello there", text)
        assertEquals("POST", fake.method)
        assertEquals("/api/audio/transcribe", fake.path)
        assertEquals("work", fake.profile)
        assertEquals("data:audio/wav;base64,AAAA", (fake.body!!["data_url"] as JsonPrimitive).content)
        assertEquals("audio/wav", (fake.body!!["mime_type"] as JsonPrimitive).content)
    }

    @Test fun transcribeAcceptsTextAndQuietAudioIsEmpty() = runBlocking {
        assertEquals("hi", HermesVoiceApi(Fake(buildJsonObject { put("text", "hi") }), { "p" }).transcribe("x"))
        assertEquals("", HermesVoiceApi(Fake(buildJsonObject { put("transcript", "") }), { "p" }).transcribe("x"))
    }

    @Test fun transcribeFailuresReadWell() = runBlocking {
        try {
            HermesVoiceApi(Fake(buildJsonObject { put("error", "boom at https://x.example/a") }), { "p" }).transcribe("x")
            fail()
        } catch (e: IOException) { assertEquals("boom at", e.message) }
        try {
            HermesVoiceApi(Fake(buildJsonObject { }), { "p" }).transcribe("x")
            fail()
        } catch (e: IOException) { assertEquals("Hermes didn't send back what you said. Try again.", e.message) }
    }

    @Test fun speakDecodesTheAudio() = runBlocking {
        val audio = byteArrayOf(1, 2, 3, 4)
        val url = "data:audio/mpeg;base64," + Base64.getEncoder().encodeToString(audio)
        val fake = Fake(buildJsonObject { put("data_url", url) })
        assertTrue(HermesVoiceApi(fake, { "p" }).speak("Hi").contentEquals(audio))
        assertEquals("/api/audio/speak", fake.path)
        assertEquals("Hi", (fake.body!!["text"] as JsonPrimitive).content)
        try {
            HermesVoiceApi(Fake(buildJsonObject { put("dataUrl", "nope") }), { "p" }).speak("Hi")
            fail()
        } catch (e: IOException) { assertEquals("Hermes returned invalid fallback audio.", e.message) }
    }
}
