package app.conduit.android.proto

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/**
 * One chat's tokens and cost (issue 2699), read from the notifier plugin's
 * `GET /sessions/usage` and shown in the Context sheet's Usage card. Copied
 * from iOS `SessionUsage` and `SessionUsageReadout`
 * (`Conduit/Models/SessionUsage.swift:14-109`); the numbers are Hermes'.
 */
data class SessionUsage(
    val input: Int = 0,
    val output: Int = 0,
    val cacheRead: Int = 0,
    val reasoning: Int = 0,
    val apiCalls: Int = 0,
    val toolCalls: Int = 0,
    val compressions: Int = 0,
    val subagentRuns: Int = 0,
    val model: String = "",
    val startedAt: Double? = null,
    /** Nil when no call was priced (`CostStatus.Unknown`). */
    val costUSD: Double? = null,
    val costStatus: CostStatus = CostStatus.Unknown,
) {
    /** How Hermes priced the chat, from each row's `cost_status`. */
    enum class CostStatus(val wire: String) {
        /** What the provider billed. */
        Actual("actual"),

        /** Hermes' estimate from its pricing table. */
        Estimated("estimated"),

        /** A plan that doesn't bill per token. */
        Included("included"),

        /** Some calls were priced and some weren't: the cost is a floor. */
        Partial("partial"),

        /** No call was priced. Never shown as $0. */
        Unknown("unknown"),
        ;

        companion object {
            fun from(value: String?): CostStatus =
                entries.firstOrNull { it.wire == value?.trim()?.lowercase() } ?: Unknown
        }
    }
}

/** What a read of one chat's usage came to (iOS `SessionUsageReadout`). */
sealed interface SessionUsageReadout {
    data class Loaded(val usage: SessionUsage) : SessionUsageReadout

    /** Hermes has no row for the chat yet: nothing has run in it. */
    data object NothingYet : SessionUsageReadout

    /** The host's plugin predates the route. */
    data object NeedsPluginUpdate : SessionUsageReadout

    /** Why it can't be read, in words the user can act on. */
    data class Unavailable(val reason: String) : SessionUsageReadout

    data object Failed : SessionUsageReadout
}

/** The plugin route one chat's usage is read from (iOS `SessionUsage.path`). */
object SessionUsageParse {
    /** The notifier's answer for a chat with no row (`session_usage.py`). */
    const val MISSING_SESSION_DETAIL = "Session not found"

    fun sessionUsage(answer: JsonElement): SessionUsage {
        val obj = answer as? JsonObject ?: return SessionUsage()
        val costStatus = SessionUsage.CostStatus.from(stringOf(obj["cost_status"]))
        val cost = obj.doubleOrNull("cost_usd")?.takeIf { costStatus != SessionUsage.CostStatus.Unknown }
        return SessionUsage(
            input = intOf(obj, "input_tokens"),
            output = intOf(obj, "output_tokens"),
            cacheRead = intOf(obj, "cache_read_tokens"),
            reasoning = intOf(obj, "reasoning_tokens"),
            apiCalls = intOf(obj, "api_call_count"),
            toolCalls = intOf(obj, "tool_call_count"),
            compressions = intOf(obj, "compressions"),
            subagentRuns = intOf(obj, "subagent_runs"),
            model = stringOf(obj["model"]).orEmpty(),
            startedAt = obj.doubleOrNull("started_at")?.takeIf { it.isFinite() && it > 0 },
            costUSD = cost,
            costStatus = costStatus,
        )
    }

    private fun intOf(obj: JsonObject, key: String): Int =
        (obj[key] as? JsonPrimitive)?.intOrNull
            ?: (obj[key] as? JsonPrimitive)?.doubleOrNull?.toInt()
            ?: 0

    private fun JsonObject.doubleOrNull(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull

    private fun stringOf(el: JsonElement?): String? = (el as? JsonPrimitive)?.contentOrNull
}
