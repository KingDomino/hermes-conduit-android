package app.conduit.android.voice.live

import app.conduit.android.data.tr
import app.conduit.android.data.trf
import app.conduit.android.net.DashboardHttpException
import app.conduit.android.push.DashboardRequest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * Gemini Live credentials come from the Hermes host, never the phone: the
 * `conduit_push` dashboard plugin keeps the Gemini key and mints a single-use
 * ephemeral token per WebSocket (iOS `GeminiLiveTokenClient`,
 * `Conduit/Voice/GeminiLive/GeminiLiveTokenClient.swift`, and
 * `Shared/GeminiLive/GeminiLiveToken.swift`).
 */
sealed class GeminiLiveAvailability {
    data class Available(val model: String) : GeminiLiveAvailability()
    /** Reachable, but the host can't serve Gemini Live; [reason] is its own explanation. */
    data class Unavailable(val reason: String?) : GeminiLiveAvailability()
    /** The conduit_push plugin (or its Gemini Live routes) isn't installed. */
    data object PluginMissing : GeminiLiveAvailability()

    val isAvailable: Boolean get() = this is Available

    /** What Voice settings and the call screen show: never a silent fallback. */
    val userFacingReason: String?
        get() = when (this) {
            is Available -> null
            PluginMissing -> tr("Install or update the Hermes notifier plugin on your Hermes server.")
            is Unavailable -> when {
                reason == "no_api_key" -> tr("Add a Gemini API key on your Hermes server.")
                !reason.isNullOrEmpty() -> trf("Gemini Live is not available on this Hermes server: %s", reason)
                else -> NOT_AVAILABLE
            }
        }

    companion object {
        val NOT_AVAILABLE: String get() = tr("Gemini Live is not available on this Hermes server.")
    }
}

class GeminiLiveToken(
    val token: String,
    val model: String,
    val webSocketUrl: String,
    val voice: String?,
) {
    /** The URL to open: the plugin's WebSocket URL with the single-use token as `access_token`. */
    val connectUrl: String
        get() = if ("access_token=" in webSocketUrl) webSocketUrl
        else webSocketUrl + (if ('?' in webSocketUrl) "&" else "?") + "access_token=" + java.net.URLEncoder.encode(token, "UTF-8")
}

class GeminiLiveTokenException(message: String) : Exception(message)

class GeminiLiveTokenClient(
    private val request: DashboardRequest,
    private val profile: () -> String,
) {
    suspend fun availability(): GeminiLiveAvailability {
        val response = try {
            call("GET", STATUS_PATH, null, DEFAULT_TIMEOUT_MS)
        } catch (e: DashboardHttpException) {
            if (isMissingRoute(e)) return GeminiLiveAvailability.PluginMissing
            throw e
        }
        return availability(response)
    }

    /** A fresh single-use token: once per WebSocket, resumptions included. */
    suspend fun freshToken(): GeminiLiveToken {
        val response = try {
            call("POST", TOKEN_PATH, JsonObject(emptyMap()), TOKEN_TIMEOUT_MS)
        } catch (e: DashboardHttpException) {
            if (isMissingRoute(e)) throw GeminiLiveTokenException(GeminiLiveAvailability.PluginMissing.userFacingReason!!)
            throw e
        }
        return token(response)
    }

    /** The profile's SOUL.md persona for a new call; null when it has none or the plugin predates the route. */
    suspend fun personality(): String? = try {
        personality(call("GET", PERSONALITY_PATH, null, DEFAULT_TIMEOUT_MS))
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun call(method: String, path: String, body: JsonObject?, timeoutMs: Long): JsonObject =
        withTimeout(timeoutMs) { request.request(method, path, profile(), emptyList(), body) }

    companion object {
        const val STATUS_PATH = "/api/plugins/conduit_push/gemini-live/status"
        const val TOKEN_PATH = "/api/plugins/conduit_push/gemini-live/token"
        const val PERSONALITY_PATH = "/api/plugins/conduit_push/personality"
        const val DEFAULT_TIMEOUT_MS = 12_000L
        /** Past the host's 15 s timeout to Google when it mints a token. */
        const val TOKEN_TIMEOUT_MS = 20_000L
        /** The most persona a call's instructions carry. */
        const val PERSONALITY_LIMIT = 8000

        fun isMissingRoute(e: DashboardHttpException): Boolean = e.status == 404 || e.status == 410

        fun availability(response: JsonObject): GeminiLiveAvailability {
            val reason = response.str("reason") ?: response.str("error")
            if (response.bool("ok") != true || response.bool("available") != true) return GeminiLiveAvailability.Unavailable(reason)
            return GeminiLiveAvailability.Available(response.str("model")?.takeIf { it.isNotEmpty() } ?: GeminiLiveProtocol.MODEL)
        }

        fun token(response: JsonObject): GeminiLiveToken {
            if (response.bool("ok") != true) {
                val reason = response.str("reason") ?: response.str("error")
                throw GeminiLiveTokenException(GeminiLiveAvailability.Unavailable(reason).userFacingReason ?: GeminiLiveAvailability.NOT_AVAILABLE)
            }
            val token = response.str("token")?.takeIf { it.isNotEmpty() }
            val url = response.str("websocket_url")
            if (token == null || url == null || !url.lowercase().startsWith("wss://")) {
                throw GeminiLiveTokenException(tr("Hermes returned an invalid Gemini Live token."))
            }
            return GeminiLiveToken(
                token = token,
                model = response.str("model")?.takeIf { it.isNotEmpty() } ?: GeminiLiveProtocol.MODEL,
                webSocketUrl = url,
                voice = response.str("voice"),
            )
        }

        fun personality(response: JsonObject): String? {
            if (response.bool("ok") != true || response.bool("available") != true) return null
            val text = (response.str("text") ?: "").trim().take(PERSONALITY_LIMIT)
            return text.ifEmpty { null }
        }

        private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
    }
}
