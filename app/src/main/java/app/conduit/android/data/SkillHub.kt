package app.conduit.android.data

import app.conduit.android.net.DashboardHttp
import app.conduit.android.net.DashboardHttpException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.io.IOException

/** A skill a hub source offers (iOS `HubSkill`, Hermes `_skill_meta_to_payload`). */
data class HubSkill(
    val name: String,
    val identifier: String,
    val description: String,
    val source: String,
    /** builtin, trusted or community. */
    val trustLevel: String,
    val repo: String?,
    val tags: List<String>,
) {
    /** The repository page, a web address only (`owner/name` is a GitHub repository). */
    val repoUrl: String?
        get() {
            val value = repo ?: return null
            val lower = value.lowercase()
            if ((lower.startsWith("https://") || lower.startsWith("http://")) && value.substringAfter("://").isNotBlank()) return value
            val parts = value.split('/')
            if (parts.size != 2 || parts.any { it.isEmpty() || !it.all { c -> c.isLetterOrDigit() || c in "-_." } }) return null
            return "https://github.com/$value"
        }
}

/** A source Hermes searches for skills. */
data class SkillHubSource(
    val id: String,
    val label: String,
    /** Searched on its own: false when the Hermes Index already covers it. */
    val searchable: Boolean,
    val rateLimited: Boolean,
)

/** What `/api/skills/hub/sources` says: the sources, the featured skills, and which hub skills are installed. */
data class SkillHubSnapshot(
    val sources: List<SkillHubSource> = emptyList(),
    val indexAvailable: Boolean = false,
    val featured: List<HubSkill> = emptyList(),
    /** Identifier -> installed skill's name. */
    val installed: Map<String, String> = emptyMap(),
) {
    /** The sources a search can be narrowed to, in Hermes' order. */
    val searchableSources: List<SkillHubSource> get() = sources.filter { it.searchable }

    /** A source's name as Hermes labels it. */
    fun sourceLabel(source: String): String = sources.firstOrNull { it.id == source }?.label ?: source
}

/** One search's answer. */
data class SkillHubResults(
    val results: List<HubSkill> = emptyList(),
    /** Sources that didn't answer in time. */
    val timedOut: List<String> = emptyList(),
    val installed: Map<String, String> = emptyMap(),
)

/** Hermes' install-time scan of a hub skill, without installing it. */
data class SkillHubScan(
    val verdict: String,
    val summary: String?,
    val policy: Policy,
    val policyReason: String?,
    val findings: List<Finding>,
) {
    enum class Policy { ALLOW, ASK, BLOCK }

    data class Finding(
        val id: Int,
        val severity: String,
        val category: String,
        val file: String?,
        val line: Int?,
        val description: String,
    ) {
        /** Where it was found, `file:line`. */
        val location: String? get() = file?.let { f -> line?.let { "$f:$it" } ?: f }
    }
}

/** A hub skill with a newer version at its source: one row of `GET /api/skills/hub/updates`. */
data class HubSkillUpdate(val name: String, val identifier: String, val source: String) {
    val id: String get() = identifier.ifEmpty { name }
}

/** What Hermes' background actions (`/api/actions/{name}/status`) answered. */
data class HermesActionStatus(val running: Boolean, val exitCode: Int?, val lines: List<String>) {
    val succeeded: Boolean get() = !running && exitCode == 0

    /** The last meaningful line of the log, shown when the action failed. */
    val failureReason: String?
        get() = lines.asReversed().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("===") }
}

/** Parsing of the skill hub's answers (iOS `SkillHub.swift`). */
object SkillHubParse {
    /** The longest search Hermes takes, and what a page asks for. */
    const val SEARCH_LIMIT = 50

    private fun JsonElement?.text(): String? =
        (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonElement?.flag(default: Boolean): Boolean = (this as? JsonPrimitive)?.booleanOrNull ?: default

    fun skill(value: JsonElement): HubSkill? {
        val row = value as? JsonObject ?: return null
        val identifier = row["identifier"].text() ?: row["name"].text() ?: return null
        // A registry row's name can be a stray front-matter delimiter: the
        // identifier's last part reads instead, as on Desktop.
        val name = row["name"].text()?.takeIf { n -> n.any { it.isLetterOrDigit() } }
            ?: identifier.split('/').lastOrNull { it.isNotEmpty() }
            ?: identifier
        return HubSkill(
            name = name,
            identifier = identifier,
            description = row["description"].text().orEmpty(),
            source = row["source"].text().orEmpty(),
            trustLevel = row["trust_level"].text() ?: "community",
            repo = row["repo"].text(),
            tags = (row["tags"] as? JsonArray).orEmpty().mapNotNull { it.text() },
        )
    }

    /** First of each identifier, in Hermes' order. */
    fun unique(skills: List<HubSkill>): List<HubSkill> {
        val seen = HashSet<String>()
        return skills.filter { seen.add(it.identifier) }
    }

    fun skills(array: JsonElement?): List<HubSkill> = unique((array as? JsonArray).orEmpty().mapNotNull(::skill))

    fun installed(value: JsonElement?): Map<String, String> {
        val dict = value as? JsonObject ?: return emptyMap()
        return dict.mapValues { (identifier, entry) -> (entry as? JsonObject)?.get("name").text() ?: identifier }
    }

    fun snapshot(response: JsonObject): SkillHubSnapshot = SkillHubSnapshot(
        sources = (response["sources"] as? JsonArray).orEmpty().mapNotNull { value ->
            val row = value as? JsonObject ?: return@mapNotNull null
            val id = row["id"].text() ?: return@mapNotNull null
            SkillHubSource(id, row["label"].text() ?: id, row["searchable"].flag(true), row["rate_limited"].flag(false))
        },
        indexAvailable = response["index_available"].flag(false),
        featured = skills(response["featured"]),
        installed = installed(response["installed"]),
    )

    fun results(response: JsonObject): SkillHubResults = SkillHubResults(
        results = skills(response["results"]),
        timedOut = (response["timed_out"] as? JsonArray).orEmpty().mapNotNull { it.text() },
        installed = installed(response["installed"]),
    )

    fun severityRank(severity: String): Int = when (severity) {
        "critical" -> 0
        "high" -> 1
        "medium" -> 2
        "low" -> 3
        else -> 4
    }

    fun scan(response: JsonObject): SkillHubScan {
        val findings = (response["findings"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .mapIndexed { index, row ->
                SkillHubScan.Finding(
                    id = index,
                    severity = row["severity"].text()?.lowercase() ?: "low",
                    category = row["category"].text().orEmpty(),
                    file = row["file"].text(),
                    line = (row["line"] as? JsonPrimitive)?.intOrNull,
                    description = row["description"].text().orEmpty(),
                )
            }
            .sortedWith(compareBy({ severityRank(it.severity) }, { it.id }))
        return SkillHubScan(
            verdict = response["verdict"].text().orEmpty(),
            summary = response["summary"].text(),
            policy = when (response["policy"].text()) {
                "allow" -> SkillHubScan.Policy.ALLOW
                "block" -> SkillHubScan.Policy.BLOCK
                else -> SkillHubScan.Policy.ASK
            },
            policyReason = response["policy_reason"].text(),
            findings = findings,
        )
    }

    fun updates(response: JsonObject): List<HubSkillUpdate> =
        (response["updates"] as? JsonArray).orEmpty().mapNotNull { value ->
            val row = value as? JsonObject ?: return@mapNotNull null
            val name = row["name"].text().orEmpty()
            val identifier = row["identifier"].text().orEmpty()
            if (name.isEmpty() && identifier.isEmpty()) return@mapNotNull null
            HubSkillUpdate(name.ifEmpty { identifier }, identifier, (row["source"] as? JsonPrimitive)?.contentOrNull.orEmpty())
        }

    fun actionStatus(response: JsonObject): HermesActionStatus = HermesActionStatus(
        running = response["running"].flag(false),
        exitCode = (response["exit_code"] as? JsonPrimitive)?.intOrNull,
        lines = (response["lines"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull },
    )

    /** A hub route this Hermes doesn't have: 405, or the framework's bare 404. */
    fun isMissingRoute(error: Throwable): Boolean {
        val http = error as? DashboardHttpException ?: return false
        if (http.status == 405) return true
        return http.status == 404 && http.detail.trim().equals("Not Found", ignoreCase = true)
    }
}

/** A hub action that ended without success. */
class HubActionFailed(message: String) : IOException(message)

/**
 * The skill hub's routes (iOS `CapabilitiesStore`, Skill hub section):
 * `/api/skills/hub/{sources,search,scan,preview,install,uninstall,update,updates}`
 * and `/api/actions/{name}/status` for the installs Hermes runs in the background.
 */
class SkillHubApi(
    private val http: DashboardHttp,
    /** Time between status polls; tests pass zero. */
    private val pollMillis: Long = 1_200,
    private val actionLimitMillis: Long = 900_000,
) {
    private fun profileQuery(profile: String): List<Pair<String, String>> =
        if (profile == "default") emptyList() else listOf("profile" to profile)

    private fun scopedBody(profile: String, vararg fields: Pair<String, String>): JsonObject = buildJsonObject {
        fields.forEach { (k, v) -> put(k, v) }
        put("profile", profile)
    }

    suspend fun sources(profile: String): SkillHubSnapshot =
        SkillHubParse.snapshot(http.json("GET", "/api/skills/hub/sources", profileQuery(profile)))

    suspend fun search(profile: String, query: String, source: String? = null): SkillHubResults {
        val q = listOf("q" to query, "limit" to SkillHubParse.SEARCH_LIMIT.toString()) +
            listOfNotNull(source?.let { "source" to it }) + profileQuery(profile)
        return SkillHubParse.results(http.json("GET", "/api/skills/hub/search", q))
    }

    suspend fun scan(profile: String, identifier: String): SkillHubScan =
        SkillHubParse.scan(http.json("GET", "/api/skills/hub/scan", listOf("identifier" to identifier) + profileQuery(profile)))

    /** A hub skill's SKILL.md. */
    suspend fun preview(profile: String, identifier: String): String {
        val answer = http.json("GET", "/api/skills/hub/preview", listOf("identifier" to identifier) + profileQuery(profile))
        return (answer["skill_md"] as? JsonPrimitive)?.contentOrNull.orEmpty()
    }

    /** Installs a skill by its identifier and waits for Hermes' background action; throws [HubActionFailed] when it fails. */
    suspend fun install(profile: String, identifier: String) {
        val started = http.json("POST", "/api/skills/hub/install", profileQuery(profile), scopedBody(profile, "identifier" to identifier))
        val action = (started["name"] as? JsonPrimitive)?.contentOrNull
            ?: throw HubActionFailed(tr("Hermes didn't start the install."))
        val status = waitForAction(action)
        if (!status.succeeded) throw HubActionFailed(status.failureReason ?: tr("The install didn't finish."))
    }

    /** Removes a skill installed from the hub and waits for it. */
    suspend fun uninstall(profile: String, name: String) {
        val started = http.json("POST", "/api/skills/hub/uninstall", profileQuery(profile), scopedBody(profile, "name" to name))
        val action = (started["name"] as? JsonPrimitive)?.contentOrNull
            ?: throw HubActionFailed(tr("Hermes didn't start removing it."))
        val status = waitForAction(action)
        if (!status.succeeded) throw HubActionFailed(status.failureReason ?: tr("Removing it didn't finish."))
    }

    /** Updates every skill installed from the hub (`hermes skills update`) and waits for it. */
    suspend fun updateAll(profile: String) {
        val started = http.json("POST", "/api/skills/hub/update", profileQuery(profile), scopedBody(profile))
        // `skills-update` is the fixed action name Hermes' update route spawns.
        val action = (started["name"] as? JsonPrimitive)?.contentOrNull ?: "skills-update"
        val status = waitForAction(action)
        if (!status.succeeded) throw HubActionFailed(status.failureReason ?: tr("The update didn't finish."))
    }

    /** Which hub skills have a newer version at their source (`hermes skills check`, can take a minute). */
    suspend fun checkUpdates(profile: String): List<HubSkillUpdate> =
        SkillHubParse.updates(http.json("GET", "/api/skills/hub/updates", profileQuery(profile)))

    /** Waits for a background action Hermes started; throws [HubActionFailed] with its last log line when it fails. */
    suspend fun waitFor(action: String, fallbackReason: String) {
        val status = waitForAction(action)
        if (!status.succeeded) throw HubActionFailed(status.failureReason ?: fallbackReason)
    }

    private suspend fun waitForAction(name: String): HermesActionStatus {
        var waited = 0L
        var failures = 0
        while (true) {
            delay(pollMillis)
            waited += pollMillis
            try {
                val status = SkillHubParse.actionStatus(
                    http.json("GET", "/api/actions/${name}/status", listOf("lines" to "200")),
                )
                failures = 0
                if (!status.running) return status
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                failures += 1
                if (failures >= 4) throw e
            }
            if (waited > actionLimitMillis) throw HubActionFailed(tr("Hermes took too long to finish."))
        }
    }
}
