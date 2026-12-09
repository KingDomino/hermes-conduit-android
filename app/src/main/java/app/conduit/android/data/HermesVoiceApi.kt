package app.conduit.android.data

import app.conduit.android.push.DashboardRequest
import app.conduit.android.voice.HermesSpeech
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.IOException

/**
 * Hermes' own speech to text and text to speech over the signed-in dashboard,
 * ported from iOS `HermesVoiceGateway.transcribe` and `loadFallbackAudio`
 * (`Conduit/Voice/HermesVoiceGateway.swift:79-110, 240-260`). Both are plain
 * JSON routes: the streaming sockets (`/api/audio/transcribe-stream`,
 * `/api/audio/speak-stream`) are not ported, so words appear when the
 * recording ends and a reply is spoken once it has been made whole.
 */
interface VoiceBackend {
    /** The words in a recording (a base64 WAV `data:` URL); empty for quiet audio. */
    suspend fun transcribe(dataUrl: String): String

    /** The audio of [text] spoken in the profile's Hermes voice (WAV/MP3 bytes). */
    suspend fun speak(text: String): ByteArray
}

class HermesVoiceApi(
    private val request: DashboardRequest,
    private val profile: () -> String,
) : VoiceBackend {

    override suspend fun transcribe(dataUrl: String): String {
        val body = buildJsonObject {
            put("data_url", dataUrl)
            put("mime_type", "audio/wav")
        }
        val response = withTimeout(HermesSpeech.transcriptionTimeoutMs(dataUrl.length)) {
            request.request("POST", HermesSpeech.TRANSCRIBE_PATH, profile(), emptyList(), body)
        }
        response.errorText()?.let { throw IOException(HermesSpeech.failureMessage(it)) }
        val raw = response.string("transcript") ?: response.string("text")
            ?: throw IOException(tr("Hermes didn't send back what you said. Try again."))
        // Hermes deliberately returns an empty transcript for quiet audio or
        // filtered hallucinations: the caller treats that as nothing said.
        return raw.trim()
    }

    override suspend fun speak(text: String): ByteArray {
        val response = withTimeout(HermesSpeech.SPEAK_TIMEOUT_MS) {
            request.request(
                "POST", HermesSpeech.SPEAK_PATH, profile(), emptyList(),
                buildJsonObject { put("text", text) },
            )
        }
        response.errorText()?.let { throw IOException(HermesSpeech.failureMessage(it)) }
        val dataUrl = response.string("data_url") ?: response.string("dataUrl")
        return dataUrl?.let { HermesSpeech.decodeDataUrl(it) }
            ?: throw IOException(tr("Hermes returned invalid fallback audio."))
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.errorText(): String? = string("error")?.takeIf { it.isNotEmpty() }
}
