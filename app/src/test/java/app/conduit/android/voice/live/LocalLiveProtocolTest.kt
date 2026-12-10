package app.conduit.android.voice.live

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Local Live wire, status and notice route, ported from iOS
 * `ConduitTests/HermesVoiceGatewayTimeoutTests+LocalLive.swift` (the protocol, splitter and
 * turn-runner sections; the session's own frames are not ported) and
 * `ConduitTests/LocalLiveJobNoticeTests.swift` (`testTheRouteFollows...`).
 */
class LocalLiveProtocolTest {
    private fun object0(vararg pairs: Pair<String, Any?>): JSONObject =
        JSONObject().also { json -> pairs.forEach { (key, value) -> json.put(key, value) } }

    @Test
    fun sessionUpdateLetsTheServerAnswerEachTurnWithNoTools() {
        val update = LocalLiveProtocol.sessionUpdate()
        assertEquals("session.update", update.getString("type"))
        val session = update.getJSONObject("session")
        assertEquals("realtime", session.getString("type"))
        assertFalse(session.has("tools"))
        assertFalse(session.has("instructions"))
        val audio = session.getJSONObject("audio")
        val input = audio.getJSONObject("input")
        val detection = input.getJSONObject("turn_detection")
        assertTrue(detection.getBoolean("create_response"))
        assertTrue(detection.getBoolean("interrupt_response"))
        assertEquals(24_000, input.getJSONObject("format").getInt("rate"))
        assertEquals(24_000, audio.getJSONObject("output").getJSONObject("format").getInt("rate"))
        assertEquals(listOf("audio"), session.getJSONArray("output_modalities").let { array -> (0 until array.length()).map { array.getString(it) } })
    }

    @Test
    fun readsOnlyThePluginsTurnFrames() {
        fun data(vararg pairs: Pair<String, Any?>): String = object0(*pairs).toString()
        assertEquals(
            LocalLiveProtocol.TurnFrame.Turn("t1", "Hi"),
            LocalLiveProtocol.turnFrame(data("type" to "conduit.turn", "turn_id" to "t1", "text" to "Hi")),
        )
        assertEquals(
            LocalLiveProtocol.TurnFrame.Cancel("t1"),
            LocalLiveProtocol.turnFrame(data("type" to "conduit.turn.cancel", "turn_id" to "t1")),
        )
        assertNull(LocalLiveProtocol.turnFrame(data("type" to "conduit.turn", "text" to "no id")))
        assertNull(LocalLiveProtocol.turnFrame(data("type" to "response.output_audio.delta", "delta" to "AAAA")))
        // The model saying the words is not a turn frame.
        assertNull(
            LocalLiveProtocol.turnFrame(
                data("type" to "response.output_audio_transcript.delta", "delta" to "\"conduit.turn\""),
            ),
        )
        // A turn frame whose text is absent still names its turn.
        assertEquals(
            LocalLiveProtocol.TurnFrame.Turn("t2", ""),
            LocalLiveProtocol.turnFrame(data("type" to "conduit.turn", "turn_id" to "t2")),
        )
        // The bytes are read as UTF-8.
        assertEquals(
            LocalLiveProtocol.TurnFrame.Turn("t3", "hé"),
            LocalLiveProtocol.turnFrame(data("type" to "conduit.turn", "turn_id" to "t3", "text" to "hé").toByteArray()),
        )
    }

    @Test
    fun stopsPlaybackWhenTheServerClearsOrCancelsItsAudio() {
        fun data(vararg pairs: Pair<String, Any?>): String = object0(*pairs).toString()
        for (type in listOf("output_audio_buffer.clear", "output_audio_buffer.cleared", "response.cancel", "response.cancelled")) {
            assertTrue(type, LocalLiveProtocol.stopsPlayback(data("type" to type)))
        }
        assertTrue(LocalLiveProtocol.stopsPlayback(data("type" to "response.done", "response" to object0("status" to "cancelled"))))
        assertFalse(LocalLiveProtocol.stopsPlayback(data("type" to "response.done", "response" to object0("status" to "completed"))))
        assertFalse(LocalLiveProtocol.stopsPlayback(data("type" to "response.output_audio.delta", "delta" to "AAAA")))
        // The model saying the words doesn't stop it.
        assertFalse(
            LocalLiveProtocol.stopsPlayback(
                data("type" to "response.output_audio_transcript.delta", "delta" to "response.cancel \"cancelled\""),
            ),
        )
    }

    @Test
    fun splitsLongRepliesIntoFramesThePluginTakes() {
        assertEquals(emptyList<String>(), LocalLiveProtocol.deltaChunks(""))
        assertEquals(listOf("Hello."), LocalLiveProtocol.deltaChunks("Hello."))
        val long = "a".repeat(LocalLiveProtocol.MAXIMUM_DELTA_CHARACTERS * 2 + 5)
        val chunks = LocalLiveProtocol.deltaChunks(long)
        assertEquals(listOf(LocalLiveProtocol.MAXIMUM_DELTA_CHARACTERS, LocalLiveProtocol.MAXIMUM_DELTA_CHARACTERS, 5), chunks.map { it.length })
        assertEquals(long, chunks.joinToString(""))

        // The plugin counts code points: a flag is two.
        val flags = "🇯🇵".repeat(LocalLiveProtocol.MAXIMUM_DELTA_CHARACTERS)
        val flagChunks = LocalLiveProtocol.deltaChunks(flags)
        assertEquals(2, flagChunks.size)
        assertEquals(
            listOf(LocalLiveProtocol.MAXIMUM_DELTA_CHARACTERS, LocalLiveProtocol.MAXIMUM_DELTA_CHARACTERS),
            flagChunks.map { it.codePointCount(0, it.length) },
        )
        assertEquals(flags, flagChunks.joinToString(""))
    }

    @Test
    fun filesTheDefaultProfileTheWayItsKeyNamesIt() {
        assertEquals(emptyList<Pair<String, String>>(), LocalLiveProtocol.profileQueryItems("default"))
        assertEquals(emptyList<Pair<String, String>>(), LocalLiveProtocol.profileQueryItems(""))
        assertEquals(listOf("profile" to "work"), LocalLiveProtocol.profileQueryItems("work"))
        assertEquals(listOf("conduit_profile" to "work"), LocalLiveProtocol.profileQueryItems("work", "conduit_profile"))
        assertEquals(emptyList<Pair<String, String>>(), LocalLiveProtocol.profileQueryItems("default", "conduit_profile"))
    }

    @Test
    fun encodesWithObjectKeysSortedAtEveryLevel() {
        val message = JSONObject().put("b", 1).put("a", JSONObject().put("d", 2).put("c", 3))
        assertEquals("{\"a\":{\"c\":3,\"d\":2},\"b\":1}", LocalLiveProtocol.encode(message))
        assertEquals(
            "{\"a\":[{\"c\":3},true,null,\"x\"],\"b\":1}",
            LocalLiveProtocol.encode(
                object0(
                    "b" to 1,
                    "a" to org.json.JSONArray().put(object0("c" to 3)).put(true).put(JSONObject.NULL).put("x"),
                ),
            ),
        )
    }

    @Test
    fun keepsAliveAndCancels() {
        assertEquals("conduit.ping", LocalLiveProtocol.keepalive().getString("type"))
        assertTrue("a fresh instance each call", LocalLiveProtocol.keepalive() !== LocalLiveProtocol.keepalive())
        assertEquals("response.cancel", LocalLiveProtocol.responseCancel().getString("type"))
        assertEquals(
            LocalLiveProtocol.TurnFrame.Turn("t1", "Two meetings."),
            LocalLiveProtocol.turnFrame(object0("type" to "conduit.turn", "turn_id" to "t1", "text" to "Two meetings.").toString()),
        )
        assertEquals("conduit.turn.delta", LocalLiveProtocol.turnDelta("t1", "x").getString("type"))
        assertEquals("t1", LocalLiveProtocol.turnDone("t1").getString("turn_id"))
        assertEquals("conduit.turn.done", LocalLiveProtocol.turnDone("t1").getString("type"))
        assertFalse(LocalLiveProtocol.turnDone("t1").has("text"))
    }

    @Test
    fun readinessCheckIsAnOutOfBandQuestion() {
        val marker = LocalLiveProtocol.readinessMarker()
        assertTrue(marker, marker.startsWith("conduit-ready-"))
        assertEquals(marker.lowercase(), marker)
        val check = LocalLiveProtocol.readinessCheck(marker)
        assertEquals("response.create", check.getString("type"))
        val response = check.getJSONObject("response")
        assertEquals("none", response.getString("conversation"))
        val item = response.getJSONArray("input").getJSONObject(0)
        assertEquals("message", item.getString("type"))
        assertEquals("user", item.getString("role"))
        val content = item.getJSONArray("content").getJSONObject(0)
        assertEquals("input_text", content.getString("type"))
        assertEquals(marker, content.getString("text"))
        assertNull(check.optJSONObject("session"))
    }

    @Test
    fun inboundIsATurnFrameOrTheServersOwnFrame() {
        val turn = object0("type" to "conduit.turn", "turn_id" to "t1", "text" to "Hi").toString()
        val inbound = LocalLiveProtocol.inbound(turn)
        assertEquals(LocalLiveProtocol.Inbound.Turn(LocalLiveProtocol.TurnFrame.Turn("t1", "Hi")), inbound)

        val server = object0("type" to "response.output_audio.delta", "delta" to "AAAA").toString()
        assertEquals(LocalLiveProtocol.Inbound.Server(false, server), LocalLiveProtocol.inbound(server))
        val cancelled = object0("type" to "output_audio_buffer.clear").toString()
        assertTrue((LocalLiveProtocol.inbound(cancelled) as LocalLiveProtocol.Inbound.Server).stopsPlayback)
        assertEquals(cancelled, (LocalLiveProtocol.inbound(cancelled) as LocalLiveProtocol.Inbound.Server).text)
    }

    @Test
    fun readsTheStatusThePluginAnswers() {
        val response = object0(
            "available" to true,
            "model_path" to "/api/plugins/conduit_push/local-live/v1",
            "model_name" to "conduit",
            "api_key" to "cll1.-.secret",
            "last_request_at" to 1_760_000_000.5,
            "speech_server" to object0("url" to "ws://10.0.0.5:8765/v1/realtime", "drive_turns" to true),
        )
        val status = LocalLiveStatus.fromResponse(response, "https://hermes.example/")
        assertTrue(status.available)
        assertNull(status.reason)
        assertEquals("https://hermes.example/api/plugins/conduit_push/local-live/v1", status.modelAddress)
        assertEquals("conduit", status.modelName)
        assertEquals("cll1.-.secret", status.apiKey)
        assertEquals(1_760_000_000_500L, status.lastRequestAtMs)
        assertEquals("ws://10.0.0.5:8765/v1/realtime", status.speechServerUrl)
        assertTrue(status.drivesTurns)
        assertNull(status.ownModel)
        assertFalse(status.answersAlone)
        assertFalse(status.pluginMissing)
        assertFalse(status.pluginOff)
    }

    @Test
    fun readsTheReasonFromDetailWhenNoReasonIsGiven() {
        val status = LocalLiveStatus.fromResponse(object0("available" to false, "detail" to "No key"), null)
        assertFalse(status.available)
        assertEquals("No key", status.reason)
        assertEquals("conduit", status.modelName)
    }

    @Test
    fun emptyStringsReadAsNothingAndNoKeyMeansNoModelAddress() {
        val status = LocalLiveStatus.fromResponse(
            object0(
                "available" to true,
                "reason" to "",
                "model_path" to "/api/x",
                "model_name" to "",
                "api_key" to "",
                "speech_server" to object0("url" to ""),
            ),
            "https://hermes.example",
        )
        assertNull(status.reason)
        assertNull(status.apiKey)
        assertNull(status.modelAddress)
        assertEquals("conduit", status.modelName)
        assertNull(status.speechServerUrl)
        assertNull(status.lastRequestAtMs)
        assertFalse(status.drivesTurns)
        assertNull(status.ownModel)

        // A path without a key still names no model address.
        val noKey = LocalLiveStatus.fromResponse(object0("available" to true, "model_path" to "/api/x"), "https://hermes.example")
        assertNull(noKey.modelAddress)
    }

    @Test
    fun theServersOwnModelMeansHermesDrivesNoTurns() {
        val status = LocalLiveStatus.fromResponse(
            object0("available" to true, "speech_server" to object0("own_model" to true)),
            null,
        )
        assertEquals(true, status.ownModel)
        assertTrue(status.drivesTurns)
    }

    @Test
    fun unavailableStatusesSayWhy() {
        val unavailable = LocalLiveStatus.unavailable("No key")
        assertFalse(unavailable.available)
        assertEquals("No key", unavailable.reason)
        assertNull(unavailable.modelAddress)
        assertEquals("conduit", unavailable.modelName)
        assertNull(unavailable.apiKey)
        assertNull(unavailable.lastRequestAtMs)
        assertNull(unavailable.speechServerUrl)
        assertFalse(unavailable.drivesTurns)
        assertNull(unavailable.ownModel)
        assertFalse(unavailable.answersAlone)
        assertFalse(unavailable.pluginMissing)
        assertFalse(unavailable.pluginOff)

        val missing = LocalLiveStatus.pluginMissing()
        assertFalse(missing.available)
        assertEquals(LocalLiveProtocol.PLUGIN_MISSING_REASON, missing.reason)
        assertTrue(missing.pluginMissing)
        assertFalse(missing.pluginOff)

        val off = LocalLiveStatus.pluginOff("Turn the plugin on for this profile.")
        assertFalse(off.available)
        assertEquals("Turn the plugin on for this profile.", off.reason)
        assertTrue(off.pluginMissing)
        assertTrue(off.pluginOff)
    }

    @Test
    fun unavailableReasonIsTheStatusesOwnOrTheGenericOne() {
        assertNull(LocalLiveStatus.unavailableReason(LocalLiveStatus.fromResponse(object0("available" to true), null)))
        assertEquals("No key", LocalLiveStatus.unavailableReason(LocalLiveStatus.unavailable("No key")))
        assertEquals(
            LocalLiveProtocol.NOT_AVAILABLE_REASON,
            LocalLiveStatus.unavailableReason(LocalLiveStatus.unavailable("")),
        )
        assertEquals(
            LocalLiveProtocol.NOT_AVAILABLE_REASON,
            LocalLiveStatus.unavailableReason(LocalLiveStatus.fromResponse(object0("available" to false), null)),
        )
    }

    @Test
    fun shellQuotesOnlyWhatIsNotPlain() {
        assertEquals("'it'\\''s'", LocalLiveStatus.shellQuoted("it's"))
        assertEquals("plain-1_.:/=@%+,", LocalLiveStatus.shellQuoted("plain-1_.:/=@%+,"))
        assertEquals("cll1.-.secret", LocalLiveStatus.shellQuoted("cll1.-.secret"))
        assertEquals("'two words'", LocalLiveStatus.shellQuoted("two words"))
        assertEquals("''", LocalLiveStatus.shellQuoted(""))
        assertEquals("Swift's alphanumerics are Unicode letters", "é", LocalLiveStatus.shellQuoted("é"))
    }

    @Test
    fun theSetupCopiesAsOneBlockForAnAgent() {
        val status = LocalLiveStatus.fromResponse(
            object0(
                "available" to true,
                "model_path" to "/api/plugins/conduit_push/local-live/v1",
                "model_name" to "conduit",
                "api_key" to "cll1.-.secret",
                "speech_server" to object0("url" to "ws://10.0.0.5:8765/v1/realtime"),
            ),
            "https://hermes.example",
        )
        val flags = status.serverFlags!!
        assertTrue(flags, flags.contains("--llm_backend chat-completions"))
        assertTrue(flags, flags.contains("--responses_api_base_url https://hermes.example/api/plugins/conduit_push/local-live/v1"))
        assertTrue(flags, flags.contains("--responses_api_api_key cll1.-.secret"))
        assertTrue(flags, flags.contains("--model_name conduit"))
        assertTrue(flags, flags.contains("--stream_batch_sentences 1"))
        assertTrue(flags, flags.contains("--num_pipelines 2"))

        val setup = status.agentSetupText!!
        assertTrue(setup, setup.contains("ws://10.0.0.5:8765/v1/realtime"))
        assertTrue(setup, setup.contains("base URL: https://hermes.example/api/plugins/conduit_push/local-live/v1"))
        assertTrue(setup, setup.contains("API key: cll1.-.secret"))
        assertTrue(setup, setup.contains(flags))
        assertTrue(setup, setup.contains("--num_pipelines 2"))
        assertTrue(setup, setup.contains("model name: conduit"))
        assertFalse(setup.endsWith("\n"))

        assertNull(LocalLiveStatus.unavailable("No key").agentSetupText)
        assertNull(LocalLiveStatus.unavailable("No key").serverFlags)
        // A model address without a key has no flags either.
        assertNull(LocalLiveStatus.fromResponse(object0("available" to true, "model_path" to "/api/x"), "https://h").serverFlags)
    }

    @Test
    fun theModelAddressJoinsOneTrailingSlash() {
        assertEquals("https://hermes.example/api/x", LocalLiveStatus.modelAddress("https://hermes.example/", "/api/x"))
        assertEquals("https://hermes.example/api/x", LocalLiveStatus.modelAddress("https://hermes.example", "api/x"))
        assertEquals(
            "https://hermes.example/prefix/api/x",
            LocalLiveStatus.modelAddress("  https://hermes.example/prefix/  ", "/api/x"),
        )
        assertNull(LocalLiveStatus.modelAddress(null, "/api/x"))
        assertNull(LocalLiveStatus.modelAddress("   ", "/api/x"))
    }
}

/** The notice route, ported from iOS `LocalLiveJobNoticeTests.testTheRouteFollows...`. */
class LocalLiveNoticeRouteTest {
    @Test
    fun theRouteFollowsTheReadyConnectionAndOnlyUsesTheSettingBeforeThat() {
        // A ready connection is the truth: a call keeps the mode it connected with, even if Settings
        // was switched mid-conversation.
        assertEquals(LocalLiveNoticeHandling.DeliverAsUpdate, LocalLiveNoticeHandling.forCall(runsAgentTurns = true, sessionIsReady = true, configuredAgent = true))
        assertEquals(LocalLiveNoticeHandling.DeliverAsUpdate, LocalLiveNoticeHandling.forCall(runsAgentTurns = true, sessionIsReady = true, configuredAgent = false))
        assertEquals(LocalLiveNoticeHandling.Drop, LocalLiveNoticeHandling.forCall(runsAgentTurns = false, sessionIsReady = true, configuredAgent = true))
        assertEquals(LocalLiveNoticeHandling.Drop, LocalLiveNoticeHandling.forCall(runsAgentTurns = false, sessionIsReady = true, configuredAgent = false))

        // Before that, Settings says what the connection that arrives will be. Agent mode keeps the
        // notice for it; Classic drops it as it always did (Hermes' own reply is the Classic turn).
        assertEquals(LocalLiveNoticeHandling.DeliverAsUpdate, LocalLiveNoticeHandling.forCall(runsAgentTurns = false, sessionIsReady = false, configuredAgent = true))
        assertEquals(LocalLiveNoticeHandling.Drop, LocalLiveNoticeHandling.forCall(runsAgentTurns = false, sessionIsReady = false, configuredAgent = false))
    }
}
