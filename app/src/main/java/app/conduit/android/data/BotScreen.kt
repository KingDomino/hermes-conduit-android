package app.conduit.android.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.security.MessageDigest

/**
 * A bot's screen (Hermes' Bot Screen, iOS `BotScreen.swift`): the headless desktop on the Hermes
 * host that the bot's `computer_use` and headed browser act on, one per bot. Conduit watches it,
 * takes over (a sign-in, 2FA, a CAPTCHA) and hands back, through Hermes' `display.*` methods and
 * the screen's RFB stream on `/api/display/ws`, drawn by the bundled noVNC viewer page.
 *
 * Hermes runs it on Linux hosts only; elsewhere `display.status` says `supported: false` and
 * Conduit offers nothing.
 */
data class BotScreenLease(val holder: String = "agent", val viewerHash: String? = null, val epoch: Int = 0) {
    /** A person took over. */
    val isHuman: Boolean get() = holder == "human"

    fun isHeld(byViewerHash: String?): Boolean =
        isHuman && byViewerHash != null && viewerHash != null && viewerHash == byViewerHash

    companion object {
        fun parse(value: JsonElement?): BotScreenLease {
            val o = value as? JsonObject ?: return BotScreenLease()
            return BotScreenLease(
                holder = o.str("holder") ?: "agent",
                viewerHash = o.str("viewer_hash"),
                epoch = (o["epoch"] as? JsonPrimitive)?.intOrNull ?: 0,
            )
        }

        /** `viewer_hash` as Hermes writes it for a viewer id: the first 12 hex characters of its sha256. */
        fun hash(viewerId: String): String =
            MessageDigest.getInstance("SHA-256").digest(viewerId.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }.take(12)
    }
}

data class BotScreenStatus(
    val profile: String,
    /** A host that can have a screen (Linux). */
    val isSupported: Boolean,
    val isInstalled: Boolean,
    val missing: List<String>,
    val isRunning: Boolean,
    val geometry: String,
    /** The command that installs the packages, as typed on the host. */
    val installCommand: String?,
    /** Why a start would be refused now (low memory); shown in place of Start. */
    val blocker: String?,
    val lease: BotScreenLease,
    /** Hermes' key for the profile's home, which its events carry. */
    val profileKey: String,
) {
    /** The screen's size, for the viewer's frame; 16:10 when unknown. */
    val aspectRatio: Float
        get() {
            val parts = geometry.lowercase().split('x').mapNotNull { it.trim().toDoubleOrNull() }
            return if (parts.size == 2 && parts[0] > 0 && parts[1] > 0) (parts[0] / parts[1]).toFloat() else 1.6f
        }

    fun replacingLease(lease: BotScreenLease) = copy(lease = lease)

    companion object {
        /** Null when the answer doesn't say whether the host is supported. */
        fun parse(o: JsonObject): BotScreenStatus? {
            val supported = (o["supported"] as? JsonPrimitive)?.booleanOrNull ?: return null
            fun flag(key: String) = (o[key] as? JsonPrimitive)?.booleanOrNull ?: false
            return BotScreenStatus(
                profile = o.str("profile") ?: "",
                isSupported = supported,
                isInstalled = flag("installed"),
                missing = (o["missing"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
                isRunning = flag("running"),
                geometry = o.str("geometry") ?: "",
                installCommand = o.str("install_command")?.takeIf { it.isNotEmpty() },
                blocker = o.str("blocker")?.takeIf { it.isNotEmpty() },
                lease = BotScreenLease.parse(o["lease"]),
                profileKey = o.str("profile_key") ?: "",
            )
        }
    }
}

/** The keys the screen's type bar sends besides text, as X keysyms (iOS `BotScreenKey`). */
enum class BotScreenKey(val keysym: Int) {
    Enter(0xFF0D), Tab(0xFF09), Backspace(0xFF08), Escape(0xFF1B);

    companion object {
        const val BATCH = 4096

        /** The keysym for one typed code point: Latin-1 as itself, the rest as Unicode keysyms, a line break as Return. */
        fun keysym(codePoint: Int): Int = when {
            codePoint == '\n'.code || codePoint == '\r'.code -> Enter.keysym
            codePoint == '\t'.code -> Tab.keysym
            codePoint in 0x20..0x7E || codePoint in 0xA0..0xFF -> codePoint
            else -> 0x0100_0000 + codePoint
        }

        /** [text] as keysyms: a pasted CRLF is one Return. */
        fun keysyms(text: String): List<Int> =
            text.replace("\r\n", "\n").codePoints().toArray().map { keysym(it) }
    }
}

/** What the viewer page says to the app (`window.webkit.messageHandlers.screen.postMessage`). */
sealed interface BotScreenPageMessage {
    data object Ready : BotScreenPageMessage
    data class Send(val stream: Int?, val base64: String) : BotScreenPageMessage
    data class Close(val stream: Int?) : BotScreenPageMessage
    data class Connected(val stream: Int?) : BotScreenPageMessage
    data class Disconnected(val stream: Int?, val clean: Boolean) : BotScreenPageMessage
    data class Failed(val stream: Int?, val reason: String) : BotScreenPageMessage

    companion object {
        fun parse(o: JsonObject): BotScreenPageMessage? {
            val stream = (o["stream"] as? JsonPrimitive)?.intOrNull
            return when (o.str("type")) {
                "ready" -> Ready
                "send" -> Send(stream, o.str("data") ?: return null)
                "close" -> Close(stream)
                "connected" -> Connected(stream)
                "disconnected" -> Disconnected(stream, (o["clean"] as? JsonPrimitive)?.booleanOrNull ?: false)
                "failed" -> Failed(stream, o.str("reason") ?: "")
                else -> null
            }
        }
    }
}

/** The `display.*` calls (iOS `HermesClient.display`), each naming the bot's profile. */
class BotScreenApi(private val rpc: suspend (method: String, params: JsonObject, timeoutMs: Long) -> JsonObject) {
    suspend fun status(profile: String): BotScreenStatus? = BotScreenStatus.parse(call("display.status", profile))

    suspend fun start(profile: String): BotScreenStatus? = BotScreenStatus.parse(call("display.start", profile, timeoutMs = 60_000))

    suspend fun stop(profile: String): BotScreenStatus? = BotScreenStatus.parse(call("display.stop", profile))

    /** A single-use ticket for the RFB stream, the viewer id that holds the screen, and the status. */
    suspend fun observe(profile: String, viewerId: String?): Observed? {
        val answer = call("display.observe", profile, buildJsonObject { viewerId?.let { put("viewer_id", it) } })
        val ticket = answer.str("ticket") ?: return null
        val id = answer.str("viewer_id") ?: return null
        return Observed(ticket, id, answer.str("path") ?: "/api/display/ws", BotScreenStatus.parse(answer))
    }

    /** Take over: the person's keyboard and pointer drive the screen; the bot's screen tools are refused. */
    suspend fun acquire(profile: String, viewerId: String): BotScreenLease =
        BotScreenLease.parse(call("display.lease.acquire", profile, buildJsonObject { put("viewer_id", viewerId); put("reason", "Conduit") })["lease"])

    /** Hand back: the bot has control again; [force] takes it from whoever holds it. */
    suspend fun release(profile: String, viewerId: String?, force: Boolean = false): BotScreenLease =
        BotScreenLease.parse(
            call(
                "display.lease.release", profile,
                buildJsonObject {
                    if (viewerId != null && !force) put("viewer_id", viewerId)
                    if (force) put("force", true)
                },
            )["lease"],
        )

    data class Observed(val ticket: String, val viewerId: String, val path: String, val status: BotScreenStatus?)

    private suspend fun call(method: String, profile: String, extra: JsonObject = JsonObject(emptyMap()), timeoutMs: Long = 20_000): JsonObject {
        val params = buildJsonObject {
            extra.forEach { (k, v) -> put(k, v) }
            put("profile", profile)
        }
        return rpc(method, params, timeoutMs)
    }

    companion object {
        /** The gateway's "method not found": a Hermes without `display.*`. */
        const val METHOD_NOT_FOUND = -32601

        /** A close code meaning someone else took the screen over (iOS `controlTakenCode`). */
        const val CONTROL_TAKEN_CODE = 4000
        const val MAX_RAPID_EVICTIONS = 3
    }
}

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
