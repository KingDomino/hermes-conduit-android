package app.conduit.android.push

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import app.conduit.android.data.openOrReset
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap

/**
 * What the relay is told to send, the Android port of iOS
 * `ConduitNotificationPreferences`. Key names are the relay's own
 * (`relay/src/store.mjs` `defaultPreferences`); a relay fills any key this
 * app leaves out with its default.
 */
data class NotificationPreferences(
    val enabled: Boolean = true,
    val approvalNeeded: Boolean = true,
    val inputNeeded: Boolean = true,
    val responseReady: Boolean = true,
    val turnFailed: Boolean = true,
    val backgroundTaskFinished: Boolean = true,
    val completionSound: Boolean = true,
    val attentionSound: Boolean = true,
    val showPreviews: Boolean = false,
    /** The chat's title and the profile without the reply's words (#1415); on for a new registration. */
    val showChatNames: Boolean = true,
    val decisionCards: Boolean = true,
    val roomInvite: Boolean = true,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("enabled", enabled)
        put("approval_needed", approvalNeeded)
        put("input_needed", inputNeeded)
        put("response_ready", responseReady)
        put("turn_failed", turnFailed)
        put("background_task_finished", backgroundTaskFinished)
        put("completion_sound", completionSound)
        put("attention_sound", attentionSound)
        put("show_previews", showPreviews)
        put("show_chat_names", showChatNames)
        put("decision_cards", decisionCards)
        put("room_invite", roomInvite)
    }

    companion object {
        /** [stored] with any missing key at its default, as iOS tolerates an older saved registration. */
        fun fromJson(stored: JsonObject?): NotificationPreferences {
            val defaults = NotificationPreferences()
            if (stored == null) return defaults
            fun bool(key: String, fallback: Boolean): Boolean =
                (stored[key] as? JsonPrimitive)?.booleanOrNull ?: fallback
            return NotificationPreferences(
                enabled = bool("enabled", defaults.enabled),
                approvalNeeded = bool("approval_needed", defaults.approvalNeeded),
                inputNeeded = bool("input_needed", defaults.inputNeeded),
                responseReady = bool("response_ready", defaults.responseReady),
                turnFailed = bool("turn_failed", defaults.turnFailed),
                backgroundTaskFinished = bool("background_task_finished", defaults.backgroundTaskFinished),
                completionSound = bool("completion_sound", defaults.completionSound),
                attentionSound = bool("attention_sound", defaults.attentionSound),
                showPreviews = bool("show_previews", defaults.showPreviews),
                showChatNames = bool("show_chat_names", defaults.showChatNames),
                decisionCards = bool("decision_cards", defaults.decisionCards),
                roomInvite = bool("room_invite", defaults.roomInvite),
            )
        }
    }
}

/**
 * This phone's relay registration (iOS `StoredRegistration`): the credential
 * the relay issued, which pairing it belongs to, and the preferences it was
 * registered with. Its `credential` is a secret: it is only ever stored
 * encrypted.
 */
data class RelayRegistration(
    val relayUrl: String,
    val installationId: String,
    val credential: String,
    val deviceToken: String?,
    val preferences: NotificationPreferences,
)

/**
 * Persistence for the push pairing: the configured relay, the relay
 * registration, the pairing keys, and the small facts the trust rule needs.
 *
 * The encrypted implementation mirrors `data/EncryptedCredentialStore`: a
 * Keystore-backed `EncryptedSharedPreferences`, no plaintext on disk.
 */
interface PushStore {
    /** The relay chosen in Settings, empty until one is set. */
    var relayUrl: String

    /** The relay registration, or null when notifications are off. */
    var registration: RelayRegistration?

    /** Whether this phone ever stored a pairing key (iOS `keysProvisioned`). */
    var keysProvisioned: Boolean

    /** The keyless pairings plaintext may still come from; frozen at the first key. */
    var knownGatewayIds: Set<String>

    fun keyRecords(): List<NotificationE2E.KeyRecord>

    fun saveKey(record: NotificationE2E.KeyRecord)

    fun removeKey(kid: String)

    /**
     * The UUID that names [baseUrl]'s dashboard on the relay (iOS
     * `SavedDashboard.id`), made with [make] and kept the first time so every
     * later pairing of that dashboard is stamped with the same id.
     */
    fun dashboardId(baseUrl: String, make: () -> String): String
}

/** Non-persistent store, used by tests. */
class InMemoryPushStore : PushStore {
    @Volatile override var relayUrl: String = ""
    @Volatile override var registration: RelayRegistration? = null
    @Volatile override var keysProvisioned: Boolean = false
    @Volatile override var knownGatewayIds: Set<String> = emptySet()

    private val keys = ConcurrentHashMap<String, NotificationE2E.KeyRecord>()
    private val dashboards = ConcurrentHashMap<String, String>()

    override fun keyRecords(): List<NotificationE2E.KeyRecord> = keys.values.toList()

    override fun saveKey(record: NotificationE2E.KeyRecord) {
        keys[record.kid] = record
    }

    override fun removeKey(kid: String) {
        keys.remove(kid)
    }

    override fun dashboardId(baseUrl: String, make: () -> String): String =
        dashboards.computeIfAbsent(baseUrl) { make() }
}

/**
 * [PushStore] backed by `androidx.security.crypto` EncryptedSharedPreferences,
 * with its own master key alias so wiping this store never touches the saved
 * sign-in in `conduit_credentials`.
 */
class EncryptedPushStore(context: Context) : PushStore {

    private val prefs = openOrReset(
        open = { open(context) },
        reset = {
            // The Keystore key backing this store is gone or unusable (a
            // backup restored the file without it): nothing here can be read
            // again, so start over rather than crash.
            context.deleteSharedPreferences(PREFS_NAME)
            deleteMasterKey()
        },
    )

    private fun open(context: Context): SharedPreferences {
        val prefs = EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            MasterKey.Builder(context, MASTER_KEY_ALIAS)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
        prefs.all
        return prefs
    }

    private fun deleteMasterKey() {
        try {
            KeyStore.getInstance(ANDROID_KEY_STORE).apply {
                load(null)
                deleteEntry(MASTER_KEY_ALIAS)
            }
        } catch (e: GeneralSecurityException) {
            // Nothing to delete; the store is already gone.
        } catch (e: java.io.IOException) {
            // Same.
        }
    }

    override var relayUrl: String
        get() = prefs.getString(KEY_RELAY_URL, null).orEmpty()
        set(value) {
            prefs.edit().putString(KEY_RELAY_URL, value).apply()
        }

    @get:Synchronized
    @set:Synchronized
    override var registration: RelayRegistration?
        get() = prefs.getString(KEY_REGISTRATION, null)?.let { stored ->
            try {
                registrationFromJson(Json.parseToJsonElement(stored) as? JsonObject)
            } catch (e: IllegalArgumentException) {
                null
            }
        }
        set(value) {
            val editor = prefs.edit()
            if (value == null) editor.remove(KEY_REGISTRATION)
            else editor.putString(KEY_REGISTRATION, registrationToJson(value).toString())
            editor.apply()
        }

    override var keysProvisioned: Boolean
        get() = prefs.getBoolean(KEY_KEYS_PROVISIONED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_KEYS_PROVISIONED, value).apply()
        }

    override var knownGatewayIds: Set<String>
        get() = prefs.getStringSet(KEY_KNOWN_GATEWAYS, null)?.toSet() ?: emptySet()
        set(value) {
            prefs.edit().putStringSet(KEY_KNOWN_GATEWAYS, value).apply()
        }

    @Synchronized
    override fun keyRecords(): List<NotificationE2E.KeyRecord> =
        storedRecords().mapNotNull { recordFromJson(it) }

    @Synchronized
    override fun saveKey(record: NotificationE2E.KeyRecord) {
        val kept = storedRecords().filter { kidOf(it) != record.kid }
        write(kept + recordToJson(record))
    }

    @Synchronized
    override fun removeKey(kid: String) {
        write(storedRecords().filter { kidOf(it) != kid })
    }

    @Synchronized
    override fun dashboardId(baseUrl: String, make: () -> String): String {
        val ids = dashboardIds()
        ids[baseUrl]?.let { return it }
        val made = make()
        val updated = LinkedHashMap(ids).apply { put(baseUrl, made) }
        prefs.edit()
            .putString(KEY_DASHBOARD_IDS, JsonObject(updated.mapValues { JsonPrimitive(it.value) }).toString())
            .apply()
        return made
    }

    private fun storedRecords(): List<JsonObject> {
        val stored = prefs.getString(KEY_KEYS, null) ?: return emptyList()
        return try {
            (Json.parseToJsonElement(stored) as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
        } catch (e: IllegalArgumentException) {
            emptyList()
        }
    }

    private fun write(records: List<JsonObject>) {
        prefs.edit().putString(KEY_KEYS, JsonArray(records).toString()).apply()
    }

    private fun dashboardIds(): Map<String, String> {
        val stored = prefs.getString(KEY_DASHBOARD_IDS, null) ?: return emptyMap()
        return try {
            val obj = Json.parseToJsonElement(stored) as? JsonObject ?: return emptyMap()
            obj.mapNotNull { (key, value) -> (value as? JsonPrimitive)?.contentOrNull?.let { key to it } }.toMap()
        } catch (e: IllegalArgumentException) {
            emptyMap()
        }
    }

    companion object {
        private const val PREFS_NAME = "conduit_push"
        private const val MASTER_KEY_ALIAS = "conduit_push_master_key"
        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
        private const val KEY_RELAY_URL = "relay_url"
        private const val KEY_REGISTRATION = "registration"
        private const val KEY_KEYS = "e2e_keys"
        private const val KEY_KEYS_PROVISIONED = "e2e_keys_provisioned"
        private const val KEY_KNOWN_GATEWAYS = "e2e_known_gateways"
        private const val KEY_DASHBOARD_IDS = "dashboard_ids"
    }
}

/** A registration as JSON, the secret included: the store encrypts it. */
internal fun registrationToJson(registration: RelayRegistration): JsonObject = buildJsonObject {
    put("relay_url", registration.relayUrl)
    put("installation_id", registration.installationId)
    put("credential", registration.credential)
    registration.deviceToken?.let { put("device_token", it) }
    put("preferences", registration.preferences.toJson())
}

/** A stored registration, or null when it is missing the credential or its pairing. */
internal fun registrationFromJson(value: JsonObject?): RelayRegistration? {
    if (value == null) return null
    fun string(key: String): String? = (value[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
    return RelayRegistration(
        relayUrl = string("relay_url") ?: return null,
        installationId = string("installation_id") ?: return null,
        credential = string("credential") ?: return null,
        deviceToken = string("device_token"),
        preferences = NotificationPreferences.fromJson(value["preferences"] as? JsonObject),
    )
}

/** A pairing key as JSON; the secret is base64url, as the protocol writes it. */
internal fun recordToJson(record: NotificationE2E.KeyRecord): JsonObject = buildJsonObject {
    put("kid", record.kid)
    put("secret", NotificationE2E.base64Url(record.secret))
    put("installation_id", record.installationId)
    put("gateway_id", record.gatewayId)
    record.dashboardId?.let { put("dashboard_id", it) }
    record.profile?.let { put("profile", it) }
    put("created_at", record.createdAt)
    record.retiredAt?.let { put("retired_at", it) }
}

/** A stored key, or null when this build can't read it. */
internal fun recordFromJson(value: JsonObject?): NotificationE2E.KeyRecord? {
    if (value == null) return null
    fun string(key: String): String? = (value[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
    fun long(key: String): Long? = (value[key] as? JsonPrimitive)?.longOrNull
    return NotificationE2E.KeyRecord(
        kid = string("kid") ?: return null,
        secret = string("secret")?.let { NotificationE2E.base64UrlDecoded(it) } ?: return null,
        installationId = string("installation_id") ?: return null,
        gatewayId = string("gateway_id") ?: return null,
        dashboardId = string("dashboard_id"),
        profile = string("profile"),
        createdAt = long("created_at") ?: return null,
        retiredAt = long("retired_at"),
    )
}

internal fun kidOf(value: JsonObject): String? = (value["kid"] as? JsonPrimitive)?.contentOrNull

/**
 * The sealed messages already seen, so a redelivered push shows generic text
 * once and never routes twice (iOS `E2ESeenStore`). Android has no extension
 * process to share it with, so one file is enough.
 */
interface SeenStore {
    /** Records [key] in [namespace]; false when it was already there (a replay). */
    fun insert(key: String, namespace: String, now: Long = System.currentTimeMillis()): Boolean
}

/** Twice the freshness window, as iOS keeps the delivered-push record. */
private const val SEEN_RETENTION_MS = 2 * NotificationE2E.maxAgeMs

/** Non-persistent [SeenStore], used by tests. */
class MemorySeenStore : SeenStore {
    private val entries = ConcurrentHashMap<String, Long>()

    @Synchronized
    override fun insert(key: String, namespace: String, now: Long): Boolean {
        val entry = "$namespace:$key"
        val cutoff = now - SEEN_RETENTION_MS
        entries.entries.removeAll { it.value < cutoff }
        return entries.putIfAbsent(entry, now) == null
    }
}

/**
 * [SeenStore] kept in a JSON file, like iOS's. Entries older than the
 * freshness window are pruned: the envelope check already rejects anything
 * that old.
 */
class FileSeenStore(private val file: File) : SeenStore {

    @Synchronized
    override fun insert(key: String, namespace: String, now: Long): Boolean {
        val entries = load()
        val entry = "$namespace:$key"
        val cutoff = now - SEEN_RETENTION_MS
        entries.entries.removeAll { it.value < cutoff }
        if (entries.containsKey(entry)) return false
        entries[entry] = now
        if (entries.size > MAX_ENTRIES) {
            entries.entries.sortedBy { it.value }.take(entries.size - MAX_ENTRIES).forEach { entries.remove(it.key) }
        }
        store(entries)
        return true
    }

    private fun load(): MutableMap<String, Long> {
        if (!file.exists()) return mutableMapOf()
        return try {
            val obj = Json.parseToJsonElement(file.readText()) as? JsonObject ?: return mutableMapOf()
            obj.mapNotNull { (key, value) -> (value as? JsonPrimitive)?.longOrNull?.let { key to it } }
                .toMap().toMutableMap()
        } catch (e: IllegalArgumentException) {
            mutableMapOf()
        } catch (e: java.io.IOException) {
            mutableMapOf()
        }
    }

    private fun store(entries: Map<String, Long>) {
        try {
            val json = JsonObject(entries.mapValues { JsonPrimitive(it.value) }).toString()
            val temporary = File(file.parentFile, "${file.name}.tmp")
            temporary.writeText(json)
            if (!temporary.renameTo(file)) {
                file.writeText(json)
                temporary.delete()
            }
        } catch (e: java.io.IOException) {
            Log.w("ConduitPush", "couldn't keep the delivered-push record", e)
        }
    }

    companion object {
        private const val MAX_ENTRIES = 4096
    }
}
