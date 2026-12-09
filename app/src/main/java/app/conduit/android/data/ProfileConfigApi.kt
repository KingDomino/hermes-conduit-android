package app.conduit.android.data

import app.conduit.android.net.DashboardHttp
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException

/**
 * `GET`/`PUT /api/config` for a profile, ported from iOS
 * `Conduit/Services/AppState+ProfileConfig.swift`: the reads
 * (`loadProfileSettings`, `loadProfileConfigSchema`,
 * `loadProfileConfigOptions`) and `setProfileSetting`, whose write reads a
 * fresh config, changes one key and PUTs the whole thing back. One write at
 * a time, as iOS' `ProfileConfigWriteQueue`, so two overlapping round trips
 * can't put back what the other changed.
 */
class ProfileConfigApi(private val http: DashboardHttp) {

    private val writeQueue = Mutex()

    /** The config values for [keys]; unset keys are left out (iOS `loadProfileSettings`). */
    suspend fun readValues(profile: String, keys: List<String>): Map<String, ProfileSettingValue> {
        val config = http.json("GET", CONFIG_PATH, profileQuery(profile))
        return keys.mapNotNull { key ->
            ProfileSettings.readValue(config, key)?.let { key to it }
        }.toMap()
    }

    /** The profile's whole config, as `GET /api/config` answers. */
    suspend fun readConfig(profile: String): JsonObject = http.json("GET", CONFIG_PATH, profileQuery(profile))

    /** `GET /api/config/schema`; empty when it can't be parsed, meaning "show every setting". */
    suspend fun schema(profile: String): ProfileConfigSchema =
        ProfileConfigSchema.fromJson(http.json("GET", SCHEMA_PATH, profileQuery(profile)))

    /**
     * The dynamic choices for a page (iOS `loadProfileConfigOptions`): the
     * config's personalities and the plugin hub's ready memory providers and
     * context engines. Built-in defaults when either read fails.
     */
    suspend fun options(profile: String): ProfileConfigOptions {
        return try {
            val config = http.json("GET", CONFIG_PATH, profileQuery(profile))
            val plugins = http.json("GET", PLUGINS_HUB_PATH, profileQuery(profile))
            ProfileSettings.options(config, plugins)
        } catch (e: IOException) {
            ProfileConfigOptions()
        }
    }

    /**
     * Saves one setting. The default profile's `memory.provider` and
     * `context.engine` go through the plugin-providers route instead
     * (Hermes writes its config for them); every other key is a fresh read,
     * one changed key, then `PUT /api/config {config, profile}`.
     *
     * @return false when the value can't be written at all (an unknown
     *   Thinking or Open tool cards choice).
     * @throws IOException when a dashboard call fails.
     */
    suspend fun save(profile: String, key: String, value: ProfileSettingValue): Boolean =
        writeQueue.withLock {
            if (!ProfileSettings.canWrite(key, value)) return@withLock false
            if (profile == DEFAULT_PROFILE && (key == CONTEXT_ENGINE || key == MEMORY_PROVIDER)) {
                val body = buildJsonObject {
                    put(
                        if (key == CONTEXT_ENGINE) "context_engine" else "memory_provider",
                        value.textValue ?: "",
                    )
                }
                http.json("PUT", PLUGIN_PROVIDERS_PATH, emptyList(), body)
                return@withLock true
            }
            val config = http.json("GET", CONFIG_PATH, profileQuery(profile))
            // DashboardHttp reads a non-JSON answer as {}; putting that back
            // would replace the whole config with this one key.
            if (config.isEmpty()) throw IOException("The dashboard returned no config.")
            val updated = ProfileSettings.writeValue(config, key, value) ?: return@withLock false
            val body = buildJsonObject {
                put("config", updated)
                put("profile", profile)
            }
            http.json("PUT", CONFIG_PATH, profileQuery(profile), body)
            true
        }

    /** Runs [block] in turn with every other config save (iOS `ProfileConfigWriteQueue`). */
    suspend fun <T> inWriteQueue(block: suspend () -> T): T = writeQueue.withLock { block() }

    /**
     * A fresh read of the profile's config, [change] applied, and the whole
     * thing PUT back: for a page that changes several keys at once (the Model
     * page's default model). One write at a time.
     */
    suspend fun update(profile: String, change: (JsonObject) -> JsonObject) {
        writeQueue.withLock {
            val config = http.json("GET", CONFIG_PATH, profileQuery(profile))
            if (config.isEmpty()) throw IOException("The dashboard returned no config.")
            val body = buildJsonObject {
                put("config", change(config))
                put("profile", profile)
            }
            http.json("PUT", CONFIG_PATH, profileQuery(profile), body)
        }
    }

    private fun profileQuery(profile: String): List<Pair<String, String>> =
        if (profile == DEFAULT_PROFILE) emptyList() else listOf("profile" to profile)

    private companion object {
        const val CONFIG_PATH = "/api/config"
        const val SCHEMA_PATH = "/api/config/schema"
        const val PLUGINS_HUB_PATH = "/api/dashboard/plugins/hub"
        const val PLUGIN_PROVIDERS_PATH = "/api/dashboard/plugin-providers"
        const val CONTEXT_ENGINE = "context.engine"
        const val MEMORY_PROVIDER = "memory.provider"
        const val DEFAULT_PROFILE = "default"
    }
}
