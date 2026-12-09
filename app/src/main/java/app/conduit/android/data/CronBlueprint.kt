package app.conduit.android.data

import java.util.Locale

/**
 * One of Hermes' automation blueprints (`GET /api/cron/blueprints`): a
 * ready-made job with a few blanks to fill, instantiated by the server,
 * ported from iOS `CronBlueprint` (`Conduit/Models/CronJobDraft.swift:444-540`).
 */
data class CronBlueprint(
    val key: String,
    val title: String,
    val summary: String,
    val category: String,
    /** Hermes' own wording of the default schedule ("weekdays at 08:00"). */
    val scheduleText: String,
    val fields: List<Field>,
) {
    /** What a field's blank holds, as Hermes' `/api/cron/blueprints` names it. */
    enum class Kind(val wire: String) {
        /** "HH:MM", 24 hours. */
        TIME("time"),

        /** One of [Field.options] (Hermes' "enum"). */
        CHOICE("enum"),

        TEXT("text"),

        /** everyday, weekdays or weekends. */
        WEEKDAYS("weekdays"),
    }

    data class Field(
        val name: String,
        val kind: Kind,
        val label: String,
        val defaultValue: String,
        val options: List<String>,
        val optional: Boolean,
        val help: String,
    )

    /** Each field's starting value. */
    fun defaultValues(): Map<String, String> = fields.associate { it.name to it.defaultValue }

    companion object {
        /**
         * The `values` to instantiate with: blanks left out, so an optional
         * field stays unset and a required one gets Hermes' own message.
         */
        fun instantiateValues(values: Map<String, String>, fields: List<Field>): Map<String, String> {
            val result = LinkedHashMap<String, String>()
            for (field in fields) {
                val value = values[field.name].orEmpty().trim()
                if (value.isNotEmpty()) result[field.name] = value
            }
            return result
        }

        /** "HH:MM" as hour and minute. */
        fun clock(value: String): Pair<Int, Int>? {
            val parts = value.split(":")
            if (parts.size != 2) return null
            val hour = parts[0].toIntOrNull() ?: return null
            val minute = parts[1].toIntOrNull() ?: return null
            if (hour !in 0..23 || minute !in 0..59) return null
            return hour to minute
        }

        fun clockText(hour: Int, minute: Int): String = String.format(Locale.US, "%02d:%02d", hour, minute)
    }
}
