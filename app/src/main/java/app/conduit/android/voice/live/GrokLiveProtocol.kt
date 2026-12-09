package app.conduit.android.voice.live

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Grok Live's wire: xAI's realtime voice API, whose events follow OpenAI's Realtime API. Grok runs
 * through the Hermes host, which opens xAI's socket with its own sign-in and relays these events both
 * ways, so the phone holds no xAI credential and opens the relay with a dashboard ticket. Ported from
 * iOS `Shared/GrokLive/GrokLiveProtocol.swift`, as a [LiveWire] for the shared session.
 *
 * Not ported: draft input transcripts (only the completed words show), the response watchdog, the
 * call trace, and picture input (xAI documents none).
 */
class GrokLiveAdapter(voice: String? = null) : LiveWire {
    private val voice: String? = voice?.trim()?.takeIf { it.isNotEmpty() }
    private val upsampler = GrokInputUpsampler()
    private var setupDone = false
    private var activeResponse = false
    private var responseConfirmed = false
    private var wantsResponse = false
    private var hadTranscript = false
    private val deliveredCalls = mutableSetOf<String>()
    private val finishedInputItems = mutableSetOf<String>()

    @Synchronized override fun audio(pcm16: ByteArray): JsonObject = frame("input_audio_buffer.append") {
        put("audio", java.util.Base64.getEncoder().encodeToString(upsampler.upsample(pcm16)))
    }

    @Synchronized override fun outbound(frame: JsonObject): List<JsonObject> {
        val out = mutableListOf<JsonObject>()
        val setup = frame["setup"] as? JsonObject
        val input = frame["realtimeInput"] as? JsonObject
        val content = frame["clientContent"] as? JsonObject
        val responses = (frame["toolResponse"] as? JsonObject)?.get("functionResponses") as? JsonArray
        when {
            setup != null -> out += sessionUpdate(setup, voice)
            input != null -> {
                ((input["audio"] as? JsonObject)?.get("data") as? JsonPrimitive)?.contentOrNull?.let { data ->
                    out += frame("input_audio_buffer.append") { put("audio", data) }
                }
                if ((input["audioStreamEnd"] as? JsonPrimitive)?.contentOrNull == "true") {
                    // A muted microphone sends no silence for the server's turn detector: a short one closes the turn now.
                    upsampler.reset()
                    out += frame("input_audio_buffer.append") { put("audio", SILENCE) }
                }
            }
            content != null -> {
                for (turn in (content["turns"] as? JsonArray).orEmpty()) {
                    val parts = ((turn as? JsonObject)?.get("parts") as? JsonArray).orEmpty()
                    val words = parts.mapNotNull { ((it as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull }.joinToString("\n")
                    if (words.isEmpty()) continue
                    out += frame("conversation.item.create") {
                        putJsonObject("item") {
                            put("type", "message")
                            put("role", "user")
                            putJsonArray("content") { add(buildJsonObject { put("type", "input_text"); put("text", words) }) }
                        }
                    }
                }
                // A context note (turnComplete false) is kept for the user's next turn without being answered now.
                if ((content["turnComplete"] as? JsonPrimitive)?.contentOrNull == "true") respond(out)
            }
            responses != null -> {
                var shouldRespond = false
                for (element in responses) {
                    val response = element as? JsonObject ?: continue
                    val id = (response["id"] as? JsonPrimitive)?.contentOrNull ?: continue
                    val body = response["response"] as? JsonObject ?: JsonObject(emptyMap())
                    val scheduling = (response["scheduling"] as? JsonPrimitive)?.contentOrNull
                        ?: (body["scheduling"] as? JsonPrimitive)?.contentOrNull
                    // A silent answer is absorbed without the model speaking.
                    if (scheduling != GeminiLiveProtocol.Scheduling.Silent.wire) shouldRespond = true
                    val output = JsonObject(body.filterKeys { it != "scheduling" })
                    out += frame("conversation.item.create") {
                        putJsonObject("item") {
                            put("type", "function_call_output")
                            put("call_id", id)
                            put("output", output.toString())
                        }
                    }
                }
                if (shouldRespond) respond(out)
            }
            else -> throw LiveWireException(LiveWireException.Kind.InvalidFrame)
        }
        return out
    }

    @Synchronized override fun inbound(text: String): LiveWireInbound {
        val obj = try { json.parseToJsonElement(text) as? JsonObject } catch (_: Exception) { null }
            ?: return LiveWireInbound(emptyList(), emptyList())
        val type = obj.str("type") ?: return LiveWireInbound(emptyList(), emptyList())
        val events = mutableListOf<GeminiLiveProtocol.ServerEvent>()
        val replies = mutableListOf<JsonObject>()
        when (type) {
            "session.updated" -> {
                setupDone = true
                events += GeminiLiveProtocol.ServerEvent.SetupComplete
            }
            "error" -> {
                val error = obj["error"] as? JsonObject
                val message = error?.str("message") ?: obj.str("message") ?: error?.str("code") ?: ""
                // Before the session is set up xAI refused it (instructions, tools or voice): a retry would send the same.
                if (!setupDone) throw LiveWireException(LiveWireException.Kind.ProviderFailure, message)
                // A refused response.create or the like: the conversation goes on, but the refused request
                // was counted as running and no response.done will clear it.
                if (activeResponse && !responseConfirmed) {
                    activeResponse = false
                    if (wantsResponse) flush(replies)
                }
            }
            "response.created" -> {
                activeResponse = true
                responseConfirmed = true
                hadTranscript = false
            }
            "response.done" -> {
                activeResponse = false
                responseConfirmed = false
                events += GeminiLiveProtocol.ServerEvent.TurnComplete
                if (wantsResponse) flush(replies)
            }
            "input_audio_buffer.speech_started" -> {
                // The server cancels the response when the user starts: playback has to stop now.
                events += GeminiLiveProtocol.ServerEvent.Interrupted
            }
            "conversation.item.input_audio_transcription.completed" -> {
                val words = obj.str("transcript")?.takeIf { it.isNotEmpty() }
                val item = obj.str("item_id")?.takeIf { it.isNotEmpty() }
                // xAI sends drafts while the user talks (each rewriting the last), then one completed transcript per item.
                if (words != null && obj.str("status") != "in_progress" && (item == null || finishedInputItems.add(item))) {
                    events += GeminiLiveProtocol.ServerEvent.InputTranscription(words)
                }
            }
            "response.output_audio.delta", "response.audio.delta" -> obj.str("delta")?.let { delta ->
                val pcm = try { java.util.Base64.getDecoder().decode(delta) } catch (_: IllegalArgumentException) { null }
                if (pcm != null && pcm.isNotEmpty()) events += GeminiLiveProtocol.ServerEvent.Audio(pcm, OUTPUT_SAMPLE_RATE)
            }
            "response.output_audio_transcript.delta", "response.audio_transcript.delta" -> obj.str("delta")?.takeIf { it.isNotEmpty() }?.let {
                hadTranscript = true
                events += GeminiLiveProtocol.ServerEvent.OutputTranscription(it)
            }
            "response.output_audio_transcript.done", "response.audio_transcript.done" -> {
                // The whole transcript counts only when no deltas carried it.
                val words = obj.str("transcript")?.takeIf { it.isNotEmpty() }
                if (words != null && !hadTranscript) {
                    hadTranscript = true
                    events += GeminiLiveProtocol.ServerEvent.OutputTranscription(words)
                }
            }
            "response.function_call_arguments.done" -> functionCall(obj)?.let { deliver(it, events) }
            // The finished function_call item carries the same call: a fallback for a response whose arguments event never came.
            "response.output_item.done" -> (obj["item"] as? JsonObject)?.takeIf { it.str("type") == "function_call" }
                ?.let { functionCall(it) }?.let { deliver(it, events) }
        }
        return LiveWireInbound(events, replies)
    }

    /** xAI runs its own search tools: their calls aren't Conduit's. Each call id runs once. */
    private fun deliver(call: GeminiLiveProtocol.FunctionCall, events: MutableList<GeminiLiveProtocol.ServerEvent>) {
        if (call.name in RESERVED_TOOL_NAMES || !deliveredCalls.add(call.id)) return
        events += GeminiLiveProtocol.ServerEvent.ToolCall(listOf(call))
    }

    private fun respond(out: MutableList<JsonObject>) {
        wantsResponse = true
        flush(out)
    }

    /** A response request waits while one is running. */
    private fun flush(out: MutableList<JsonObject>) {
        if (!wantsResponse || activeResponse) return
        wantsResponse = false
        activeResponse = true
        responseConfirmed = false
        out += frame("response.create") {}
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    companion object {
        const val DEFAULT_MODEL = "grok-voice-latest"
        const val INPUT_SAMPLE_RATE = 24_000
        const val OUTPUT_SAMPLE_RATE = 24_000
        /** The transcription model xAI's own voice clients use. */
        const val TRANSCRIPTION_MODEL = "grok-transcribe"
        const val STATUS_PATH = "/api/plugins/conduit_push/grok-live/status"
        const val SOCKET_PATH = "/api/plugins/conduit_push/grok-live/socket"

        /** Names xAI keeps for its own tools: a client function by one clashes, and a call by one is xAI's to run. */
        val RESERVED_TOOL_NAMES = setOf("web_search", "x_search", "browse_page", "file_search")

        /** 0.8 s of 24 kHz PCM16 silence: longer than the turn detector's silence window. */
        private val SILENCE: String = java.util.Base64.getEncoder().encodeToString(ByteArray((INPUT_SAMPLE_RATE * 0.8).toInt() * 2))
        private val json = Json { ignoreUnknownKeys = true }

        private fun frame(type: String, fill: JsonObjectBuilder.() -> Unit): JsonObject = buildJsonObject {
            put("type", type)
            fill()
        }

        /**
         * What Grok is told after the shared instructions: Grok never handed "check my email" to Hermes on its
         * own, and it has no clock (asked the time it searched the web and got the wrong zone). iOS
         * `delegationInstructions` + `jobClaimInstructions`, adapted to this app's `ask_thread` tool.
         * Written for the model, so not localized.
         */
        fun extraInstructions(now: java.time.ZonedDateTime): String {
            val clock = java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy, h:mm a", java.util.Locale.US).format(now)
            return "\nYou can't see the user's email, messages, calendar and schedule, to-dos, health or patient portals, bank or other accounts, files or systems, and web lookups can't reach them either; their Hermes agent can. Whenever the user asks you to check, read, find, send or do anything there (\"what's on my plate today?\" included), call ask_thread with their request instead of saying you can't. If they only ask whether you can see it, say Hermes can check it for them. Never answer it from guesses or a web lookup, and if ask_thread fails, tell them plainly. Public facts anyone could look up (weather, news, sports, stock prices) aren't Hermes work: look them up with web_search or x_search on this call, never with ask_thread." +
                "\nNever say anything was started, queued, sent or done unless a tool's result said so; if a tool returns an error, tell the user plainly. Tools are only ever function calls: never speak a tool call, its name or its arguments." +
                "\nWhen this call started it was $clock in the user's time zone (${now.zone.id}). Use that for the time, date and day of the week, counting on from it as the call goes; never look them up on the web."
        }

        /** The session's configuration: server turn detection, PCM both ways, the instructions, the voice, xAI's search tools and the function tools. */
        fun sessionUpdate(setup: JsonObject, voice: String?): JsonObject {
            val body = setup["setup"] as? JsonObject ?: setup
            val parts = ((body["systemInstruction"] as? JsonObject)?.get("parts") as? JsonArray).orEmpty()
            val instructions = parts.mapNotNull { ((it as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull }.joinToString("\n")
            val declarations = (body["tools"] as? JsonArray).orEmpty().flatMap {
                ((it as? JsonObject)?.get("functionDeclarations") as? JsonArray).orEmpty()
            }.mapNotNull { it as? JsonObject }.filter { (it["name"] as? JsonPrimitive)?.contentOrNull !in RESERVED_TOOL_NAMES }
            return frame("session.update") {
                putJsonObject("session") {
                    put("instructions", instructions)
                    // Fast replies: this is a conversation, the work goes to Hermes.
                    putJsonObject("reasoning") { put("effort", "none") }
                    putJsonObject("turn_detection") {
                        put("type", "server_vad")
                        put("silence_duration_ms", 700)
                        put("prefix_padding_ms", 300)
                    }
                    putJsonObject("audio") {
                        putJsonObject("input") {
                            putJsonObject("format") { put("type", "audio/pcm"); put("rate", INPUT_SAMPLE_RATE) }
                            putJsonObject("transcription") { put("model", TRANSCRIPTION_MODEL) }
                        }
                        putJsonObject("output") { putJsonObject("format") { put("type", "audio/pcm"); put("rate", OUTPUT_SAMPLE_RATE) } }
                    }
                    putJsonArray("tools") {
                        // xAI's own search tools run on xAI's side: public lookups stay on the call.
                        add(buildJsonObject { put("type", "web_search") })
                        add(buildJsonObject { put("type", "x_search") })
                        declarations.forEach { d ->
                            add(buildJsonObject {
                                put("type", "function")
                                put("name", d["name"] ?: JsonPrimitive(""))
                                put("description", d["description"] ?: JsonPrimitive(""))
                                put("parameters", QwenLiveAdapter.jsonSchema(d["parameters"] ?: JsonObject(emptyMap())))
                            })
                        }
                    }
                    put("tool_choice", "auto")
                    if (!voice.isNullOrEmpty()) put("voice", voice)
                }
            }
        }

        /** `arguments` is a JSON string (or an object); Conduit's tools take string values. An unreadable one is a call with none, never a guess. */
        fun functionCall(obj: JsonObject): GeminiLiveProtocol.FunctionCall? {
            val id = obj.strOrNull("call_id")?.takeIf { it.isNotEmpty() } ?: return null
            val name = obj.strOrNull("name")?.takeIf { it.isNotEmpty() } ?: return null
            val given = obj["arguments"]
            val parsed: JsonObject = when {
                given is JsonObject -> given
                given is JsonPrimitive && given.isString -> {
                    val raw = given.content.trim()
                    if (raw.isEmpty()) JsonObject(emptyMap())
                    else (try { json.parseToJsonElement(raw) as? JsonObject } catch (_: Exception) { null })
                        ?: return GeminiLiveProtocol.FunctionCall(id, name, mapOf(INVALID_ARGUMENTS_KEY to "true"))
                }
                else -> JsonObject(emptyMap())
            }
            return GeminiLiveProtocol.FunctionCall(id, name, GeminiLiveProtocol.stringArguments(parsed))
        }

        /** Set on a call whose arguments weren't a JSON object. */
        const val INVALID_ARGUMENTS_KEY = "_invalid_arguments"

        private fun JsonObject.strOrNull(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    }
}

/**
 * 16 kHz capture as 24 kHz PCM16 (little endian) by linear interpolation: three output samples for every
 * two captured, across the whole stream. Capture comes in odd-sized chunks, so the position between samples
 * and the last sample carry over, and an output sample that needs the next chunk's first sample waits for it
 * (iOS `GrokInputUpsampler`).
 */
class GrokInputUpsampler {
    /** The previous chunk's last sample. */
    private var last: Int? = null
    /** Where the next output sample falls, in thirds of a captured sample from [last] (from the chunk's first when none). */
    private var position = 0

    /** A new stream: the call (re)connected, or its turn ended. */
    fun reset() {
        last = null
        position = 0
    }

    fun upsample(pcm16: ByteArray): ByteArray {
        val count = pcm16.size / 2
        if (count == 0) return ByteArray(0)
        val samples = ArrayList<Int>(count + 1)
        last?.let { samples += it }
        for (i in 0 until count) {
            samples += ((pcm16[2 * i].toInt() and 0xFF) or (pcm16[2 * i + 1].toInt() shl 8)).toShort().toInt()
        }
        val out = java.io.ByteArrayOutputStream((count * 3 / 2 + 2) * 2)
        var numerator = position
        while (true) {
            val lower = numerator / 3
            val fraction = numerator % 3
            val upper = if (fraction == 0) lower else lower + 1
            if (upper >= samples.size) break
            val a = samples[lower].toDouble()
            val b = samples[upper].toDouble()
            val value = Math.round(a + (b - a) * fraction / 3).toInt().coerceIn(-32768, 32767)
            out.write(value and 0xFF)
            out.write((value shr 8) and 0xFF)
            numerator += 2
        }
        // The next chunk starts from this one's last sample: positions shift down by the samples consumed.
        position = numerator - 3 * (samples.size - 1)
        last = samples.last()
        return out.toByteArray()
    }
}
