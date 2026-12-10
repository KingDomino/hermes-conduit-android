package app.conduit.android.voice.live

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Local Live's wire: a live call through the user's own speech server (Hugging Face
 * speech-to-speech), relayed by the notifier's `/local-live/socket`. The server speaks the OpenAI
 * Realtime dialect Grok Live's protocol already reads, so audio and server events go through that
 * session; what is Local Live's own is the session.update (no tools, the server asks the plugin for
 * each reply) and the turn frames the plugin adds on the same socket. Ported from iOS
 * `Shared/LocalLive/LocalLiveProtocol.swift` plus the status half of
 * `Conduit/Voice/SpeechServerSpeech.swift` (`SpeechServerVoiceStatus`) and the status/error strings
 * of `Conduit/Voice/LocalLive/LocalLiveClient.swift`.
 *
 * Hermes-turns mode only: every turn the server asks for is run as a Hermes chat turn here.
 *
 * Not ported (agent mode, Live > Local): `conduit.agent`, `conduit.tool.call`/`conduit.tool.late`/
 * `conduit.tool.result`, `conduit.agent.note`, the front model's instructions and its setup
 * (`AgentSetup`, `agentConfigure`, `agentFrame`, `lateResultText`, `agentInstructions`) and
 * `SpeechServerVoiceStatus.frontModel`. Also not ported: the call session itself
 * (`LocalLiveSession`), the socket request/ticket, `readFailed`, and the Watch's audio bridge.
 *
 * JSON is `org.json`, not `kotlinx.serialization`, so this file stays Android-free and JVM-testable.
 */
object LocalLiveProtocol {
    /** SpeechServerSpeechStream's too: one relay serves both. */
    const val SOCKET_PATH = "/api/plugins/conduit_push/local-live/socket"
    const val STATUS_PATH = "/api/plugins/conduit_push/local-live/status"

    /** The OpenAI Realtime PCM rate, both ways. The 16 kHz microphone stream is upsampled to it. */
    const val SAMPLE_RATE = 24_000

    /** What one delta carries at most, in Unicode code points (the plugin's Python counts code points). */
    const val MAXIMUM_DELTA_CHARACTERS = 4_000

    /** The host's relay closes a socket that sends nothing for 60 s; a muted call keeps it open. */
    const val KEEPALIVE_INTERVAL_MS = 20_000L

    /** How long a call waits for the server to ask Hermes for its first reply (the readiness check). */
    const val READINESS_TIMEOUT_MS = 90_000L

    const val PLUGIN_MISSING_REASON = "Update the Conduit plugin on your Hermes host to use Local Live."

    const val ANSWERED_WITHOUT_HERMES_REASON =
        "Your speech server answered without asking Hermes. Check that its model address and key match Settings > Voice > Local Live, then restart it."

    const val READINESS_TIMED_OUT_REASON =
        "Your speech server didn't ask Hermes for a reply. Check that it's running and that its model address and key match Settings > Voice > Local Live."

    const val NOT_AVAILABLE_REASON = "Local Live is not available on this Hermes server."

    const val SOCKET_UNAVAILABLE_REASON = "Could not open the Local Live connection."

    /**
     * The relay socket's query: the dashboard's own profile goes without one, as the status and key
     * requests do. `parameter` is `conduit_profile` for a plugin that takes it (DashboardPath).
     */
    fun profileQueryItems(profile: String, parameter: String = "profile"): List<Pair<String, String>> =
        if (profile.isEmpty() || profile == "default") emptyList() else listOf(parameter to profile)

    // MARK: Client → server

    private fun pcmFormat(): JSONObject = JSONObject().put("type", "audio/pcm").put("rate", SAMPLE_RATE)

    /**
     * Server turn detection that answers on its own (the server asks the plugin, which asks Conduit)
     * and stops speaking when the user talks. No instructions or tools: the speech server's model is
     * Hermes.
     */
    fun sessionUpdate(): JSONObject {
        val turnDetection = JSONObject()
            .put("type", "server_vad")
            .put("create_response", true)
            .put("interrupt_response", true)
        val input = JSONObject().put("format", pcmFormat()).put("turn_detection", turnDetection)
        val output = JSONObject().put("format", pcmFormat())
        val session = JSONObject()
            .put("type", "realtime")
            .put("output_modalities", JSONArray().put("audio"))
            .put("audio", JSONObject().put("input", input).put("output", output))
        return JSONObject().put("type", "session.update").put("session", session)
    }

    /** The plugin keeps every `conduit.` frame for itself; this one only resets the relay's idle timer. */
    fun keepalive(): JSONObject = JSONObject().put("type", "conduit.ping")

    /**
     * Words no one says, sent as the readiness check's question: the server asks its model address
     * for the reply, the plugin hands that ask to this call as a turn, and the call knows the whole
     * path works.
     */
    fun readinessMarker(): String = "conduit-ready-" + UUID.randomUUID().toString().lowercase()

    /**
     * An out-of-band response (conversation "none") to [marker]: the server answers it from a
     * throwaway context, so the call's conversation never holds it.
     */
    fun readinessCheck(marker: String): JSONObject {
        val content = JSONArray().put(JSONObject().put("type", "input_text").put("text", marker))
        val item = JSONObject().put("type", "message").put("role", "user").put("content", content)
        val response = JSONObject().put("conversation", "none").put("input", JSONArray().put(item))
        return JSONObject().put("type", "response.create").put("response", response)
    }

    /** The user stopped the reply on the phone. */
    fun responseCancel(): JSONObject = JSONObject().put("type", "response.cancel")

    fun turnDelta(turnId: String, text: String): JSONObject = JSONObject()
        .put("type", "conduit.turn.delta")
        .put("turn_id", turnId)
        .put("text", text)

    fun turnDone(turnId: String): JSONObject = JSONObject()
        .put("type", "conduit.turn.done")
        .put("turn_id", turnId)

    /** [text] in pieces the plugin takes whole, counted in code points as its Python does. */
    fun deltaChunks(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        if (text.codePointCount(0, text.length) <= MAXIMUM_DELTA_CHARACTERS) return listOf(text)
        val chunks = ArrayList<String>()
        var index = 0
        while (index < text.length) {
            var end = index
            var count = 0
            while (end < text.length && count < MAXIMUM_DELTA_CHARACTERS) {
                end += Character.charCount(text.codePointAt(end))
                count++
            }
            chunks += text.substring(index, end)
            index = end
        }
        return chunks
    }

    // MARK: Server → client

    sealed interface TurnFrame {
        /** The speech server wants the reply to [text]. */
        data class Turn(val id: String, val text: String) : TurnFrame

        /** The server moved on (the user spoke again, or it gave up). */
        data class Cancel(val id: String) : TurnFrame
    }

    /** The plugin's turn frame in [data]; null for the speech server's own frames. */
    fun turnFrame(data: String): TurnFrame? {
        // Audio frames are checked without being parsed twice (iOS).
        if (!data.contains("\"conduit.turn")) return null
        val object0 = parse(data) ?: return null
        val type = stringOrNull(object0, "type") ?: return null
        val id = stringOrNull(object0, "turn_id")?.takeIf { it.isNotEmpty() } ?: return null
        return when (type) {
            "conduit.turn" -> TurnFrame.Turn(id, stringOrNull(object0, "text") ?: "")
            "conduit.turn.cancel" -> TurnFrame.Cancel(id)
            else -> null
        }
    }

    fun turnFrame(data: ByteArray): TurnFrame? = turnFrame(String(data, Charsets.UTF_8))

    /**
     * Whether [data] tells the phone to stop the reply it is playing: the server cleared its output
     * audio, cancelled the response, or ended it as cancelled.
     */
    fun stopsPlayback(data: String): Boolean {
        if (!data.contains("output_audio_buffer") && !data.contains("response.cancel") && !data.contains("\"cancelled\"")) {
            return false
        }
        val object0 = parse(data) ?: return false
        val type = stringOrNull(object0, "type") ?: return false
        return when (type) {
            "output_audio_buffer.clear", "output_audio_buffer.cleared", "response.cancel", "response.cancelled" -> true
            "response.done" -> object0.optJSONObject("response")?.optString("status") == "cancelled"
            else -> false
        }
    }

    fun stopsPlayback(data: ByteArray): Boolean = stopsPlayback(String(data, Charsets.UTF_8))

    /** JSON with object keys sorted at every level, as iOS `JSONSerialization`'s `.sortedKeys` does. */
    fun encode(message: JSONObject): String = StringBuilder().also { writeValue(message, it) }.toString()

    private fun writeValue(value: Any?, out: StringBuilder) {
        when (value) {
            null, JSONObject.NULL -> out.append("null")
            is JSONObject -> {
                val keys = value.keys().asSequence().toList().sorted()
                out.append('{')
                keys.forEachIndexed { index, key ->
                    if (index > 0) out.append(',')
                    out.append(JSONObject.quote(key)).append(':')
                    writeValue(value.opt(key), out)
                }
                out.append('}')
            }
            is JSONArray -> {
                out.append('[')
                for (index in 0 until value.length()) {
                    if (index > 0) out.append(',')
                    writeValue(value.opt(index), out)
                }
                out.append(']')
            }
            is String -> out.append(JSONObject.quote(value))
            is Boolean -> out.append(value.toString())
            is Double -> out.append(if (value == Math.floor(value) && !value.isInfinite()) value.toLong().toString() else value.toString())
            is Float -> out.append(if (value == Math.floor(value.toDouble()) && !value.isInfinite()) value.toLong().toString() else value.toString())
            is Number -> out.append(value.toString())
            else -> out.append(JSONObject.quote(value.toString()))
        }
    }

    /** One frame from the server; null when it is unreadable or not an object. */
    fun parse(data: String): JSONObject? = try {
        JSONObject(data)
    } catch (_: Exception) {
        null
    }

    sealed interface Inbound {
        /** A frame the plugin added (a Hermes turn). */
        data class Turn(val frame: TurnFrame) : Inbound

        /** The speech server's own frame, its raw text kept for the Grok adapter. */
        data class Server(val stopsPlayback: Boolean, val text: String) : Inbound
    }

    /** The plugin's frames come first, then the speech server's own. */
    fun inbound(data: String): Inbound = turnFrame(data)?.let { Inbound.Turn(it) } ?: Inbound.Server(stopsPlayback(data), data)

    internal fun stringOrNull(object0: JSONObject, key: String): String? = object0.opt(key) as? String
}

/**
 * The speech server's and this call's status, from the plugin's `/local-live/status` answer
 * (iOS `SpeechServerVoiceStatus`, the Hermes-turns half).
 *
 * @property available the host can run a call: a speech server address set and a key the server can
 * use to reach the plugin.
 * @property reason why it can't, when it can't.
 * @property modelAddress the server's model address: this phone's dashboard address plus the
 * notifier's route; null when the plugin can't take the server's key.
 * @property modelName the model the server is told to use; "conduit" when the plugin names none.
 * @property apiKey the key the server uses to reach the plugin.
 * @property lastRequestAtMs when the server last asked the plugin for words, in epoch milliseconds.
 * @property speechServerUrl the speech server's address the Hermes host dials.
 * @property drivesTurns Hermes answers on this server: the plugin runs every turn.
 * @property ownModel the server's own model answers Live > Local calls; null from an older plugin.
 * @property answersAlone the server answered a call with a model of its own, so Hermes got no turn.
 * @property pluginMissing the plugin isn't on the host.
 * @property pluginOff [pluginMissing] because the profile turned the plugin off; [reason] says how to
 * turn it on.
 *
 * Not ported: `frontModel` (agent mode's fast model), `readFailed`, and `configured`/`hasKey` of the
 * speech-server status beside it. `fromResponse` reads no `front_model` key, so an older or newer
 * plugin's answer parses the same.
 */
data class LocalLiveStatus(
    val available: Boolean,
    val reason: String?,
    val modelAddress: String?,
    val modelName: String,
    val apiKey: String?,
    val lastRequestAtMs: Long?,
    val speechServerUrl: String?,
    val drivesTurns: Boolean,
    val ownModel: Boolean?,
    val answersAlone: Boolean,
    val pluginMissing: Boolean,
    val pluginOff: Boolean,
) {
    /** The flags to start Hugging Face speech-to-speech with; null without an address and key. */
    val serverFlags: String?
        get() {
            val address = modelAddress ?: return null
            val key = apiKey ?: return null
            return "--llm_backend chat-completions --responses_api_base_url ${shellQuoted(address)} --responses_api_api_key ${shellQuoted(key)} --model_name ${shellQuoted(modelName)} --stream_batch_sentences 1 --num_pipelines 2"
        }

    /**
     * The whole setup as one block to hand to whoever runs the server, such as the user's Hermes
     * agent: what to set and why, with every value filled in. Written for an agent to act on, so it
     * stays English.
     */
    val agentSetupText: String?
        get() {
            val address = modelAddress ?: return null
            val key = apiKey ?: return null
            val flags = serverFlags ?: return null
            val lines = mutableListOf(
                "Please point my Hugging Face speech-to-speech server at Conduit, so Hermes writes every reply it speaks.",
                "",
            )
            val serverUrl = speechServerUrl
            if (serverUrl != null) {
                lines += "Speech server: $serverUrl (the address my Hermes host connects to)."
                lines += ""
            }
            lines += listOf(
                "Set its language model to Conduit's model address (OpenAI-compatible chat completions, streamed):",
                "- base URL: $address",
                "- API key: $key",
                "- model name: $modelName",
                "",
                "As start flags (add them, or replace the same flags; keep its speech-to-text, text-to-speech and other settings):",
                flags,
                "",
                "Notes:",
                "- --num_pipelines 2 lets Conduit listen and speak over two connections at once.",
                "- --stream_batch_sentences 1 speaks each sentence as soon as Hermes writes it.",
                "- The server's machine must reach the base URL. Check from there: curl -sS -H ${shellQuoted("Authorization: Bearer " + key)} ${shellQuoted(address + "/models")} should list the model \"$modelName\".",
                "- Restart the server after changing its flags (for example its systemd service), and check its log for the language model warming up without errors.",
                "- Keep the key private. Conduit can make a new one in Settings > Voice.",
            )
            return lines.joinToString("\n")
        }

    companion object {
        /**
         * The status the plugin's answer describes, as iOS
         * `SpeechServerVoiceStatus(response:dashboardBaseURL:)`. `front_model` is not read (agent
         * mode is not ported).
         */
        fun fromResponse(response: JSONObject, dashboardBaseURL: String?): LocalLiveStatus {
            val available = response.optBoolean("available", false)
            val reason = (LocalLiveProtocol.stringOrNull(response, "reason") ?: LocalLiveProtocol.stringOrNull(response, "detail"))
                ?.takeIf { it.isNotEmpty() }
            val path = LocalLiveProtocol.stringOrNull(response, "model_path")?.takeIf { it.isNotEmpty() }
            val apiKey = LocalLiveProtocol.stringOrNull(response, "api_key")?.takeIf { it.isNotEmpty() }
            val modelAddress = if (apiKey == null) null else path?.let { modelAddress(dashboardBaseURL, it) }
            val modelName = LocalLiveProtocol.stringOrNull(response, "model_name")?.takeIf { it.isNotEmpty() } ?: "conduit"
            val lastRequestAtMs = (response.opt("last_request_at") as? Number)?.let { (it.toDouble() * 1000).toLong() }
            val server = response.optJSONObject("speech_server")
            val speechServerUrl = server?.let { LocalLiveProtocol.stringOrNull(it, "url") }?.takeIf { it.isNotEmpty() }
            val ownModel = server?.opt("own_model") as? Boolean
            val driveTurns = (server?.opt("drive_turns") as? Boolean) ?: false
            return LocalLiveStatus(
                available = available,
                reason = reason,
                modelAddress = modelAddress,
                modelName = modelName,
                apiKey = apiKey,
                lastRequestAtMs = lastRequestAtMs,
                speechServerUrl = speechServerUrl,
                // With its own model answering, the plugin runs every other call's turns.
                drivesTurns = driveTurns || ownModel == true,
                ownModel = ownModel,
                answersAlone = response.optBoolean("answers_alone", false),
                pluginMissing = false,
                pluginOff = false,
            )
        }

        /** A call that can't start, with [reason] (iOS `init(unavailable:)`). */
        fun unavailable(reason: String): LocalLiveStatus = LocalLiveStatus(
            available = false,
            reason = reason,
            modelAddress = null,
            modelName = "conduit",
            apiKey = null,
            lastRequestAtMs = null,
            speechServerUrl = null,
            drivesTurns = false,
            ownModel = null,
            answersAlone = false,
            pluginMissing = false,
            pluginOff = false,
        )

        /** The plugin isn't on the host (iOS `LocalLiveClient.pluginMissing`). */
        fun pluginMissing(): LocalLiveStatus = unavailable(LocalLiveProtocol.PLUGIN_MISSING_REASON).copy(pluginMissing = true)

        /** The profile turned the plugin off; [remedy] says how to turn it on (iOS `pluginOff`). */
        fun pluginOff(remedy: String): LocalLiveStatus =
            unavailable(remedy).copy(pluginMissing = true, pluginOff = true)

        /** [baseURL] (the dashboard, maybe with a path prefix) joined with the route's path. */
        fun modelAddress(baseURL: String?, path: String): String? {
            val base = baseURL?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val trimmed = if (base.endsWith("/")) base.dropLast(1) else base
            return trimmed + (if (path.startsWith("/")) path else "/$path")
        }

        /** Why a call can't start with [status]; null when it can (iOS `LocalLiveClient.unavailableReason`). */
        fun unavailableReason(status: LocalLiveStatus): String? {
            if (status.available) return null
            val reason = status.reason
            if (reason != null && reason.isNotEmpty()) return reason
            return LocalLiveProtocol.NOT_AVAILABLE_REASON
        }

        /**
         * [value] as one shell word: as is when it's plain, else single-quoted. Swift's
         * `CharacterSet.alphanumerics` is Unicode letters and digits, so `isLetterOrDigit` is the
         * match here.
         */
        fun shellQuoted(value: String): String {
            val plain = "-_.:/=@%+,"
            if (value.isNotEmpty() && value.all { it.isLetterOrDigit() || plain.contains(it) }) return value
            return "'" + value.replace("'", "'\\''") + "'"
        }
    }
}
