package app.conduit.android.proto

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * A finished `clarify` call read back from persisted history, so an answered
 * question returns as its card at the point it was asked rather than the bare
 * tool call or, worse, a card pinned under a later reply. Port of iOS
 * `ClarifyActivity.historyRecord` (`ClarifyHistoryRecord.swift:24-95`).
 *
 * Reads every result shape Hermes has written: the current
 * `{"responses": [{question, choices_offered, status, user_response}],
 * "outcome"}`, the older batch `{"responses": [...]}` and the
 * single-question `{question, choices_offered, user_response}`. Null for
 * anything else (a running call, an error, a compact resume row without its
 * result), which keeps the ordinary tool step.
 */
object ClarifyHistory {

    fun record(tool: ToolStep, rowID: String = ""): ClarifyActivity? {
        if (!tool.name.equals("clarify", ignoreCase = true) || !tool.done) return null
        val result = jsonObject(tool.output) ?: return null
        if (result.containsKey("error") && result["error"] !is JsonNull) return null
        val rows: List<JsonObject> = when (val responses = result["responses"]) {
            is JsonArray -> responses.mapNotNull { it as? JsonObject }
            else -> if (result["question"] != null) listOf(result) else return null
        }
        // The call's arguments fill in what an older result row leaves out
        // (multi-select, choices). A compact resume row carries only a text
        // preview here, which contributes nothing.
        val asked = askedQuestions(jsonObject(tool.input))
        val questions = mutableListOf<ClarifyQuestion>()
        rows.forEachIndexed { index, row ->
            val call = asked.getOrNull(index) ?: JsonObject(emptyMap())
            // A row status this build doesn't know keeps the tool step rather
            // than guessing at what happened.
            val status = text(row["status"])
            if (status != null && status !in KNOWN_STATUSES) return null
            val questionText = nonEmptyText(row["question"]) ?: nonEmptyText(call["question"])
                ?: return@forEachIndexed
            val offered = textList(row["choices_offered"]) ?: textList(call["choices"]) ?: emptyList()
            var question = ClarifyQuestion(
                id = "q$index",
                text = questionText,
                choices = offered.map { ClarifyChoice(label = it, value = it) },
                multiSelect = bool(call["multi_select"]) == true,
                status = ClarifyStatus.Expired,
                syntheticId = true,
            )
            // A multi-select answer is a JSON array, or the same array in its
            // wire string form.
            val values = textList(row["user_response"]) ?: jsonTextList(row["user_response"])
            when {
                status == "skipped" -> question = question.copy(status = ClarifyStatus.Answered, answer = "")
                !values.isNullOrEmpty() -> question = question.copy(
                    status = ClarifyStatus.Answered,
                    multiSelect = true,
                    answer = ClarifyQuestion.multiSelectAnswer(values),
                )
                else -> {
                    val answer = nonEmptyText(row["user_response"])
                    if (answer != null) {
                        question = question.copy(status = ClarifyStatus.Answered, answer = answer)
                    } else if (status == "answered") {
                        return null
                    }
                }
            }
            questions += question
        }
        if (questions.isEmpty()) return null
        val id = tool.id?.takeIf { it.isNotBlank() } ?: rowID
        var record = ClarifyActivity(requestId = "history-$id", questions = questions)
        if (questions.any { it.status == ClarifyStatus.Expired }) {
            // The same notice the live card shows once Hermes stops waiting.
            val timedOut = text(result["outcome"]) == "timed_out"
            record = record.copy(
                isExpired = true,
                error = ClarifyActivity.expiredNotice(questions.size, if (timedOut) "timeout" else "closed"),
            )
        }
        return record
    }

    private val KNOWN_STATUSES = setOf("answered", "skipped", "unanswered")

    /** The call's questions: current `questions[]`, or one legacy scalar `{question, choices}`. */
    private fun askedQuestions(arguments: JsonObject?): List<JsonObject> {
        if (arguments == null) return emptyList()
        (arguments["questions"] as? JsonArray)?.let { list ->
            return list.mapNotNull { it as? JsonObject }
        }
        return if (arguments["question"] != null) listOf(arguments) else emptyList()
    }

    private fun jsonObject(text: String?): JsonObject? {
        val trimmed = text?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        return try {
            Json.parseToJsonElement(trimmed) as? JsonObject
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private fun text(el: JsonElement?): String? =
        (el as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun bool(el: JsonElement?): Boolean? =
        (el as? JsonPrimitive)?.booleanOrNull

    private fun nonEmptyText(el: JsonElement?): String? =
        text(el)?.trim()?.takeIf { it.isNotEmpty() }

    private fun textList(el: JsonElement?): List<String>? {
        val items = el as? JsonArray ?: return null
        return items.mapNotNull { nonEmptyText(it) }
    }

    /** A list sent as JSON text, such as `["lint","unit"]`. */
    private fun jsonTextList(el: JsonElement?): List<String>? {
        val raw = nonEmptyText(el)?.takeIf { it.startsWith("[") } ?: return null
        val items = try {
            Json.parseToJsonElement(raw) as? JsonArray
        } catch (e: IllegalArgumentException) {
            null
        } ?: return null
        return items.mapNotNull { nonEmptyText(it) }
    }
}
