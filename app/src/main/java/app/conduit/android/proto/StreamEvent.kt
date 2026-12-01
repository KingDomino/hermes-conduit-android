package app.conduit.android.proto

/** A parsed event from the Hermes gateway. */
sealed interface StreamEvent {
    val sessionId: String

    data class MessageStart(override val sessionId: String) : StreamEvent

    data class MessageDelta(override val sessionId: String, val text: String) : StreamEvent

    data class ReasoningDelta(override val sessionId: String, val text: String) : StreamEvent

    data class MessageComplete(
        override val sessionId: String,
        val messageId: String?,
        val content: String?,
        val status: String? = null,
    ) : StreamEvent

    data class ToolStart(
        override val sessionId: String,
        val name: String,
        val input: String?,
        val toolId: String?,
    ) : StreamEvent

    data class ToolComplete(
        override val sessionId: String,
        val name: String,
        val output: String?,
        val toolId: String?,
    ) : StreamEvent

    data class ApprovalRequest(override val sessionId: String, val approval: Approval) : StreamEvent

    data class Busy(override val sessionId: String, val busy: Boolean) : StreamEvent

    data class Interrupted(override val sessionId: String) : StreamEvent

    data class Error(override val sessionId: String, val message: String) : StreamEvent

    data class TitleChanged(override val sessionId: String, val title: String) : StreamEvent

    data class SessionsChanged(override val sessionId: String) : StreamEvent
}
