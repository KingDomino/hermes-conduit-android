package app.conduit.android.proto

/** One chat row from `session.list`. */
data class SessionSummary(
    val id: String,
    val title: String,
    val preview: String?,
    val updatedAt: Double?,
    val profile: String?,
    val archived: Boolean,
)

/** One transcript message role. */
enum class Role { User, Assistant, System }

/** One tool invocation inside an assistant message. */
data class ToolStep(
    val id: String?,
    val name: String,
    val input: String?,
    val output: String?,
    val done: Boolean,
)

/** One transcript message. */
data class ChatMessage(
    val id: String,
    val role: Role,
    val text: String,
    val reasoning: String? = null,
    val tools: List<ToolStep> = emptyList(),
    val timestamp: Double? = null,
)

/** A pending command approval. */
data class Approval(
    val sessionId: String,
    val requestId: String,
    val command: String,
    val description: String?,
)
