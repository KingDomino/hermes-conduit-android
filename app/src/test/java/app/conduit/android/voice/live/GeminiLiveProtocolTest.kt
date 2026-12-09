package app.conduit.android.voice.live

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class GeminiLiveProtocolTest {
    private fun b64(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)

    @Test fun setupCarriesModelInstructionToolsAndOptsIntoResumption() {
        val setup = GeminiLiveProtocol.setupMessage(
            model = "gemini-4-live",
            systemInstruction = "be brief",
            functions = GeminiLiveInstructions.functions,
            voice = "Puck",
            resumptionHandle = "h1",
        )["setup"]!!.jsonObject
        assertEquals("models/gemini-4-live", setup["model"]!!.jsonPrimitive.content)
        assertEquals("be brief", setup["systemInstruction"]!!.jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        val tools = setup["tools"]!!.jsonArray
        assertEquals(2, tools.size)
        val names = tools[0].jsonObject["functionDeclarations"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }
        assertEquals(listOf("ask_thread", "end_conversation"), names)
        assertTrue(tools[1].jsonObject.containsKey("googleSearch"))
        assertEquals("h1", setup["sessionResumption"]!!.jsonObject["handle"]!!.jsonPrimitive.content)
        assertEquals(
            "Puck",
            setup["generationConfig"]!!.jsonObject["speechConfig"]!!.jsonObject["voiceConfig"]!!.jsonObject["prebuiltVoiceConfig"]!!.jsonObject["voiceName"]!!.jsonPrimitive.content,
        )
        assertEquals("START_OF_ACTIVITY_INTERRUPTS", setup["realtimeInputConfig"]!!.jsonObject["activityHandling"]!!.jsonPrimitive.content)
        assertTrue(setup.containsKey("inputAudioTranscription"))
    }

    @Test fun setupWithoutHandleOrVoiceStillOptsIntoResumption() {
        val setup = GeminiLiveProtocol.setupMessage(systemInstruction = "x", functions = emptyList(), googleSearch = false)["setup"]!!.jsonObject
        assertEquals(JsonObject(emptyMap()), setup["sessionResumption"])
        assertEquals(1, setup["tools"]!!.jsonArray.size)
        assertTrue(!setup["generationConfig"]!!.jsonObject.containsKey("speechConfig"))
    }

    @Test fun audioFrameIsBase64WithTheRate() {
        val frame = GeminiLiveProtocol.audioMessage(byteArrayOf(1, 2, 3))["realtimeInput"]!!.jsonObject["audio"]!!.jsonObject
        assertEquals("audio/pcm;rate=16000", frame["mimeType"]!!.jsonPrimitive.content)
        assertEquals(b64(byteArrayOf(1, 2, 3)), frame["data"]!!.jsonPrimitive.content)
    }

    @Test fun textTurnCompletesAndContextNoteDoesNot() {
        assertEquals(JsonPrimitive(true), GeminiLiveProtocol.textTurnMessage("hi")["clientContent"]!!.jsonObject["turnComplete"])
        assertEquals(JsonPrimitive(false), GeminiLiveProtocol.contextNoteMessage("hi")["clientContent"]!!.jsonObject["turnComplete"])
    }

    @Test fun toolResponseSendsSchedulingBothPlaces() {
        val r = GeminiLiveProtocol.toolResponseMessage("c1", "ask_thread", mapOf("status" to "started"), GeminiLiveProtocol.Scheduling.Silent)
            .let { it["toolResponse"]!!.jsonObject["functionResponses"]!!.jsonArray[0].jsonObject }
        assertEquals("c1", r["id"]!!.jsonPrimitive.content)
        assertEquals("SILENT", r["scheduling"]!!.jsonPrimitive.content)
        assertEquals("SILENT", r["response"]!!.jsonObject["scheduling"]!!.jsonPrimitive.content)
        assertEquals("started", r["response"]!!.jsonObject["status"]!!.jsonPrimitive.content)
        val bare = GeminiLiveProtocol.toolResponseMessage("c2", "end_conversation", mapOf("status" to "ending"), null)
            .let { it["toolResponse"]!!.jsonObject["functionResponses"]!!.jsonArray[0].jsonObject }
        assertNull(bare["scheduling"])
    }

    @Test fun decodesAFrameWithSeveralEvents() {
        val pcm = byteArrayOf(9, 8, 7, 6)
        val frame = """{"serverContent":{"modelTurn":{"parts":[{"inlineData":{"mimeType":"audio/pcm;rate=24000","data":"${b64(pcm)}"}}]},
            "inputTranscription":{"text":"hello"},"outputTranscription":{"text":"hi there"},"turnComplete":true}}"""
        val events = GeminiLiveProtocol.decode(frame)
        assertEquals(4, events.size)
        val audio = events[0] as GeminiLiveProtocol.ServerEvent.Audio
        assertEquals(24000, audio.sampleRate)
        assertTrue(pcm.contentEquals(audio.pcm))
        assertEquals(GeminiLiveProtocol.ServerEvent.InputTranscription("hello"), events[1])
        assertEquals(GeminiLiveProtocol.ServerEvent.OutputTranscription("hi there"), events[2])
        assertEquals(GeminiLiveProtocol.ServerEvent.TurnComplete, events[3])
    }

    @Test fun decodesInterruptSetupAndGarbage() {
        assertEquals(listOf(GeminiLiveProtocol.ServerEvent.SetupComplete), GeminiLiveProtocol.decode("""{"setupComplete":{}}"""))
        assertEquals(listOf(GeminiLiveProtocol.ServerEvent.Interrupted), GeminiLiveProtocol.decode("""{"serverContent":{"interrupted":true}}"""))
        assertTrue(GeminiLiveProtocol.decode("not json").isEmpty())
        assertTrue(GeminiLiveProtocol.decode("[1]").isEmpty())
    }

    @Test fun audioWithoutARateUsesTheOutputRateAndOtherMimeTypesAreSkipped() {
        val frame = """{"serverContent":{"modelTurn":{"parts":[
            {"inlineData":{"mimeType":"audio/pcm","data":"AQI="}},
            {"inlineData":{"mimeType":"image/png","data":"AQI="}},
            {"text":"ignored"}]}}}"""
        val events = GeminiLiveProtocol.decode(frame)
        assertEquals(1, events.size)
        assertEquals(24000, (events[0] as GeminiLiveProtocol.ServerEvent.Audio).sampleRate)
    }

    @Test fun decodesToolCallsWithStringifiedArguments() {
        val frame = """{"toolCall":{"functionCalls":[{"id":"a","name":"ask_thread","args":{"request":"look up x","n":3,"list":[1,2],"flag":true}},{"name":"no id"}]}}"""
        val call = (GeminiLiveProtocol.decode(frame).single() as GeminiLiveProtocol.ServerEvent.ToolCall).calls.single()
        assertEquals("a", call.id)
        assertEquals("look up x", call.arguments["request"])
        assertEquals("3", call.arguments["n"])
        assertEquals("[1,2]", call.arguments["list"])
        assertEquals("true", call.arguments["flag"])
    }

    @Test fun decodesCancellationGoAwayAndResumption() {
        assertEquals(
            listOf(GeminiLiveProtocol.ServerEvent.ToolCallCancellation(listOf("a", "b"))),
            GeminiLiveProtocol.decode("""{"toolCallCancellation":{"ids":["a","b"]}}"""),
        )
        assertEquals(
            listOf(GeminiLiveProtocol.ServerEvent.GoAway(9.5)),
            GeminiLiveProtocol.decode("""{"goAway":{"timeLeft":"9.5s"}}"""),
        )
        assertEquals(
            listOf(GeminiLiveProtocol.ServerEvent.ResumptionUpdate("h2", true)),
            GeminiLiveProtocol.decode("""{"sessionResumptionUpdate":{"newHandle":"h2","resumable":true}}"""),
        )
        assertEquals(
            listOf(GeminiLiveProtocol.ServerEvent.ResumptionUpdate(null, false)),
            GeminiLiveProtocol.decode("""{"sessionResumptionUpdate":{"newHandle":""}}"""),
        )
    }

    @Test fun sampleRateAndDurationParsing() {
        assertEquals(24000, GeminiLiveProtocol.sampleRate("audio/pcm;rate=24000"))
        assertEquals(16000, GeminiLiveProtocol.sampleRate("audio/pcm; Rate = 16000"))
        assertNull(GeminiLiveProtocol.sampleRate("audio/pcm"))
        assertNull(GeminiLiveProtocol.sampleRate("audio/pcm;rate=0"))
        assertEquals(10.0, GeminiLiveProtocol.duration(JsonPrimitive("10s"))!!, 0.0)
        assertNull(GeminiLiveProtocol.duration(JsonPrimitive("soon")))
    }
}
