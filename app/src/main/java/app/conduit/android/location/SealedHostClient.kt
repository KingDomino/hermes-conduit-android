package app.conduit.android.location

import app.conduit.android.net.DashboardHttpException
import app.conduit.android.push.NotificationE2E
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.IOException

/** One request to the bound dashboard's plugin routes, already for the bound profile. */
fun interface HostCall {
    suspend fun call(method: String, path: String, query: List<Pair<String, String>>, body: JsonObject?): JsonObject
}

/** Where the agreed key is kept (encrypted on the phone). */
interface SealedKeyStore {
    fun load(): SealingScheme.SessionKey?
    fun save(key: SealingScheme.SessionKey): Boolean
    fun clear()
}

/** The plugin route that has no location (or health) sync on this host. */
class SealedRouteMissing : IOException("The host has no sync route for this.")

/** What a send came to. */
enum class SendOutcome {
    SENT,

    /** The host won't take this as it is: sending it again won't help. */
    REFUSED,

    /** Not sent now (no connection, signed out, a plugin that needs an update): kept to try later. */
    FAILED,
}

/** Why sending stopped, as Settings shows it (iOS `LocationSyncPause`, shared with health). */
sealed interface SyncPause {
    data object SignInRequired : SyncPause
    data object PluginMissing : SyncPause

    /** The profile turned the plugin off: how to turn it on. */
    data class PluginOff(val remedy: String) : SyncPause
    data class Refused(val detail: String) : SyncPause
}

/** The host's 409 wordings (iOS `HostKeyConflict`). */
object HostKeyConflict {
    private val keyLossMarkers = listOf(
        "unknown_key", "bad_seal", "unknown key", "key isn't on this profile", "didn't open with this device's key",
    )

    private fun normalize(detail: String): String = detail.lowercase().replace('’', '\'')

    /** Whether a 409's detail says the host lost or replaced this phone's key. */
    fun isKeyLoss(detail: String): Boolean = normalize(detail).let { n -> keyLossMarkers.any { n.contains(it) } }

    /** Whether a 409's detail says the host's store was written by a newer plugin: updating the plugin fixes it. */
    fun isNewerPluginStore(detail: String): Boolean {
        val n = normalize(detail)
        return n.contains("newer plugin") || n.contains("schema")
    }
}

/**
 * Agrees a key with the host and posts sealed batches: the part location and
 * health syncing share (iOS `LocationSyncEngine.ensureKey` and `send`,
 * `HealthSyncEngine`'s own).
 */
class SealedHostClient(
    private val base: String,
    private val scheme: SealingScheme,
    private val keys: SealedKeyStore,
    private val host: HostCall,
    private val deviceName: String,
) {
    /** A key agreed this run that the store wouldn't keep: used until the app quits. */
    private var unsavedKey: SealingScheme.SessionKey? = null

    /** Bumped by each new or forgotten key. */
    var keyAgreements: Int = 0
        private set

    /** The key's host generation from its last answer, when it sent one. */
    var lastGeneration: String? = null
        private set

    /** The key the last [postSealed] sent under, so its caller can open a sealed reply to that batch. */
    var lastKey: SealingScheme.SessionKey? = null
        private set

    suspend fun request(method: String, subPath: String, body: JsonObject? = null, query: List<Pair<String, String>> = emptyList()): JsonObject =
        host.call(method, "$base$subPath", query, body)

    /** The agreed key, set up when the phone has none for this device. */
    suspend fun ensureKey(deviceId: String): SealingScheme.SessionKey {
        for (key in listOfNotNull(keys.load(), unsavedKey)) if (key.deviceId == deviceId) return key
        val device = scheme.newDeviceKeys()
        val answer = try {
            request(
                "POST", "/key",
                buildJsonObject {
                    put("device_id", deviceId)
                    put("device_name", deviceName)
                    put("public_key", NotificationE2E.base64Url(device.publicKey))
                },
            )
        } catch (e: DashboardHttpException) {
            if (e.status == 404 && pluginOffRemedy(e.detail) == null) throw SealedRouteMissing()
            throw e
        }
        val hostPublic = (answer["host_public_key"] as? JsonPrimitive)?.contentOrNull
        val kid = (answer["kid"] as? JsonPrimitive)?.contentOrNull
        if (hostPublic == null || kid == null) throw IOException("The host didn't return a key.")
        val key = scheme.agree(device, deviceId, hostPublic, kid)
        if (keys.save(key)) unsavedKey = null else unsavedKey = key
        keyAgreements++
        lastGeneration = (answer["generation"] as? JsonPrimitive)?.contentOrNull
        return key
    }

    fun clearKey() {
        keys.clear()
        unsavedKey = null
        lastKey = null
        keyAgreements++
    }

    /** Posts [plaintext] sealed under the key, agreeing a key first and again once if the host says it lost it. */
    suspend fun postSealed(
        deviceId: String,
        batchId: String,
        subPath: String = "/ingest",
        /** The batch's bytes; asked again with `true` after the key was agreed anew, since the host's copy of everything is then gone. */
        plaintext: (rekeyed: Boolean) -> ByteArray,
    ): JsonObject {
        var key = ensureKey(deviceId)
        lastKey = key
        return try {
            request("POST", subPath, scheme.envelope(plaintext(false), key, batchId))
        } catch (e: DashboardHttpException) {
            if (e.status != 409 || !HostKeyConflict.isKeyLoss(e.detail)) throw e
            // unknown_key or bad_seal: the host forgot or replaced this phone's key. Agree a new one, once.
            clearKey()
            key = ensureKey(deviceId)
            lastKey = key
            request("POST", subPath, scheme.envelope(plaintext(true), key, batchId))
        }
    }

    /** Sharing moved to another destination, or the host's copy was deleted. */
    fun forgetHost() = clearKey()

    companion object {
        /**
         * The remedy a profile that turned the plugin off gives with its 404 (iOS
         * `DashboardTicketBridgeError.pluginOffDetail`): the host words it as "plugin ... off/disabled".
         */
        fun pluginOffRemedy(detail: String): String? {
            val d = detail.trim()
            val n = d.lowercase()
            return if (n.contains("plugin") && (n.contains("turned off") || n.contains("disabled") || n.contains("is off"))) d else null
        }

        /** Percent-encodes one query value. */
        fun encode(value: String): String = java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }
}
