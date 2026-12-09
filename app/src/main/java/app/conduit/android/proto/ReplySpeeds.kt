package app.conduit.android.proto

import app.conduit.android.data.trf
import java.util.Locale
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * How fast each reply of the open chat was written, in tokens per second,
 * for the reply row while Settings > Chat > Show reply speed is on. Copied
 * from iOS `ReplySpeeds` (`Conduit/Models/ReplySpeeds.swift`): the notifier
 * plugin measures it and ties each turn to the reply it ended on
 * (`GET /sessions/reply-speeds`, plugin 0.204.0+).
 */
data class ReplySpeeds(
    /** Each saved reply's speed, by Hermes' message id. */
    val byRow: Map<Long, Double> = emptyMap(),
    /** The newest turn's speed while its reply isn't saved yet. */
    val unsaved: Double? = null,
) {
    /**
     * The speed a reply's row shows: its saved row's, else, for the newest
     * reply once its turn is done, the newest turn's (iOS
     * `ChatRowState.replySpeed(for:)`).
     */
    fun speedFor(rowId: Long?, isLatestAssistant: Boolean, busy: Boolean): Double? {
        if (rowId != null) byRow[rowId]?.let { return it }
        if (busy || !isLatestAssistant) return null
        return unsaved
    }

    /** Without the newest turn's speed (a new turn's reply isn't the one it measured). */
    fun withoutUnsaved(): ReplySpeeds = if (unsaved == null) this else copy(unsaved = null)

    companion object {
        /** Capability name the plugin reports (iOS `ReplySpeeds.capability`). */
        const val CAPABILITY = "reply-speeds"
        const val PATH = "/api/plugins/conduit_push/sessions/reply-speeds"

        /** Read each reply's `tokens_per_s` and `row_id` (iOS `init(chatID:response:)`). */
        fun parse(response: JsonObject): ReplySpeeds {
            val replies = (response["replies"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            val byRow = mutableMapOf<Long, Double>()
            var unsaved: Double? = null
            replies.forEachIndexed { index, reply ->
                val rate = number(reply["tokens_per_s"]) ?: return@forEachIndexed
                if (!rate.isFinite() || rate <= 0) return@forEachIndexed
                val row = rowId(reply["row_id"])
                if (row != null) {
                    byRow[row] = rate
                } else if (index == replies.size - 1) {
                    unsaved = rate
                }
            }
            return ReplySpeeds(byRow, unsaved)
        }

        /** Hermes' message id: a whole positive number, never a Boolean. */
        private fun rowId(value: JsonElement?): Long? {
            val primitive = value as? JsonPrimitive ?: return null
            if (primitive.isString) return null
            val whole = primitive.longOrNull ?: return null
            return whole.takeIf { it > 0 }
        }

        /** A JSON number, never a Boolean or a string. */
        private fun number(value: JsonElement?): Double? {
            val primitive = value as? JsonPrimitive ?: return null
            if (primitive.isString) return null
            return primitive.doubleOrNull
        }

        /** "42 tok/s"; one decimal under 10 ("4.5 tok/s") (iOS `label`). */
        fun label(rate: Double, locale: Locale = Locale.getDefault()): String =
            trf("%s tok/s", number(rate, locale))

        /** What TalkBack says: "Written at 42 tokens per second" (iOS `spokenLabel`). */
        fun spokenLabel(rate: Double, locale: Locale = Locale.getDefault()): String =
            trf("Written at %s tokens per second", number(rate, locale))

        fun number(rate: Double, locale: Locale = Locale.getDefault()): String =
            if (Math.round(rate * 10) < 100) {
                String.format(locale, "%.1f", rate)
            } else {
                String.format(locale, "%.0f", rate)
            }
    }
}
