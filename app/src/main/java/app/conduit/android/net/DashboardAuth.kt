package app.conduit.android.net

import app.conduit.android.data.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException

/**
 * Authentication failures for dashboard sign-in. Each case maps to its own
 * user-facing message upstream; nothing here crashes.
 */
sealed class AuthError : Exception {
    constructor() : super()
    constructor(message: String) : super(message)
    constructor(message: String, cause: Throwable) : super(message, cause)

    /** Wrong username/password (HTTP 401/403 on login). */
    object BadCredentials : AuthError("Bad credentials")

    /** Too many attempts (HTTP 429). */
    object RateLimited : AuthError(tr("Rate limited"))

    /** Server answered but isn't a Hermes dashboard (e.g. HTML 200, non-JSON). */
    object NotHermes : AuthError("Not a Hermes dashboard")

    /** No response / connection failure. */
    data class Network(override val cause: Throwable) : AuthError("Network error", cause)

    /** Server answered with an unexpected status. */
    data class Server(val status: Int) : AuthError("Server error (HTTP $status)")
}

/** How the app authenticates to a dashboard. */
sealed interface AuthMode {
    /** Pre-issued session token (header `X-Hermes-Session-Token`, ws `?token=`). */
    data class Token(val token: String) : AuthMode

    /** Username + password → login cookies → ws-ticket. */
    data class Password(val user: String, val pass: String) : AuthMode
}

/**
 * Dashboard authentication over OkHttp. Pure Kotlin/JVM; no Android framework.
 *
 * The supplied [client] is wrapped in a derived client that disables OkHttp's
 * own redirect handling and re-follows redirects only for same-origin targets
 * (never leaking cookies / authorization cross-origin).
 */
class DashboardAuth(
    baseUrl: String,
    client: OkHttpClient,
) {
    private val baseUrl: String = DashboardUrl.normalize(baseUrl)

    private val client: OkHttpClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(SameOriginRedirectInterceptor)
        .build()

    /** `GET /api/status`. Public on Hermes. @throws AuthError */
    suspend fun status(): JsonObject = withContext(Dispatchers.IO) {
        val body = executeJson(
            Request.Builder().url(DashboardUrl.endpoint(baseUrl, "/api/status")).get().build(),
        )
        parseJsonObject(body)
    }

    /**
     * `GET /` and scrape `window.__HERMES_SESSION_TOKEN__="…"` (loopback token
     * mode). Returns `null` if the page can't be fetched or no token is present.
     */
    suspend fun loopbackToken(): String? = withContext(Dispatchers.IO) {
        try {
            val response = client.newCall(
                Request.Builder().url(DashboardUrl.endpoint(baseUrl, "/")).get().build(),
            ).execute()
            response.use {
                if (!it.isSuccessful) return@withContext null
                val body = (it.body?.string().orEmpty())
                SESSION_TOKEN_REGEX.find(body)?.groupValues?.get(1)
            }
        } catch (e: IOException) {
            null
        }
    }

    /**
     * Build the `/api/ws` WebSocket URL.
     *
     * - [AuthMode.Token]: `?token=` with **no** HTTP call.
     * - [AuthMode.Password]: `login(...)` then `mintTicket(...)` → `?ticket=`.
     */
    suspend fun socketUrl(mode: AuthMode): String = when (mode) {
        is AuthMode.Token -> {
            val http = DashboardUrl.endpoint(baseUrl, "/api/ws")
                .newBuilder()
                .addQueryParameter("token", mode.token)
                .build()
                .toString()
            WS_SCHEME_PREFIX.replace(http, "${webSocketScheme(baseUrl)}://")
        }

        is AuthMode.Password -> {
            val provider = passwordProvider() ?: "basic"
            val cookies = login(mode.user, mode.pass, provider)
            val (ticket, _) = mintTicket(cookies)
            DashboardUrl.webSocket(baseUrl, ticket)
        }
    }

    /**
     * A WebSocket URL for another dashboard route (`/api/audio/transcribe-stream`
     * and `speak-stream`), authenticated like [socketUrl]: `?token=` or a fresh
     * `?ticket=`, plus [query] (the `profile`). iOS builds these in
     * `HermesVoiceGateway.liveTranscriptionRequest`.
     */
    suspend fun socketUrlFor(mode: AuthMode, path: String, query: List<Pair<String, String>>): String {
        val builder = DashboardUrl.endpoint(baseUrl, path).newBuilder()
        when (mode) {
            is AuthMode.Token -> builder.addQueryParameter("token", mode.token)
            is AuthMode.Password -> {
                val provider = passwordProvider() ?: "basic"
                val (ticket, _) = mintTicket(login(mode.user, mode.pass, provider))
                builder.addQueryParameter("ticket", ticket)
            }
        }
        query.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        return WS_SCHEME_PREFIX.replace(builder.build().toString(), "${webSocketScheme(baseUrl)}://")
    }

    /**
     * `GET /api/auth/providers`; returns the `name` of the first provider with
     * `"supports_password": true`, or `null` when the route answers 503 ("no auth
     * providers registered", token-only mode) or no provider supports passwords.
     *
     * Other non-2xx → [AuthError]; 2xx non-JSON / missing `providers` →
     * [AuthError.NotHermes].
     */
    suspend fun passwordProvider(): String? = withContext(Dispatchers.IO) {
        val url = DashboardUrl.endpoint(baseUrl, "/api/auth/providers")
        val response = call(Request.Builder().url(url).get().build())
        response.use {
            if (it.code == HTTP_SERVICE_UNAVAILABLE) return@withContext null
            if (!it.isSuccessful) throw errorFor(it.code)
            val providers = parseProviders(it.body?.string().orEmpty())
                ?: throw AuthError.NotHermes
            providers.firstOrNull { p ->
                (p as? JsonObject)?.get("supports_password")?.jsonPrimitive?.booleanOrNull == true
            }?.let { p ->
                (p as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull
            }
        }
    }

    /**
     * `GET /api/auth/providers`; true iff **any** provider has
     * `"supports_password": true`. `name`/`id` are ignored.
     *
     * HTTP 503 on this route ("no auth providers registered", token-only mode)
     * → `false`. Other non-2xx → [AuthError]; 2xx non-JSON / missing
     * `providers` → [AuthError.NotHermes].
     */
    suspend fun needsPassword(): Boolean = passwordProvider() != null

    /**
     * `POST {base}/auth/password-login` JSON `{"provider","username","password"}`.
     * @return cookies set by the server.
     * @throws AuthError.BadCredentials on 401/403, RateLimited on 429,
     *   Server on other non-2xx, Network on I/O failure.
     */
    suspend fun login(user: String, pass: String, provider: String = "basic"): List<Cookie> = withContext(Dispatchers.IO) {
        val url = DashboardUrl.endpoint(baseUrl, "/auth/password-login")
        val payload = JsonObject(
            mapOf(
                "provider" to JsonPrimitive(provider),
                "username" to JsonPrimitive(user),
                "password" to JsonPrimitive(pass),
            ),
        ).toString()
        val request = Request.Builder().url(url).post(payload.toRequestBody(JSON_MEDIA_TYPE)).build()
        val response = call(request)
        response.use {
            if (!it.isSuccessful) throw errorFor(it.code)
            collectCookies(it)
        }
    }

    /**
     * `POST {base}/api/auth/ws-ticket` with [cookies]. Returns the `ticket`
     * plus the cookie list with any rotated `Set-Cookie`s merged in.
     *
     * A 2xx body lacking a `ticket` → [AuthError.Server] with that status.
     */
    suspend fun mintTicket(cookies: List<Cookie>): Pair<String, List<Cookie>> = withContext(Dispatchers.IO) {
        val url = DashboardUrl.endpoint(baseUrl, "/api/auth/ws-ticket")
        val builder = Request.Builder().url(url).post(EMPTY_BODY)
        if (cookies.isNotEmpty()) {
            // Same-origin dashboard; send the supplied cookies (OkHttp would
            // restrict by inferred Path, but login + ticket share an origin).
            builder.header("Cookie", cookies.joinToString("; ") { "${it.name}=${it.value}" })
        }
        val response = call(builder.build())
        response.use {
            if (!it.isSuccessful) throw errorFor(it.code)
            val body = (it.body?.string().orEmpty())
            val ticket = tryParseJsonObject(body)?.get("ticket")?.jsonPrimitive?.contentOrNull
            if (ticket.isNullOrBlank()) throw AuthError.Server(it.code)
            val merged = mergeCookies(cookies, collectCookies(it))
            ticket to merged
        }
    }

    // --- internals ---

    private fun call(request: Request): Response =
        try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            throw AuthError.Network(e)
        }

    private fun executeJson(request: Request): String {
        val response = call(request)
        response.use {
            if (!it.isSuccessful) throw errorFor(it.code)
            return (it.body?.string().orEmpty())
        }
    }

    private fun errorFor(code: Int): AuthError = when (code) {
        HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> AuthError.BadCredentials
        HTTP_TOO_MANY_REQUESTS -> AuthError.RateLimited
        else -> AuthError.Server(code)
    }

    private fun collectCookies(response: Response): List<Cookie> {
        val url = response.request.url
        // Parse against a root-path URL so a Set-Cookie without an explicit
        // Path defaults to "/" (RFC 6265 directory inference would otherwise
        // scope it to e.g. /auth and it wouldn't match /api/auth/ws-ticket).
        val rootUrl = url.newBuilder().encodedPath("/").query(null).fragment(null).build()
        return response.headers(SET_COOKIE).mapNotNull { Cookie.parse(rootUrl, it) }
    }

    private fun mergeCookies(existing: List<Cookie>, rotated: List<Cookie>): List<Cookie> {
        val byKey = LinkedHashMap<Triple<String, String, String>, Cookie>()
        for (cookie in existing) byKey[cookie.key()] = cookie
        for (cookie in rotated) byKey[cookie.key()] = cookie
        return byKey.values.toList()
    }

    private fun Cookie.key(): Triple<String, String, String> = Triple(name, domain, path)

    private fun parseJsonObject(body: String): JsonObject =
        tryParseJsonObject(body) ?: throw AuthError.NotHermes

    private fun tryParseJsonObject(body: String): JsonObject? {
        if (body.isBlank()) return null
        return try {
            Json.parseToJsonElement(body) as? JsonObject
        } catch (e: SerializationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private fun parseProviders(body: String): JsonArray? {
        if (body.isBlank()) return null
        val element = try {
            Json.parseToJsonElement(body)
        } catch (e: SerializationException) {
            return null
        } catch (e: IllegalArgumentException) {
            return null
        }
        return when (element) {
            is JsonArray -> element
            is JsonObject -> element["providers"] as? JsonArray
            else -> null
        }
    }

    private fun webSocketScheme(base: String): String =
        if (DashboardUrl.endpoint(base, "/api/ws").scheme == "https") "wss" else "ws"

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val EMPTY_BODY = "".toRequestBody(null)
        private val WS_SCHEME_PREFIX = Regex("^https?://")
        private val SESSION_TOKEN_REGEX = Regex("""__HERMES_SESSION_TOKEN__\s*=\s*["']([^"']*)["']""")

        private const val SET_COOKIE = "Set-Cookie"
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private const val HTTP_SERVICE_UNAVAILABLE = 503
    }
}

/**
 * Follows redirects, but **only same-origin**. OkHttp's own redirect handling
 * must be disabled on the wrapped client. Cross-origin redirects are returned
 * as-is (not followed); nothing is sent to the other origin.
 */
internal object SameOriginRedirectInterceptor : Interceptor {
    private const val MAX_REDIRECTS = 5

    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        var response = chain.proceed(request)
        var redirects = 0
        // Session cookies set on intermediate (redirect) hops must not be lost:
        // accumulate every hop's Set-Cookie and re-attach them to the final
        // response so callers see cookies from the whole chain.
        val accumulatedCookies = mutableListOf<String>()

        while (response.isRedirect && redirects < MAX_REDIRECTS) {
            val location = response.header("Location") ?: break
            val target = response.request.url.resolve(location) ?: break
            if (!isSameOrigin(response.request.url, target)) break

            val code = response.code
            val originalMethod = request.method
            accumulatedCookies += response.headers("Set-Cookie")
            response.close()

            val builder = request.newBuilder().url(target)
            // 301/302/303 rewrite POST to GET; 307/308 keep method + body.
            if (originalMethod == "POST" && code != 307 && code != 308) {
                builder.get()
            }
            request = builder.build()
            response = chain.proceed(request)
            redirects++
        }

        if (accumulatedCookies.isEmpty()) return response
        val withCookies = response.newBuilder()
        for (cookie in accumulatedCookies) withCookies.addHeader("Set-Cookie", cookie)
        return withCookies.build()
    }

    private fun isSameOrigin(a: HttpUrl, b: HttpUrl): Boolean =
        a.scheme == b.scheme && a.host == b.host && a.port == b.port
}
