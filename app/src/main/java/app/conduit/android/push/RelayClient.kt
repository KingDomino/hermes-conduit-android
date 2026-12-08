package app.conduit.android.push

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * The push relay's HTTP API, the Android port of the relay calls in iOS
 * `PushNotificationService` (`relay/src/server.mjs`).
 *
 * The relay issues this phone a credential the first time it registers; every
 * later call carries it as a bearer token. [companion.AllowsCredentialTransport]
 * refuses to hand that credential to a transport it could be read on (iOS
 * `RelayTransportPolicy`).
 */
class RelayClient(sharedClient: OkHttpClient) {

    /**
     * The app's shared client has no read timeout (it serves the websocket), so
     * relay calls get their own, and never follow a redirect from HTTPS to
     * cleartext, where the bearer credential would be readable.
     */
    internal val client: OkHttpClient = sharedClient.newBuilder()
        .connectTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build()

    /** What `POST /v1/installations` answered: this phone's relay identity. */
    data class Registration(val installationId: String, val credential: String, val relayUrl: String?)

    /** A one-time code the host claims (`POST …/pairings`). */
    data class PairingCode(val code: String, val expiresAt: String?)

    /**
     * Registers this phone at [relayUrl] and takes the credential the relay
     * issues. A relay refuses to run without TLS, and this refuses to register
     * anywhere a credential couldn't be used.
     *
     * @throws PushException when the relay refuses or can't be reached.
     */
    suspend fun register(
        relayUrl: String,
        deviceToken: String,
        preferences: NotificationPreferences,
    ): Registration {
        val body = buildJsonObject {
            put("bundle_id", BUNDLE_ID)
            put("device_token", deviceToken)
            put("environment", "production")
            put("preferences", preferences.toJson())
        }
        val answer = requireSuccess(request("POST", relayUrl, "/v1/installations", bearer = null, body = body))
        val installation = answer["installation"] as? JsonObject ?: throw malformedAnswer()
        val installationId = installation.string("id") ?: throw malformedAnswer()
        val credential = answer.string("credential") ?: throw malformedAnswer()
        return Registration(
            installationId = installationId,
            credential = credential,
            relayUrl = answer.string("relay_url"),
        )
    }

    /**
     * Tells the relay a new token or new preferences for this registration
     * (`PUT /v1/installations/{id}`).
     *
     * @return false when the relay answered 401: it no longer knows this
     *   installation (iOS `relayForgetRegistration`), so the registration
     *   must be made again rather than updated.
     */
    suspend fun update(
        relayUrl: String,
        installationId: String,
        credential: String,
        deviceToken: String,
        preferences: NotificationPreferences,
    ): Boolean {
        val body = buildJsonObject {
            put("device_token", deviceToken)
            put("preferences", preferences.toJson())
        }
        val answer = request("PUT", relayUrl, "/v1/installations/$installationId", bearer = credential, body = body)
        if (answer.status == 401) return false
        requireSuccess(answer)
        return true
    }

    /** Removes this phone's registration (`DELETE /v1/installations/{id}`). */
    suspend fun delete(relayUrl: String, installationId: String, credential: String) {
        val answer = request("DELETE", relayUrl, "/v1/installations/$installationId", bearer = credential, body = null)
        // A relay that already forgot the installation (401) or never had it
        // (404 for a registration it pruned) has nothing left to remove.
        if (answer.status == 401 || answer.status == 404) return
        requireSuccess(answer)
    }

    /**
     * A new one-time pairing code, bound to the saved dashboard this phone
     * names (`POST /v1/installations/{id}/pairings`, relay #148).
     */
    suspend fun createPairing(
        relayUrl: String,
        installationId: String,
        credential: String,
        dashboardId: String,
    ): PairingCode {
        val answer = requireSuccess(
            request(
                "POST",
                relayUrl,
                "/v1/installations/$installationId/pairings",
                bearer = credential,
                body = buildJsonObject { put("dashboard_id", dashboardId) },
            ),
        )
        val code = answer.string("pairing_code") ?: throw malformedAnswer()
        return PairingCode(code = code, expiresAt = answer.string("expires_at"))
    }

    /** The relay's status and parsed answer, so a caller can read a refusal's code. */
    class Answer(val status: Int, val body: JsonObject?)

    private suspend fun request(
        method: String,
        relayUrl: String,
        path: String,
        bearer: String?,
        body: JsonObject?,
    ): Answer = withContext(Dispatchers.IO) {
        val base = relayUrl.trim().trimEnd('/').toHttpUrlOrNull()
            ?: throw PushException("The push relay's address isn't a URL Conduit can use.")
        if (!allowsCredentialTransport(base)) {
            throw PushException("The push relay must use HTTPS (or this phone's own loopback address).")
        }
        val url = base.newBuilder().addPathSegments(path.trim('/')).build()
        val builder = Request.Builder().url(url)
        bearer?.let { builder.header("Authorization", "Bearer $it") }
        when (method) {
            "GET" -> builder.get()
            "DELETE" -> builder.delete()
            else -> builder.method(
                method,
                (body ?: JsonObject(emptyMap())).toString().toRequestBody(JSON_MEDIA_TYPE),
            )
        }
        val response = try {
            client.newCall(builder.build()).execute()
        } catch (e: IOException) {
            throw PushException(UNREACHABLE_MESSAGE, e)
        }
        response.use { answered ->
            Answer(answered.code, parseObjectOrNull(answered.body?.string().orEmpty()))
        }
    }

    /** [answer]'s body when the relay accepted the request, else a [PushException] saying why not. */
    private fun requireSuccess(answer: Answer): JsonObject {
        if (answer.status in 200..299) return answer.body ?: JsonObject(emptyMap())
        throw PushException(messageFor(answer.status, answer.body))
    }

    private fun parseObjectOrNull(text: String): JsonObject? {
        if (text.isBlank()) return null
        return try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** What a person can do about a refusal, in the relay's own error code terms. */
    private fun messageFor(status: Int, body: JsonObject?): String {
        val code = body?.string("error") ?: ""
        return when {
            status == 401 -> "The push relay no longer knows this phone. Turn notifications off and on again."
            code == "invalid_topic" -> "This relay sends to another app, not Conduit. Check the relay's app id."
            code == "invalid_device_token" -> "The push relay refused this phone's notification token. Turn notifications off and on again."
            code == "token_proof_required" ->
                "This relay wants registration proof this version doesn't send yet. Set RELAY_TOKEN_PROOF=optional on the relay, then try again."
            code == "installation_limit_reached" -> "The push relay is full. Try again later, or raise the relay's limit."
            status == 429 -> "The push relay is busy right now. Wait a moment, then try again."
            status == 400 -> if (code.isNotBlank()) "The push relay refused this request ($code)." else "The push relay refused this request."
            status in 500..599 -> "The push relay had a problem. Check the relay's logs, then try again."
            else -> "The push relay didn't accept this request" + if (code.isNotBlank()) " ($code)." else "."
        }
    }

    private fun malformedAnswer(): PushException =
        PushException("The push relay's answer wasn't one Conduit understands.")

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }

    companion object {
        /** How long one relay call may take before it fails. */
        const val CALL_TIMEOUT_SECONDS = 30L

        /** The Android app id the relay registers as its topic (`APNS_TOPIC` on this fork). */
        const val BUNDLE_ID = "app.conduit.android"

        /**
         * Whether a credential may cross this transport: HTTPS, or plain HTTP
         * to this phone's own loopback, as iOS `RelayTransportPolicy` allows
         * for self-hosted development.
         */
        fun allowsCredentialTransport(url: HttpUrl): Boolean {
            if (url.isHttps) return true
            if (url.scheme != "http") return false
            return url.host.lowercase() in setOf("localhost", "127.0.0.1", "::1")
        }

        private const val UNREACHABLE_MESSAGE =
            "Conduit couldn't reach the push relay. Check this device's network connection, then try again."

        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
