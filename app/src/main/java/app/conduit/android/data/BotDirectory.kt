package app.conduit.android.data

import app.conduit.android.push.DashboardRequest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.io.IOException

/**
 * The bot directory (iOS `BotDirectory.swift`, plugin 0.219+): which of the user's bots has,
 * maintains or can get a resource, so a bot asks the right teammate. Metadata only; the
 * bots keep it with `work_directory`, these routes are the user's, who sees each bot's
 * Holds and may widen who finds them.
 */
enum class BotDirectoryLevel(val wire: String) {
    Private("private"), Selected("selected"), MyBots("my_bots");

    val title: String
        get() = when (this) {
            Private -> tr("Private")
            Selected -> tr("Selected bots")
            MyBots -> tr("My bots")
        }

    val caption: String
        get() = when (this) {
            Private -> tr("Only the bot that registered it, and you.")
            Selected -> tr("The bots you pick.")
            MyBots -> tr("All your bots on this Hermes.")
        }

    companion object {
        fun fromWire(value: String?): BotDirectoryLevel? = entries.firstOrNull { it.wire == value }
    }
}

/** An entry's own setting: its category's, or a level of its own. */
data class BotDirectoryVisibility(val level: Level, val bots: List<String> = emptyList()) {
    enum class Level(val wire: String) {
        Category("category"), Private("private"), Selected("selected"), MyBots("my_bots");

        companion object {
            fun fromWire(value: String?): Level? = entries.firstOrNull { it.wire == value }
        }
    }
}

object BotDirectoryCategories {
    fun title(category: String): String = when (category) {
        "documents" -> tr("Documents")
        "identity" -> tr("Identity documents")
        "health" -> tr("Health")
        "finance" -> tr("Finance")
        "access" -> tr("Accounts and access")
        "inventories" -> tr("Inventories")
        "knowledge" -> tr("Knowledge")
        "duties" -> tr("Duties")
        else -> category
    }
}

/** A bot the directory knows, by profile and the name it shows. */
data class BotDirectoryBot(val profile: String, val name: String) {
    companion object {
        fun parse(row: JsonElement): BotDirectoryBot? {
            val obj = row as? JsonObject ?: return null
            val profile = obj.str("profile")?.takeIf { it.isNotEmpty() } ?: return null
            return BotDirectoryBot(profile, obj.str("name")?.takeIf { it.isNotEmpty() } ?: profile)
        }
    }
}

/** One entry of a bot's Holds list. */
data class BotHold(
    val id: String,
    val title: String,
    val summary: String,
    val relation: Relation,
    val category: String,
    val sensitive: Boolean,
    val via: String,
    /** Where it stands now, its own setting or its category's: who finds it. */
    val level: BotDirectoryLevel,
    val levelBots: List<String>,
    /** The entry's own setting, as the user or its bot left it. */
    val own: BotDirectoryVisibility,
    val standing: Standing,
    /** The daily existence check of a local file; null when it has none. */
    val fileCheck: FileCheck?,
    val found: Int,
    val asked: Int,
) {
    enum class Relation(val wire: String) {
        Has("has"), Maintains("maintains"), CanGet("can_get");

        val title: String
            get() = when (this) {
                Has -> tr("Has it")
                Maintains -> tr("Keeps it up to date")
                CanGet -> tr("Can get it")
            }
    }

    sealed interface Standing {
        data class Confirmed(val atSeconds: Long) : Standing
        data class NeedsConfirmation(val sinceSeconds: Long) : Standing
        data object NoLongerHeld : Standing
        data class Moved(val to: String?) : Standing
    }

    data class FileCheck(val present: Boolean, val atSeconds: Long)

    companion object {
        fun parse(row: JsonElement): BotHold? {
            val obj = row as? JsonObject ?: return null
            val id = obj.str("id")?.takeIf { it.isNotEmpty() } ?: return null
            val title = obj.str("title") ?: return null
            val category = obj.str("category") ?: return null
            val visibility = obj["visibility"] as? JsonObject ?: return null
            val levelBots = visibility.strings("bots")
            val ownLevel = BotDirectoryVisibility.Level.fromWire(visibility.str("own")) ?: BotDirectoryVisibility.Level.Category
            val confirmed = obj.seconds("confirmed_at") ?: 0L
            val standing = when (obj.str("flag")) {
                "no_longer_held" -> Standing.NoLongerHeld
                "moved" -> Standing.Moved(obj.str("flag_detail")?.takeIf { it.isNotEmpty() })
                else -> if (obj.bool("needs_confirmation") == true) Standing.NeedsConfirmation(confirmed) else Standing.Confirmed(confirmed)
            }
            return BotHold(
                id = id,
                title = title,
                summary = obj.str("summary") ?: "",
                relation = Relation.entries.firstOrNull { it.wire == obj.str("relation") } ?: Relation.Has,
                category = category,
                sensitive = obj.bool("sensitive") ?: false,
                via = obj.str("via") ?: "",
                level = BotDirectoryLevel.fromWire(visibility.str("level")) ?: BotDirectoryLevel.Private,
                levelBots = levelBots,
                // An entry following a Selected category has no bots of its own.
                own = BotDirectoryVisibility(ownLevel, if (ownLevel == BotDirectoryVisibility.Level.Selected) levelBots else emptyList()),
                standing = standing,
                fileCheck = obj.seconds("checked_at")?.let { FileCheck(obj.bool("check_ok") ?: false, it) },
                found = (obj["found"] as? JsonPrimitive)?.intOrNull ?: 0,
                asked = (obj["asked"] as? JsonPrimitive)?.intOrNull ?: 0,
            )
        }

        /** Who finds it now, naming the bots of a Selected bots setting. */
        fun foundBy(hold: BotHold, bots: List<BotDirectoryBot>): String {
            if (hold.level != BotDirectoryLevel.Selected || hold.levelBots.isEmpty()) return hold.level.title
            return hold.levelBots.joinToString(", ") { profile -> bots.firstOrNull { it.profile == profile }?.name ?: profile }
        }
    }
}

/** A bot's Holds: its entries, its limit and the bots a setting can pick. */
data class BotHolds(val entries: List<BotHold>, val limit: Int, val bots: List<BotDirectoryBot>) {
    fun without(id: String) = copy(entries = entries.filter { it.id != id })
    fun replacing(saved: BotHold) = copy(entries = entries.map { if (it.id == saved.id) saved else it })

    companion object {
        fun parse(response: JsonObject): BotHolds {
            if (response.bool("ok") != true) throw BotDirectoryMalformed()
            val rows = response["entries"] as? JsonArray ?: throw BotDirectoryMalformed()
            return BotHolds(
                entries = rows.mapNotNull { BotHold.parse(it) },
                limit = (response["limit"] as? JsonPrimitive)?.intOrNull ?: 60,
                bots = (response["bots"] as? JsonArray).orEmpty().mapNotNull { BotDirectoryBot.parse(it) },
            )
        }
    }
}

/** One category's row of the policy table. */
data class BotDirectoryCategory(
    val category: String,
    val sensitive: Boolean,
    val level: BotDirectoryLevel,
    val defaultLevel: BotDirectoryLevel,
    val bots: List<String>,
) {
    companion object {
        fun parse(row: JsonElement): BotDirectoryCategory? {
            val obj = row as? JsonObject ?: return null
            val category = obj.str("category")?.takeIf { it.isNotEmpty() } ?: return null
            val level = BotDirectoryLevel.fromWire(obj.str("level")) ?: return null
            val sensitive = obj.bool("sensitive") ?: false
            return BotDirectoryCategory(
                category = category,
                sensitive = sensitive,
                level = level,
                defaultLevel = BotDirectoryLevel.fromWire(obj.str("default"))
                    ?: if (sensitive) BotDirectoryLevel.Private else BotDirectoryLevel.MyBots,
                bots = if (level == BotDirectoryLevel.Selected) obj.strings("bots") else emptyList(),
            )
        }
    }
}

/** The category policy table, with the bots a Selected bots row can pick. */
data class BotDirectoryPolicy(val categories: List<BotDirectoryCategory>, val bots: List<BotDirectoryBot>) {
    /** [saved] in place of the row it changed. */
    fun replacing(saved: BotDirectoryCategory) = copy(categories = categories.map { if (it.category == saved.category) saved else it })

    companion object {
        fun parse(response: JsonObject): BotDirectoryPolicy {
            if (response.bool("ok") != true) throw BotDirectoryMalformed()
            val rows = response["categories"] as? JsonArray ?: throw BotDirectoryMalformed()
            return BotDirectoryPolicy(
                categories = rows.mapNotNull { BotDirectoryCategory.parse(it) },
                bots = (response["bots"] as? JsonArray).orEmpty().mapNotNull { BotDirectoryBot.parse(it) },
            )
        }
    }
}

class BotDirectoryMalformed : IOException(tr("Hermes answered in a way this version of Conduit doesn't understand. Update Conduit and try again."))

/** The directory routes (iOS `BotDirectoryClient`), each for one profile. */
class BotDirectoryApi(private val request: DashboardRequest) {

    suspend fun holds(profile: String): BotHolds = BotHolds.parse(request.request("GET", HOLDS_PATH, profile, emptyList(), null))

    /** Removes one of [profile]'s entries; other bots stop finding it. */
    suspend fun remove(id: String, profile: String) {
        val answer = request.request("POST", "$HOLDS_PATH/remove", profile, emptyList(), buildJsonObject { put("id", id) })
        if (answer.bool("ok") != true) throw BotDirectoryMalformed()
    }

    /** Sets who may find one of [profile]'s entries, as the user: any level, widening included. */
    suspend fun setVisibility(id: String, visibility: BotDirectoryVisibility, profile: String): BotHold {
        val body = buildJsonObject {
            put("id", id)
            put("visibility", visibility.level.wire)
            put("bots", buildJsonArray { visibility.bots.forEach { add(JsonPrimitive(it)) } })
        }
        val answer = request.request("POST", "$HOLDS_PATH/visibility", profile, emptyList(), body)
        if (answer.bool("ok") != true) throw BotDirectoryMalformed()
        return BotHold.parse(answer["entry"] ?: throw BotDirectoryMalformed()) ?: throw BotDirectoryMalformed()
    }

    /** Each category's setting, one host-wide table. */
    suspend fun policy(profile: String): BotDirectoryPolicy =
        BotDirectoryPolicy.parse(request.request("GET", POLICY_PATH, profile, emptyList(), null))

    /** Sets who may find a category's entries; answers with its new row. */
    suspend fun setPolicy(category: String, level: BotDirectoryLevel, bots: List<String>, profile: String): BotDirectoryCategory {
        val body = buildJsonObject {
            put("category", category)
            put("level", level.wire)
            put("bots", buildJsonArray { if (level == BotDirectoryLevel.Selected) bots.forEach { add(JsonPrimitive(it)) } })
        }
        val answer = request.request("POST", POLICY_PATH, profile, emptyList(), body)
        if (answer.bool("ok") != true) throw BotDirectoryMalformed()
        return BotDirectoryCategory.parse(answer["category"] ?: throw BotDirectoryMalformed()) ?: throw BotDirectoryMalformed()
    }

    companion object {
        const val HOLDS_PATH = "/api/plugins/conduit_push/directory/holds"
        const val POLICY_PATH = "/api/plugins/conduit_push/directory/policy"
    }
}

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
private fun JsonObject.strings(key: String): List<String> =
    (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull }
private fun JsonObject.seconds(key: String): Long? = (this[key] as? JsonPrimitive)?.doubleOrNull?.takeIf { it > 0 }?.toLong()
