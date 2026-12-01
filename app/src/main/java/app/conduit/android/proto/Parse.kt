package app.conduit.android.proto

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/** Pure parsers from Hermes wire JSON into protocol models. */
object Parse {

    // ------------------------------------------------------------------
    // session.list
    // ------------------------------------------------------------------

    fun sessions(result: JsonElement): List<SessionSummary> {
        val rows = when (result) {
            is JsonArray -> result
            is JsonObject -> result["sessions"] as? JsonArray ?: return emptyList()
            else -> return emptyList()
        }
        return rows.mapNotNull { row ->
            val obj = row as? JsonObject ?: return@mapNotNull null
            val id = nonBlank(stringOf(obj["id"])) ?: return@mapNotNull null
            SessionSummary(
                id = id,
                title = stringOf(obj["title"]) ?: "",
                preview = stringOf(obj["preview"]),
                updatedAt = numberOf(obj["updated_at"])
                    ?: numberOf(obj["started_at"])
                    ?: numberOf(obj["last_active"]),
                profile = nonBlank(stringOf(obj["profile"])),
                archived = boolOf(obj["archived"])
                    ?: boolOf(obj["is_archived"])
                    ?: boolOf(obj["isArchived"])
                    ?: false,
            )
        }
    }

    // ------------------------------------------------------------------
    // profiles.list
    // ------------------------------------------------------------------

    fun profiles(result: JsonElement): List<String> {
        val rows = when (result) {
            is JsonArray -> result
            is JsonObject -> result["profiles"] as? JsonArray ?: return emptyList()
            else -> return emptyList()
        }
        return rows.mapNotNull { row ->
            when (row) {
                is JsonPrimitive -> nonBlank(stringOf(row))
                is JsonObject -> nonBlank(stringOf(row["name"]))
                else -> null
            }
        }
    }

    // ------------------------------------------------------------------
    // session.resume transcript
    // ------------------------------------------------------------------

    fun transcript(resumeResult: JsonElement): List<ChatMessage> {
        val rows = when (resumeResult) {
            is JsonArray -> resumeResult
            is JsonObject -> resumeResult["messages"] as? JsonArray ?: return emptyList()
            else -> return emptyList()
        }
        val out = mutableListOf<ChatMessage>()
        rows.forEachIndexed { index, raw ->
            val obj = raw as? JsonObject ?: return@forEachIndexed
            // Hidden rows are model-facing scaffolding, never shown.
            if (stringOf(obj["display_kind"])?.trim() == "hidden") return@forEachIndexed

            val rawRole = (stringOf(obj["role"]) ?: stringOf(obj["type"]) ?: "")
                .trim().lowercase()

            // Tool result rows are folded into the preceding assistant message.
            if (rawRole == "tool" || rawRole.contains("tool_result") || rawRole.contains("tool-result")) {
                val last = out.lastOrNull()
                if (last != null && last.role == Role.Assistant) {
                    out[out.lastIndex] = last.copy(tools = last.tools + toolStepFromToolRow(obj))
                }
                return@forEachIndexed
            }

            val role = when (rawRole) {
                "user" -> Role.User
                "assistant" -> Role.Assistant
                "system" -> Role.System
                else -> return@forEachIndexed
            }

            out += ChatMessage(
                id = nonBlank(stringOf(obj["row_id"]))
                    ?: nonBlank(stringOf(obj["id"]))
                    ?: nonBlank(stringOf(obj["message_id"]))
                    ?: index.toString(),
                role = role,
                text = stringOf(obj["text"]) ?: stringOf(obj["content"]) ?: "",
                reasoning = stringOf(obj["reasoning"]) ?: stringOf(obj["reasoning_content"]),
                timestamp = numberOf(obj["timestamp"]),
            )
        }
        return out
    }

    // ------------------------------------------------------------------
    // stream events
    // ------------------------------------------------------------------

    fun event(params: JsonObject): StreamEvent? {
        // Tolerate being handed a whole `{"method":"event","params":{...}}` frame.
        val obj = if (params["type"] == null || params["type"] is JsonNull) {
            (params["params"] as? JsonObject) ?: params
        } else {
            params
        }

        val type = stringOf(obj["type"])?.trim() ?: return null
        val sessionId = stringOf(obj["session_id"])?.trim() ?: ""
        val payload = obj["payload"] as? JsonObject ?: JsonObject(emptyMap())

        return when (type) {
            "message.start" -> StreamEvent.MessageStart(sessionId = sessionId)

            "message.delta" -> {
                val text = stringOf(payload["text"]) ?: stringOf(obj["text"]) ?: ""
                if (text.isEmpty()) null else StreamEvent.MessageDelta(sessionId = sessionId, text = text)
            }

            "reasoning.delta", "thinking.delta" -> {
                val text = stringOf(payload["reasoning"])
                    ?: stringOf(payload["reasoning_content"])
                    ?: stringOf(payload["text"])
                    ?: stringOf(payload["content"])
                    ?: stringOf(obj["reasoning"])
                    ?: stringOf(obj["text"])
                    ?: ""
                if (text.isEmpty()) null else StreamEvent.ReasoningDelta(sessionId = sessionId, text = text)
            }

            "message.complete" -> StreamEvent.MessageComplete(
                sessionId = sessionId,
                messageId = nonBlank(stringOf(payload["message_id"]))
                    ?: nonBlank(stringOf(payload["id"]))
                    ?: nonBlank(stringOf((payload["message"] as? JsonObject)?.get("id")))
                    ?: nonBlank(stringOf(obj["message_id"]))
                    ?: nonBlank(stringOf(obj["id"])),
                // payload.text first, then content
                content = stringOf(payload["text"])
                    ?: stringOf(payload["content"])
                    ?: stringOf(payload["rendered"]),
                status = stringOf(payload["status"]),
            )

            "tool.start", "tool_call" -> StreamEvent.ToolStart(
                sessionId = sessionId,
                name = stringOf(payload["name"]) ?: "",
                input = firstToolInput(payload),
                toolId = toolId(payload),
            )

            "tool.complete", "tool_result" -> StreamEvent.ToolComplete(
                sessionId = sessionId,
                name = stringOf(payload["name"]) ?: "",
                output = displayString(payload["output"]) ?: displayString(payload["result"]),
                toolId = toolId(payload),
            )

            "approval.request" -> {
                val requestId = firstNonBlank(
                    stringOf(payload["request_id"]),
                    stringOf(payload["prompt_id"]),
                    stringOf(payload["requestId"]),
                )?.trim() ?: return null
                StreamEvent.ApprovalRequest(
                    sessionId = sessionId,
                    approval = Approval(
                        sessionId = sessionId,
                        requestId = requestId,
                        command = firstNonBlank(
                            stringOf(payload["command"]),
                            stringOf(payload["code"]),
                        )?.trim() ?: "",
                        description = firstNonBlank(
                            stringOf(payload["description"]),
                            stringOf(payload["message"]),
                            stringOf(payload["prompt"]),
                            stringOf(payload["text"]),
                        )?.trim(),
                    ),
                )
            }

            "session.busy" -> StreamEvent.Busy(
                sessionId = sessionId,
                busy = boolOf(payload["busy"]) ?: false,
            )

            "message.interrupted", "session.interrupted", "interrupted" ->
                StreamEvent.Interrupted(sessionId = sessionId)

            "error" -> StreamEvent.Error(
                sessionId = sessionId,
                message = stringOf(payload["message"])
                    ?: stringOf(payload["error"])
                    ?: "Hermes reported an error.",
            )

            "session.title" -> {
                val title = stringOf(payload["title"])?.trim().orEmpty()
                if (title.isEmpty()) null
                else StreamEvent.TitleChanged(sessionId = sessionId, title = title)
            }

            "sessions.changed" -> StreamEvent.SessionsChanged(sessionId = sessionId)

            else -> null
        }
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private fun toolStepFromToolRow(obj: JsonObject): ToolStep = ToolStep(
        id = firstNonBlank(
            stringOf(obj["tool_id"]),
            stringOf(obj["tool_call_id"]),
            stringOf(obj["call_id"]),
            stringOf(obj["id"]),
        )?.trim(),
        name = firstNonBlank(stringOf(obj["name"]), stringOf(obj["tool_name"])) ?: "",
        input = firstDisplay(obj["input"], obj["args"], obj["arguments"], obj["args_text"]),
        output = firstDisplay(
            obj["output"],
            obj["result"],
            obj["tool_result"],
            obj["response"],
            obj["stdout"],
            obj["content"],
            obj["text"],
            obj["data"],
        ),
        done = true,
    )

    private fun toolId(payload: JsonObject): String? = firstNonBlank(
        stringOf(payload["tool_id"]),
        stringOf(payload["tool_call_id"]),
        stringOf(payload["call_id"]),
    )?.trim()

    private fun firstToolInput(payload: JsonObject): String? = firstDisplay(
        payload["args_text"],
        payload["input"],
        payload["arguments"],
        payload["args"],
    )

    private fun firstDisplay(vararg els: JsonElement?): String? =
        els.firstNotNullOfOrNull { displayString(it)?.takeIf { s -> s.isNotBlank() } }

    private fun firstNonBlank(vararg values: String?): String? =
        values.firstNotNullOfOrNull { nonBlank(it) }

    private fun nonBlank(value: String?): String? = value?.takeIf { it.isNotBlank() }

    /** String content, or a raw number/bool, or JSON for object/array; null otherwise. */
    private fun displayString(el: JsonElement?): String? = when (el) {
        null, JsonNull -> null
        is JsonPrimitive -> el.contentOrNull
        is JsonArray, is JsonObject -> el.toString()
    }

    private fun stringOf(el: JsonElement?): String? = when (el) {
        null, JsonNull -> null
        is JsonPrimitive -> el.contentOrNull
        else -> null
    }

    private fun numberOf(el: JsonElement?): Double? = (el as? JsonPrimitive)?.doubleOrNull

    private fun boolOf(el: JsonElement?): Boolean? = (el as? JsonPrimitive)?.booleanOrNull
}
