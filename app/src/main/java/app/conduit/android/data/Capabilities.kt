package app.conduit.android.data

import app.conduit.android.net.DashboardHttp
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.io.IOException

/** One installed skill (iOS `CapabilitySkill`, `GET /api/skills`). */
data class CapabilitySkill(
    val name: String,
    val description: String?,
    val category: String?,
    val enabled: Boolean,
    /** "agent" (learned), "hub", "bundled" or null. */
    val provenance: String?,
    val usage: Int?,
    val locked: Boolean?,
)

/** One toolset (iOS `CapabilityToolset`, `GET /api/tools/toolsets`). */
data class CapabilityToolset(
    val name: String,
    val description: String?,
    val enabled: Boolean,
    val configured: Boolean?,
    val label: String?,
    val tools: List<String>?,
)

/**
 * Settings > Skills & tools' lists and switches, ported from iOS
 * `CapabilitiesStore` / `AppState+Capabilities.swift`
 * (`decodeCapabilitySkill`, `decodeCapabilityToolset`, `CapabilitySkillOrdering`,
 * `CapabilityToolsetOrdering`).
 */
object CapabilitiesParse {

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun rows(root: JsonObject, vararg keys: String): List<JsonObject> {
        val array = (root["_array"] as? JsonArray) ?: keys.firstNotNullOfOrNull { root[it] as? JsonArray }
        return array.orEmpty().mapNotNull { it as? JsonObject }
    }

    fun skills(root: JsonObject): List<CapabilitySkill> = rows(root, "skills").mapNotNull { row ->
        val name = row.string("name") ?: return@mapNotNull null
        CapabilitySkill(
            name = name,
            description = row.string("description"),
            category = row.string("category"),
            enabled = (row["enabled"] as? JsonPrimitive)?.booleanOrNull ?: false,
            provenance = row.string("provenance"),
            usage = (row["usage"] as? JsonPrimitive)?.intOrNull,
            locked = (row["locked"] as? JsonPrimitive)?.booleanOrNull,
        )
    }

    fun toolsets(root: JsonObject): List<CapabilityToolset> = rows(root, "toolsets").mapNotNull { row ->
        val name = row.string("name") ?: return@mapNotNull null
        CapabilityToolset(
            name = name,
            description = row.string("description"),
            enabled = (row["enabled"] as? JsonPrimitive)?.booleanOrNull ?: false,
            configured = (row["configured"] as? JsonPrimitive)?.booleanOrNull,
            label = row.string("label"),
            tools = (row["tools"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull },
        )
    }.sortedBy { label(it).lowercase() }

    /** Toolsets Hermes Desktop leaves off its Tools tab: platform plumbing. */
    val hiddenToolsets = setOf("discord", "discord_admin", "yuanbao", "context_engine", "moa")

    fun isVisible(toolset: CapabilityToolset): Boolean = toolset.name !in hiddenToolsets

    /** The label without a leading emoji, or the name when Hermes sends none (iOS `CapabilityToolsetOrdering.label`). */
    fun label(toolset: CapabilityToolset): String {
        val raw = toolset.label?.trim().orEmpty()
        if (raw.isEmpty()) {
            return toolset.name.replace('_', ' ').split(' ').joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
        }
        return strippedLabel(raw) ?: raw
    }

    /** A title without its leading emoji or symbols and spaces; null when nothing else is left. */
    fun strippedLabel(label: String?): String? {
        val raw = label?.trim().orEmpty()
        val stripped = raw.dropWhile { ch ->
            ch.isWhitespace() || ch == '‍' || ch == '️' || Character.isSurrogate(ch) ||
                Character.getType(ch) == Character.OTHER_SYMBOL.toInt()
        }
        return stripped.ifEmpty { null }
    }

    /** The most used first (or least, flipped), then by name. */
    fun sorted(skills: List<CapabilitySkill>, mostUsedFirst: Boolean): List<CapabilitySkill> =
        skills.sortedWith { a, b ->
            val ua = a.usage ?: 0
            val ub = b.usage ?: 0
            if (ua != ub) {
                if (mostUsedFirst) ub.compareTo(ua) else ua.compareTo(ub)
            } else {
                a.name.compareTo(b.name, ignoreCase = true)
            }
        }

    fun matches(skill: CapabilitySkill, query: String): Boolean {
        if (query.isEmpty()) return true
        return skill.name.contains(query, ignoreCase = true) ||
            skill.description?.contains(query, ignoreCase = true) == true ||
            skill.category?.contains(query, ignoreCase = true) == true
    }

    fun matches(toolset: CapabilityToolset, query: String): Boolean {
        if (query.isEmpty()) return true
        return toolset.name.contains(query, ignoreCase = true) ||
            label(toolset).contains(query, ignoreCase = true) ||
            toolset.description?.contains(query, ignoreCase = true) == true ||
            toolset.tools.orEmpty().any { it.contains(query, ignoreCase = true) }
    }

    private val acronyms = setOf("ai", "api", "cli", "llm", "mcp", "ml", "seo", "sql", "ui", "ux")

    /** A category as shown: "software-development" reads "Software Development"; blank is General. */
    fun prettyCategory(category: String?): String {
        val raw = category?.trim().orEmpty()
        val words = (raw.ifEmpty { "general" }).replace('_', ' ').replace('-', ' ').split(' ').filter { it.isNotEmpty() }
        return words.joinToString(" ") { word ->
            if (word.lowercase() in acronyms) word.uppercase() else word.replaceFirstChar { it.uppercase() }
        }
    }

    /** The categories the skills fall in, by their shown name. */
    fun categories(skills: List<CapabilitySkill>): List<String> =
        skills.map { it.category.orEmpty() }.distinct().sortedWith { a, b ->
            val c = prettyCategory(a).compareTo(prettyCategory(b), ignoreCase = true)
            if (c != 0) c else a.compareTo(b)
        }
}

/** The skill and toolset routes of the dashboard (iOS `AppState+Capabilities.swift`). */
class CapabilitiesApi(private val http: DashboardHttp) {

    suspend fun skills(profile: String): List<CapabilitySkill> =
        CapabilitiesParse.skills(http.json("GET", "/api/skills", profileQuery(profile)))

    suspend fun toolsets(profile: String): List<CapabilityToolset> =
        CapabilitiesParse.toolsets(http.json("GET", "/api/tools/toolsets", profileQuery(profile)))

    /** `PUT /api/skills/toggle {name, enabled, profile}`; Hermes rewrites the profile config for it. */
    suspend fun setSkillEnabled(profile: String, name: String, enabled: Boolean) {
        http.json("PUT", "/api/skills/toggle", emptyList(), buildJsonObject {
            put("name", name)
            put("enabled", enabled)
            put("profile", profile)
        })
    }

    /** `PUT /api/skills/lock {name, locked, profile}` (`hermes curator lock`). */
    suspend fun setSkillLocked(profile: String, name: String, locked: Boolean) {
        http.json("PUT", "/api/skills/lock", emptyList(), buildJsonObject {
            put("name", name)
            put("locked", locked)
            put("profile", profile)
        })
    }

    /** `PUT /api/tools/toolsets/{name} {enabled, profile}`. */
    suspend fun setToolsetEnabled(profile: String, name: String, enabled: Boolean) {
        // DashboardHttp encodes the path itself: a toolset name goes in as it is.
        if (name.isEmpty() || name == "." || name == ".." || '/' in name) {
            throw IOException("Could not build a safe Hermes request (invalid toolset name).")
        }
        http.json("PUT", "/api/tools/toolsets/$name", emptyList(), buildJsonObject {
            put("enabled", enabled)
            put("profile", profile)
        })
    }

    private fun profileQuery(profile: String): List<Pair<String, String>> =
        if (profile == "default") emptyList() else listOf("profile" to profile)
}
