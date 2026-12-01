package app.conduit.android.ui

import app.conduit.android.data.ChatIds
import app.conduit.android.data.Credentials
import app.conduit.android.data.Resumed
import app.conduit.android.net.SocketState
import app.conduit.android.proto.Approval
import app.conduit.android.proto.ChatMessage
import app.conduit.android.proto.SessionSummary
import app.conduit.android.proto.StreamEvent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/** Test fake for [ConduitConnection]. */
class FakeConnection(val signInError: Throwable? = null) : ConduitConnection {
    override val state = MutableStateFlow(SocketState.Open)
    override val events = MutableSharedFlow<StreamEvent>(extraBufferCapacity = 8192)
    override val reconnected = MutableSharedFlow<Unit>(extraBufferCapacity = 8192)
    override val lastError = MutableStateFlow<app.conduit.android.net.AuthError?>(null)

    var lastCredentials: Credentials? = null
    var saved: Credentials? = null

    // send
    var sendError: Throwable? = null
    val sendCalls = mutableListOf<Pair<String, String>>()   // (id, text)

    // interrupt
    val interruptCalls = mutableListOf<String>()

    // resume
    val resumeCalls = mutableListOf<String>()
    var resumeResult: Resumed? = null
    var resumeMessages: List<ChatMessage> = emptyList()
    var resumeRunning: Boolean = false

    // approval
    val approvalCalls = mutableListOf<Pair<Approval, String>>()

    // sessions / profiles
    var sessionsResult: List<SessionSummary> = emptyList()
    var profilesResult: List<String> = listOf("default")

    override fun resumeSaved(c: Credentials) { saved = c }
    override suspend fun signIn(c: Credentials) {
        signInError?.let { throw it }
        lastCredentials = c
        saved = c
    }

    override fun signOut() { saved = null }
    override fun savedCredentials(): Credentials? = saved
    override suspend fun sessions(): List<SessionSummary> = sessionsResult
    override suspend fun profiles(): List<String> = profilesResult
    override suspend fun createSession(): ChatIds = ChatIds(live = "live-new", stored = "stored-new")

    override suspend fun resume(stored: String): Resumed {
        resumeCalls += stored
        resumeResult?.let { return it }
        return Resumed(ChatIds(live = "live-$stored", stored = stored), resumeMessages, resumeRunning)
    }

    override suspend fun send(id: String, text: String) {
        sendCalls += id to text
        sendError?.let { throw it }
    }

    override suspend fun interrupt(id: String) { interruptCalls += id }
    override suspend fun answerApproval(a: Approval, choice: String) { approvalCalls += a to choice }

    // test helpers
    fun tryEmitEvent(e: StreamEvent): Boolean = events.tryEmit(e)
    suspend fun emitEvent(e: StreamEvent) = events.emit(e)
    fun emitReconnected() { reconnected.tryEmit(Unit) }
}
