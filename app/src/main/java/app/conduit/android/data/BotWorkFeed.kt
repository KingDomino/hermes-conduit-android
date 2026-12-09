package app.conduit.android.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * One bot's work as the notifier plugin lists it (`GET /workstreams?profile=…`,
 * iOS `BotWorkstreamsClient.list` and `BotWorkSnapshot.init(response:)`),
 * reduced to what a portrait's status pill reads.
 */
object BotWorkFeed {
    const val PATH = "/api/plugins/conduit_push/workstreams"

    /** Null unless the answer is the plugin's list (`ok` and a `work` array), as iOS throws `malformed`. */
    fun snapshot(response: JsonObject): BotWorkSnapshot? {
        if ((response["ok"] as? JsonPrimitive)?.booleanOrNull != true) return null
        val rows = response["work"] as? JsonArray ?: return null
        val policy = (response["policy"] as? JsonPrimitive)?.contentOrNull ?: "off"
        val counts = response["counts"] as? JsonObject
        fun count(obj: JsonObject?, key: String) = ((obj?.get(key) as? JsonPrimitive)?.intOrNull ?: 0)
        val questions = maxOf(0, count(counts, "questions"))
        return BotWorkSnapshot(
            isOn = policy != "off",
            needsYouCount = count(counts, "needs_you") + questions,
            workingCount = count(counts, "working"),
            botChatAgentCount = maxOf(0, (response["bot_chat_agents"] as? JsonPrimitive)?.intOrNull ?: 0),
            items = rows.mapNotNull { item(it as? JsonObject) },
            workstreamSessionIds = workstreamSessions(rows, response),
        )
    }

    /** The chats of the bot's own workstreams (not a call's job), plus the plugin's `workstream_sessions`. */
    private fun workstreamSessions(rows: JsonArray, response: JsonObject): Set<String> {
        val own = rows.mapNotNull { row ->
            val o = row as? JsonObject ?: return@mapNotNull null
            fun text(key: String) = (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim().orEmpty()
            text("session_id").takeIf { text("kind") == "workstream" && text("from_call").isEmpty() && it.isNotEmpty() }
        }
        val known = (response["workstream_sessions"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull }.filter { it.isNotEmpty() }
        return (own + known).toSet()
    }

    private fun item(row: JsonObject?): BotWorkItem? {
        row ?: return null
        fun text(key: String) = (row[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull.orEmpty()
        if (text("ref").isEmpty()) return null
        val kind = when (text("kind")) {
            "workstream" -> BotWorkItem.Kind.Other
            "ask_out" -> BotWorkItem.Kind.AskOut
            "ask_in" -> BotWorkItem.Kind.AskIn
            else -> return null
        }
        return BotWorkItem(
            kind = kind,
            isClosed = (row["closed"] as? JsonPrimitive)?.booleanOrNull ?: false,
            status = text("status"),
            otherBot = text("bot"),
        )
    }
}
