package app.conduit.android.ui

import app.conduit.android.data.ChatIds
import app.conduit.android.data.Connection
import app.conduit.android.data.Credentials
import app.conduit.android.data.Resumed
import app.conduit.android.net.SocketState
import app.conduit.android.proto.Approval
import app.conduit.android.proto.SessionSummary
import app.conduit.android.proto.StreamEvent
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The slice of [Connection] the ViewModels need, behind an interface so tests
 * pass fakes. No Android types; no Context.
 */
interface ConduitConnection {
    /** Connection lifecycle. */
    val state: StateFlow<SocketState>

    /** Parsed protocol events. */
    val events: SharedFlow<StreamEvent>

    /** Emitted once after each successful reconnect reopen. */
    val reconnected: SharedFlow<Unit>

    /** Last auth error; [AuthError.BadCredentials] stops reconnecting. */
    val lastError: StateFlow<app.conduit.android.net.AuthError?>

    /** Resume saved credentials without requiring initial connect (offline at launch). */
    fun resumeSaved(c: Credentials)

    suspend fun signIn(c: Credentials)
    fun signOut()
    fun savedCredentials(): Credentials?

    suspend fun sessions(): List<SessionSummary>
    suspend fun profiles(): List<String>

    /** `session.create {}` -> ChatIds(live, stored). */
    suspend fun createSession(): ChatIds

    /** `session.resume {session_id, cols:96, source:"desktop"}`. */
    suspend fun resume(stored: String): Resumed

    /** `prompt.submit {session_id (live), text}`. */
    suspend fun send(id: String, text: String)

    /** `session.interrupt {session_id (live)}`. */
    suspend fun interrupt(id: String)

    /** `approval.respond {session_id, request_id, choice}`. */
    suspend fun answerApproval(a: Approval, choice: String)
}

/** Adapts the real [Connection] to [ConduitConnection]. */
class ConnectionAdapter(val inner: Connection) : ConduitConnection {
    override val state: StateFlow<SocketState> get() = inner.state
    override val events: SharedFlow<StreamEvent> get() = inner.events
    override val reconnected: SharedFlow<Unit> get() = inner.reconnected
    override val lastError: StateFlow<app.conduit.android.net.AuthError?> get() = inner.lastError

    override fun resumeSaved(c: Credentials) = inner.resumeSaved(c)
    override suspend fun signIn(c: Credentials) = inner.signIn(c)
    override fun signOut() = inner.signOut()
    override fun savedCredentials(): Credentials? = inner.savedCredentials()

    override suspend fun sessions(): List<SessionSummary> = inner.sessions()
    override suspend fun profiles(): List<String> = inner.profiles()
    override suspend fun createSession(): ChatIds = inner.createSession()
    override suspend fun resume(stored: String): Resumed = inner.resume(stored)
    override suspend fun send(id: String, text: String) = inner.send(id, text)
    override suspend fun interrupt(id: String) = inner.interrupt(id)
    override suspend fun answerApproval(a: Approval, choice: String) = inner.answerApproval(a, choice)
}
