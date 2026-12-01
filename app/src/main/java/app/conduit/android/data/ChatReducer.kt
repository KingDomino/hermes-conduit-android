package app.conduit.android.data

import app.conduit.android.proto.Approval
import app.conduit.android.proto.ChatMessage
import app.conduit.android.proto.Role
import app.conduit.android.proto.StreamEvent
import app.conduit.android.proto.ToolStep

/**
 * Identity of one chat. `session.list` rows and `session.resume` / `session.create`
 * return the STORED id; once open, the chat has a LIVE id (`session_id` returned
 * by `session.resume` / `session.create`). `prompt.submit`, `session.interrupt`
 * and `approval.respond` use the LIVE id; events may carry either id.
 */
data class ChatIds(val live: String?, val stored: String)

/**
 * State of one open chat.
 *
 * @param streaming true while an assistant message is being built (a turn is
 *   in progress); message.start / first delta / tool event sets it, and
 *   message.complete / interrupted clear it. Events arriving while NOT
 *   streaming (e.g. user opens a chat mid-reply or app reconnects mid-reply)
 *   start a new assistant message instead of dropping text or merging into a
 *   previous finished reply.
 */
data class ChatState(
    val messages: List<ChatMessage> = emptyList(),
    val busy: Boolean = false,
    val approval: Approval? = null,
    val error: String? = null,
    val streaming: Boolean = false,
) {
    companion object {
        val EMPTY = ChatState()
    }
}

/**
 * Pure chat-state reducer. A chat accepts an event if `event.sessionId` equals
 * EITHER its live or stored id; events for other sessions are ignored.
 */
object ChatReducer {

    /** Approval choices understood by the gateway: exactly once/session/always/deny. */
    val APPROVAL_CHOICES = listOf("once", "session", "always", "deny")

    fun reduce(s: ChatState, ids: ChatIds, e: StreamEvent): ChatState {
        if (!matches(ids, e.sessionId)) return s
        return when (e) {
            is StreamEvent.MessageStart -> startStreaming(s)
            is StreamEvent.MessageDelta -> messageDelta(s, e.text)
            is StreamEvent.ReasoningDelta -> reasoningDelta(s, e.text)
            is StreamEvent.MessageComplete -> messageComplete(s, e)
            is StreamEvent.ToolStart -> toolStart(s, e)
            is StreamEvent.ToolComplete -> toolComplete(s, e)
            is StreamEvent.ApprovalRequest -> s.copy(approval = e.approval)
            is StreamEvent.Busy -> s.copy(busy = e.busy)
            is StreamEvent.Interrupted -> s.copy(streaming = false, busy = false)
            is StreamEvent.Error -> s.copy(error = e.message)
            is StreamEvent.TitleChanged -> s
            is StreamEvent.SessionsChanged -> s
        }
    }

    /** Append the user's message, mark busy, clear any previous error. */
    fun userSent(s: ChatState, text: String): ChatState {
        val id = "user-" + (s.messages.size + 1)
        val msg = ChatMessage(id = id, role = Role.User, text = text, timestamp = System.currentTimeMillis() / 1000.0)
        return s.copy(messages = s.messages + msg, busy = true, error = null)
    }

    // --- event matching ---

    private fun matches(ids: ChatIds, sessionId: String): Boolean =
        sessionId == ids.live || sessionId == ids.stored

    // --- message streaming ---

    /** Append a new empty assistant message; streaming=true, busy=true. */
    private fun startStreaming(s: ChatState): ChatState {
        val msg = ChatMessage(id = newLiveId(s.messages), role = Role.Assistant, text = "", timestamp = System.currentTimeMillis() / 1000.0)
        return s.copy(messages = s.messages + msg, streaming = true, busy = true)
    }

    /** If not already streaming, append a new empty assistant message first. */
    private fun ensureStreaming(s: ChatState): ChatState =
        if (s.streaming) s else startStreaming(s)

    private fun messageDelta(s: ChatState, text: String): ChatState {
        if (text.isEmpty()) return s
        val base = ensureStreaming(s)
        return updateLastAssistant(base) { it.copy(text = it.text + text) }
    }

    private fun reasoningDelta(s: ChatState, text: String): ChatState {
        if (text.isEmpty()) return s
        val base = ensureStreaming(s)
        return updateLastAssistant(base) { it.copy(reasoning = (it.reasoning ?: "") + text) }
    }

    private fun messageComplete(s: ChatState, e: StreamEvent.MessageComplete): ChatState {
        var msgs = s.messages
        if (s.streaming) {
            // finalize the streaming assistant message; non-null content REPLACES streamed text
            val idx = msgs.lastIndex
            val last = msgs[idx]
            val text = e.content ?: last.text
            val id = e.messageId?.takeIf { it.isNotBlank() } ?: last.id
            msgs = msgs.toMutableList().also { it[idx] = last.copy(id = id, text = text) }
        } else if (e.content != null) {
            // not streaming + content: append a new assistant message; never merge into a finished reply
            val id = e.messageId?.takeIf { it.isNotBlank() } ?: newLiveId(msgs)
            msgs = msgs + ChatMessage(id = id, role = Role.Assistant, text = e.content ?: "", timestamp = System.currentTimeMillis() / 1000.0)
        }
        // status "interrupted"/"error" sets busy=false like Interrupted; complete ends the turn
        return s.copy(messages = msgs, streaming = false, busy = false, approval = null)
    }

    // --- tool steps ---

    private fun toolStart(s: ChatState, e: StreamEvent.ToolStart): ChatState {
        val step = ToolStep(id = e.toolId, name = e.name, input = e.input, output = null, done = false)
        val base = ensureStreaming(s) // never attach to an earlier finished reply
        return updateLastAssistant(base) { it.copy(tools = it.tools + step) }
    }

    private fun toolComplete(s: ChatState, e: StreamEvent.ToolComplete): ChatState {
        val base = ensureStreaming(s) // never attach to an earlier finished reply
        return updateLastAssistant(base) { a ->
            val tools = a.tools.toMutableList()
            val idx = tools.indexOfLast { t -> t.id != null && t.id == e.toolId && !t.done }
                .takeIf { it >= 0 }
                ?: tools.indexOfLast { !it.done }.takeIf { it >= 0 }
            if (idx != null) {
                val t = tools[idx]
                tools[idx] = t.copy(
                    output = e.output ?: t.output,
                    done = true,
                    name = e.name.ifEmpty { t.name },
                )
            } else {
                tools += ToolStep(id = e.toolId, name = e.name, input = null, output = e.output, done = true)
            }
            a.copy(tools = tools)
        }
    }

    // --- helpers ---

    /** Apply [f] to the current streaming assistant message (last message). */
    private fun updateLastAssistant(s: ChatState, f: (ChatMessage) -> ChatMessage): ChatState {
        val msgs = s.messages
        if (msgs.isEmpty()) return s
        val idx = msgs.lastIndex
        val list = msgs.toMutableList()
        list[idx] = f(list[idx])
        return s.copy(messages = list)
    }

    private fun newLiveId(messages: List<ChatMessage>): String =
        "live-" + (messages.count { it.id.startsWith("live-") } + 1)
}
