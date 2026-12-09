package app.conduit.android.proto

import app.conduit.android.data.trf
import app.conduit.android.data.tr
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Plan 2 task 2.7 slice A: the context window, the prompt cache's deadline
 * and a manual compression's answer. Parsed from the gateway as iOS does in
 * `PromptCache.swift:20-92` and `HermesClient.swift:6035-6105`.
 */

/** A usage tick's context window: how full it is (iOS `ContextReading`). */
data class ContextReading(val percent: Double, val used: Int, val max: Int) {
    /**
     * One stable 0–100 reading. Hermes sends `context_percent` both as a
     * 0…1 fraction and a 0…100 percentage; the token totals are
     * unambiguous, so they win (iOS `normalizedContextPercent`,
     * AppState+Reconciliation.swift:4219).
     */
    val normalizedPercent: Double
        get() = when {
            used > 0 && max > 0 -> clampPercent(used.toDouble() / max * 100)
            percent > 0 -> clampPercent(if (percent <= 1.0) percent * 100 else percent)
            else -> 0.0
        }

    private fun clampPercent(value: Double): Double = value.coerceIn(0.0, 100.0)
}

/**
 * What a frame says about the prompt cache's deadline: a new one, unknown
 * now, or nothing (iOS `PromptCacheReading`, PromptCache.swift:27-61).
 * Hermes sends the deadline only while the window is known, so a complete
 * usage view (one with `calls`, as every builder sends) without it means the
 * window is unknown now; a partial frame changes nothing.
 */
sealed interface PromptCacheReading {
    data class Until(val at: Double) : PromptCacheReading
    data object Unknown : PromptCacheReading
    data object Unchanged : PromptCacheReading

    /** The chat's deadline after this reading: nil while unknown. */
    fun applied(previous: Double?): Double? = when (this) {
        is Until -> at
        Unknown -> null
        Unchanged -> previous
    }

    companion object {
        /** Reads a `session.usage` payload, or a snapshot's (`promptCache`, `usage`). */
        fun fromFrame(frame: JsonObject?): PromptCacheReading {
            val direct = doubleOf(frame?.get("prompt_cache_warm_until"))
            if (direct != null && direct.isFinite()) return Until(maxOf(0.0, direct))
            val usage = frame?.get("usage") as? JsonObject ?: return Unchanged
            val at = doubleOf(usage["cache_warm_until"])
            if (at != null && at.isFinite()) return Until(maxOf(0.0, at))
            return if (usage.containsKey("calls")) Unknown else Unchanged
        }

        private fun doubleOf(el: JsonElement?): Double? = when (el) {
            is JsonPrimitive -> el.doubleOrNull
            else -> null
        }
    }
}

/** One usage tick's reading; null from [ContextParse.usageTick] when it says nothing. */
data class ContextUsageTick(
    val context: ContextReading?,
    val promptCache: PromptCacheReading,
)

/** One category in `session.context_breakdown` (iOS `ContextBreakdown`, HermesClient.swift:6035). */
data class ContextCategory(
    val id: String,
    val label: String,
    val tokens: Int,
    val color: String,
)

/** `session.context_breakdown` (plan2.md §8). */
data class ContextBreakdown(
    val categories: List<ContextCategory>,
    val contextMax: Int,
    val contextPercent: Double,
    val contextUsed: Int,
    val estimatedTotal: Int,
    val model: String?,
) {
    /** The window's fill, preferring the measured tokens (iOS `resolvedUsed`). */
    val resolvedUsed: Int
        get() = when {
            contextUsed > 0 -> contextUsed
            estimatedTotal > 0 -> estimatedTotal
            else -> categories.sumOf { it.tokens }
        }

    /** A 0–100 fill, as the composer's ring shows it (iOS `resolvedPercent`). */
    val resolvedPercent: Double
        get() = when {
            contextPercent > 0 -> normalizedPercent(contextPercent)
            contextMax > 0 && resolvedUsed > 0 -> (resolvedUsed.toDouble() / contextMax * 100).coerceIn(0.0, 100.0)
            else -> 0.0
        }

    private fun normalizedPercent(value: Double): Double {
        val percent = if (value in 0.0..1.0) value * 100 else value
        return percent.coerceIn(0.0, 100.0)
    }
}

/**
 * What `session.compress` answered (iOS `SessionCompressResult`,
 * `HermesClient.swift:679-760`; fixture `session_compress.json`). `status` is
 * "compressed", "aborted" or "pending"; a concurrent compression answers
 * `lock_held` with a message and no status.
 */
data class SessionCompress(
    val status: String? = null,
    val removed: Int = 0,
    val beforeMessages: Int = 0,
    val afterMessages: Int = 0,
    val beforeTokens: Int? = null,
    val afterTokens: Int? = null,
    val summaryNoop: Boolean = false,
    val headline: String? = null,
    /** The summary's "tokens before → after" line (`summary.token_line`). */
    val tokenLine: String? = null,
    /** The summary's own note, when it has one (`summary.note`). */
    val note: String? = null,
    val aborted: Boolean = false,
    /** What a legacy `slash.exec` route printed, or the host's own feedback. */
    val hostOutput: String? = null,
    val lockHeld: Boolean = false,
    val message: String? = null,
    /** The post-compress history, when the answer carries it (adopted by the chat). */
    val messages: List<ChatMessage> = emptyList(),
) {
    val isPending: Boolean get() = status == "pending"

    val isAborted: Boolean get() = aborted || status == "aborted"

    /**
     * The chat record a finished compression leaves behind
     * (`AppState+Compression.swift:508-545`): summary lines on success, a
     * warning when it aborted, the host's own words, then Hermes' count.
     */
    val record: String?
        get() {
            if (lockHeld) return message ?: tr("Compression is already in progress.")
            if (isPending) {
                return message
                    ?: tr("Compression continues in the background; the transcript will refresh when it finishes.")
            }
            if (isAborted) {
                val detail = listOfNotNull(headline, note, message)
                    .firstOrNull { it.isNotBlank() }
                    ?: "Context compression was aborted; the transcript is unchanged."
                return "⚠️ $detail"
            }
            val summary = listOfNotNull(headline, tokenLine, note).filter { it.isNotBlank() }
            if (summary.isNotEmpty()) return summary.joinToString("\n\n")
            if (!hostOutput.isNullOrBlank()) return hostOutput
            return if (removed > 0) trf("Compressed %s messages.", removed) else tr("Nothing to compress.")
        }
}

/** Parsers for the context surface, kept out of [Parse] (plan 2, task 2.7). */
object ContextParse {

    /**
     * `session.usage` (`StreamEventParser.swift:228-247`): the context fields
     * sit under `usage` and are all absent while the window is unknown. The
     * prompt cache's deadline may sit on the frame or in `usage`.
     */
    fun usageTick(payload: JsonObject): ContextUsageTick? {
        val promptCache = PromptCacheReading.fromFrame(payload)
        val context = contextFromUsage(payload["usage"] as? JsonObject)
        return if (context != null || promptCache != PromptCacheReading.Unchanged) {
            ContextUsageTick(context = context, promptCache = promptCache)
        } else {
            null
        }
    }

    /** `context.update` / `session.context` (`StreamEventParser.swift:219-225`). */
    fun contextUpdate(payload: JsonObject): ContextReading = ContextReading(
        percent = doubleOf(payload["context_percent"]) ?: 0.0,
        used = intOf(payload["context_used"]) ?: 0,
        max = intOf(payload["context_max"]) ?: 0,
    )

    /**
     * A `session.info` or resume snapshot's window: its top-level
     * `context_*`, else the same fields under `usage` (iOS
     * `SessionRuntimeSnapshot`, HermesClient.swift:621-690).
     */
    fun snapshotContext(snapshot: JsonObject): ContextReading? {
        if (snapshot.containsKey("context_max")) {
            val max = intOf(snapshot["context_max"]) ?: 0
            if (max > 0) {
                val used = intOf(snapshot["context_used"]) ?: 0
                return ContextReading(
                    percent = doubleOf(snapshot["context_percent"])
                        ?: (used.toDouble() / max * 100),
                    used = used,
                    max = max,
                )
            }
        }
        return contextFromUsage(snapshot["usage"] as? JsonObject)
    }

    /** A snapshot's prompt cache deadline (`info.usage.cache_warm_until`), applied to nothing. */
    fun snapshotPromptCache(snapshot: JsonObject): Double? =
        PromptCacheReading.fromFrame(snapshot).applied(null)

    /** `session.context_breakdown`'s answer, or null when it isn't an object. */
    fun breakdown(result: JsonElement): ContextBreakdown? {
        val obj = result as? JsonObject ?: return null
        val categories = (obj["categories"] as? JsonArray).orEmpty().mapNotNull { entry ->
            val category = entry as? JsonObject ?: return@mapNotNull null
            val id = stringOf(category["id"])?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val label = stringOf(category["label"])?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            ContextCategory(
                id = id,
                label = label,
                tokens = intOf(category["tokens"]) ?: 0,
                color = stringOf(category["color"]) ?: "amber",
            )
        }
        return ContextBreakdown(
            categories = categories,
            contextMax = intOf(obj["context_max"]) ?: 0,
            contextPercent = doubleOf(obj["context_percent"]) ?: 0.0,
            contextUsed = intOf(obj["context_used"]) ?: 0,
            estimatedTotal = intOf(obj["estimated_total"]) ?: 0,
            model = stringOf(obj["model"])?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    /** `session.compress`'s answer (plan2.md §9). */
    fun compressResult(result: JsonElement): SessionCompress {
        val obj = result as? JsonObject ?: return SessionCompress()
        val summary = obj["summary"] as? JsonObject
        return SessionCompress(
            status = stringOf(obj["status"])?.trim()?.takeIf { it.isNotEmpty() },
            removed = intOf(obj["removed"]) ?: 0,
            beforeMessages = intOf(obj["before_messages"]) ?: 0,
            afterMessages = intOf(obj["after_messages"]) ?: 0,
            beforeTokens = intOf(obj["before_tokens"]),
            afterTokens = intOf(obj["after_tokens"]),
            summaryNoop = boolOf(summary?.get("noop")) == true,
            headline = stringOf(summary?.get("headline"))?.trim()?.takeIf { it.isNotEmpty() },
            tokenLine = stringOf(summary?.get("token_line"))?.trim()?.takeIf { it.isNotEmpty() },
            note = stringOf(summary?.get("note"))?.trim()?.takeIf { it.isNotEmpty() },
            aborted = boolOf(summary?.get("aborted")) == true,
            hostOutput = stringOf(obj["output"])?.trim()?.takeIf { it.isNotEmpty() },
            lockHeld = boolOf(obj["lock_held"]) == true,
            message = stringOf(obj["message"])?.trim()?.takeIf { it.isNotEmpty() },
            messages = Parse.transcript((obj["messages"] as? JsonArray) ?: JsonArray(emptyList())),
        )
    }

    private fun contextFromUsage(usage: JsonObject?): ContextReading? {
        val frame = usage ?: return null
        val max = intOf(frame["context_max"]) ?: return null
        if (max <= 0) return null
        val used = intOf(frame["context_used"]) ?: 0
        return ContextReading(
            percent = doubleOf(frame["context_percent"]) ?: (used.toDouble() / max * 100),
            used = used,
            max = max,
        )
    }

    private fun stringOf(el: JsonElement?): String? = when (el) {
        null, JsonNull -> null
        is JsonPrimitive -> el.contentOrNull
        else -> null
    }

    private fun doubleOf(el: JsonElement?): Double? = when (el) {
        is JsonPrimitive -> el.doubleOrNull
        else -> null
    }

    /** A whole number, or a numeric string; null otherwise. */
    private fun intOf(el: JsonElement?): Int? = when (el) {
        is JsonPrimitive -> el.intOrNull
            ?: el.doubleOrNull?.toInt()
            ?: el.contentOrNull?.trim()?.toIntOrNull()
        else -> null
    }

    private fun boolOf(el: JsonElement?): Boolean? = (el as? JsonPrimitive)?.booleanOrNull
}
