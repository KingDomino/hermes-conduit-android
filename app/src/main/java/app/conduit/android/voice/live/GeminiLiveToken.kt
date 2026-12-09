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
        get() = userFacingReason(DirectLiveProvider.Gemini)

    fun userFacingReason(provider: DirectLiveProvider): String? = when (this) {
        is Available -> null
        PluginMissing -> tr("Install or update the Hermes notifier plugin on your Hermes server.")
        is Unavailable -> when {
            provider == DirectLiveProvider.Qwen && reason == "no_api_key" -> tr("Add a DashScope API key on your Hermes server.")
            provider == DirectLiveProvider.Gemini && reason == "no_api_key" -> tr("Add a Gemini API key on your Hermes server.")
            !reason.isNullOrEmpty() -> when (provider) {
                DirectLiveProvider.Qwen -> trf("Qwen Live is not available on this Hermes server: %s", reason)
                DirectLiveProvider.Grok -> trf("Grok Live is not available on this Hermes server: %s", reason)
                DirectLiveProvider.Gemini -> trf("Gemini Live is not available on this Hermes server: %s", reason)
            }
            else -> notAvailable(provider)
        }
    }

    companion object {
        val NOT_AVAILABLE: String get() = notAvailable(DirectLiveProvider.Gemini)

        /** The provider's plain "not available" line, for a start with no more specific reason. */
        fun notAvailable(provider: DirectLiveProvider): String = when (provider) {
            DirectLiveProvider.Qwen -> tr("Qwen Live is not available on this Hermes server.")
            DirectLiveProvider.Grok -> tr("Grok Live is not available on this Hermes server.")
            DirectLiveProvider.Gemini -> tr("Gemini Live is not available on this Hermes server.")
        }
    }
}

class GeminiLiveToken(
    val token: String,
    val model: String,
    val webSocketUrl: String,
    val voice: String?,
    val provider: DirectLiveProvider = DirectLiveProvider.Gemini,
) {
    val isQwen: Boolean get() = provider == DirectLiveProvider.Qwen

    /** The URL to open: the plugin's WebSocket URL with the single-use token as `access_token`. */
    val connectUrl: String
        get() = if (isQwen) webSocketUrl // Qwen authenticates in the upgrade header, never in a URL.
        else if ("access_token=" in webSocketUrl) webSocketUrl
        else webSocketUrl + (if ('?' in webSocketUrl) "&" else "?") + "access_token=" + java.net.URLEncoder.encode(token, "UTF-8")
}

class GeminiLiveTokenException(message: String) : Exception(message)

class GeminiLiveTokenClient(
    private val request: DashboardRequest,
    /** Which host routes to use: the plugin serves Gemini and Qwen Live from sibling prefixes. */
    val provider: DirectLiveProvider = DirectLiveProvider.Gemini,
    private val profile: () -> String,
) {
    private val statusPath get() = if (provider == DirectLiveProvider.Gemini) STATUS_PATH else provider.routePrefix + "/status"
    private val tokenPath get() = if (provider == DirectLiveProvider.Gemini) TOKEN_PATH else provider.routePrefix + "/token"

    suspend fun availability(): GeminiLiveAvailability {
        val response = try {
            call("GET", statusPath, null, DEFAULT_TIMEOUT_MS)
        } catch (e: DashboardHttpException) {
            if (isMissingRoute(e)) return GeminiLiveAvailability.PluginMissing
            throw e
        }
        return availability(response, provider)
    }

    /** A fresh single-use token: once per WebSocket, resumptions included. */
    suspend fun freshToken(): GeminiLiveToken {
        if (provider == DirectLiveProvider.Grok) return grokSession()
        val response = try {
            call("POST", tokenPath, JsonObject(emptyMap()), TOKEN_TIMEOUT_MS)
        } catch (e: DashboardHttpException) {
            if (isMissingRoute(e)) throw GeminiLiveTokenException(GeminiLiveAvailability.PluginMissing.userFacingReason(provider)!!)
            throw e
        }
        return token(response, provider)
    }

    /**
     * Grok has no token: the Hermes host holds xAI's sign-in and relays the socket, which the session opens
     * with a dashboard ticket. This asks the host once more whether it can serve a call, and carries the
     * model and voice it names.
     */
    private suspend fun grokSession(): GeminiLiveToken {
        val response = try {
            call("GET", statusPath, null, GROK_STATUS_TIMEOUT_MS)
        } catch (e: DashboardHttpException) {
            if (isMissingRoute(e)) throw GeminiLiveTokenException(GeminiLiveAvailability.PluginMissing.userFacingReason(provider)!!)
            throw e
        }
        val availability = availability(response, provider)
        if (availability !is GeminiLiveAvailability.Available) {
            throw GeminiLiveTokenException(availability.userFacingReason(provider) ?: GeminiLiveAvailability.notAvailable(provider))
        }
        return GeminiLiveToken(
            token = "",
            model = availability.model,
            webSocketUrl = "",
            voice = (response["voice"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotEmpty() },
            provider = provider,
        )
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
        const val GROK_STATUS_TIMEOUT_MS = 30_000L
        /** The most persona a call's instructions carry. */
        const val PERSONALITY_LIMIT = 8000

        fun isMissingRoute(e: DashboardHttpException): Boolean = e.status == 404 || e.status == 410

        fun availability(response: JsonObject, provider: DirectLiveProvider = DirectLiveProvider.Gemini): GeminiLiveAvailability {
            val reason = response.str("reason") ?: response.str("detail") ?: response.str("error")
            if (response.bool("ok") != true || response.bool("available") != true) return GeminiLiveAvailability.Unavailable(reason)
            val fallback = when (provider) {
                DirectLiveProvider.Qwen -> QWEN_MODEL
                DirectLiveProvider.Grok -> GrokLiveAdapter.DEFAULT_MODEL
                DirectLiveProvider.Gemini -> GeminiLiveProtocol.MODEL
            }
            return GeminiLiveAvailability.Available(response.str("model")?.takeIf { it.isNotEmpty() } ?: fallback)
        }

        /** Used only when the host's Qwen status names no model. */
        const val QWEN_MODEL = "qwen3.8-omni-flash-realtime"

        fun token(response: JsonObject, provider: DirectLiveProvider = DirectLiveProvider.Gemini): GeminiLiveToken {
            val invalid = if (provider == DirectLiveProvider.Qwen) tr("Hermes returned an invalid Qwen Live token.") else tr("Hermes returned an invalid Gemini Live token.")
            if (response.bool("ok") != true) {
                val reason = response.str("reason") ?: response.str("error")
                throw GeminiLiveTokenException(GeminiLiveAvailability.Unavailable(reason).userFacingReason(provider) ?: GeminiLiveAvailability.notAvailable(provider))
            }
            val token = response.str("token")?.takeIf { it.isNotEmpty() }
            val url = response.str("websocket_url")
            if (token == null || url == null || !url.lowercase().startsWith("wss://")) throw GeminiLiveTokenException(invalid)
            val fallback = if (provider == DirectLiveProvider.Qwen) QWEN_MODEL else GeminiLiveProtocol.MODEL
            val model = response.str("model")?.takeIf { it.isNotEmpty() } ?: fallback
            // A host that answered with the other provider's credential is refused, not dialled.
            val isQwenModel = model.removePrefix("models/").startsWith(QwenLiveAdapter.MODEL_PREFIX)
            if (isQwenModel != (provider == DirectLiveProvider.Qwen)) throw GeminiLiveTokenException(invalid)
            val named = response.str("provider")
            if (named != null && named != provider.key) throw GeminiLiveTokenException(invalid)
            if (provider == DirectLiveProvider.Qwen && !QwenLiveAdapter.isValidCredential(url, token)) throw GeminiLiveTokenException(invalid)
            return GeminiLiveToken(
                token = token,
                model = model,
                webSocketUrl = url,
                voice = response.str("voice"),
                provider = provider,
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
