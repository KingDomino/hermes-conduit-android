package app.conduit.android.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.conduit.android.data.ChatIds
import app.conduit.android.data.ChatReducer
import app.conduit.android.data.ChatState
import app.conduit.android.data.Resumed
import app.conduit.android.net.SocketState
import app.conduit.android.proto.Approval
import app.conduit.android.proto.ChatMessage
import app.conduit.android.proto.Role
import app.conduit.android.proto.StreamEvent
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * One open chat. Holds [ids] (live + stored), seeds [ChatState] from
 * [ChatReducer], applies [ChatReducer.reduce] to every [Connection] event
 * matching this chat, coalesces state publication to at most one emission per
 * [COALESCE_MS] while events stream, and re-[Connection.resume]s + REPLACES
 * messages (no duplicates) on [Connection.reconnected].
 *
 * No Android Context; dependencies come through the constructor.
 */
class ChatViewModel(
    private val connection: ConduitConnection,
    ids: ChatIds,
    initialMessages: List<ChatMessage> = emptyList(),
    initialBusy: Boolean = false,
    private val source: ChatSource? = null,
) : ViewModel() {

    /** Live + stored ids for this chat. `send`/`interrupt` use `live ?: stored`. */
    var ids: ChatIds = ids
        private set

    // source of truth
    private val _source = MutableStateFlow(
        ChatState(messages = initialMessages, busy = initialBusy, streaming = false),
    )

    // published, coalesced
    private val _state = MutableStateFlow(_source.value)

    /** Coalesced [ChatState]; at most one emission per [COALESCE_MS] while streaming. */
    val state: StateFlow<ChatState> = _state.asStateFlow()

    // composer text
    private val _composer = MutableStateFlow("")

    /** Text in the composer. Cleared on send; restored on send failure. */
    val composer: StateFlow<String> = _composer.asStateFlow()

    /** Connection lifecycle for the banner. */
    val socketState: StateFlow<SocketState> get() = connection.state

    /** Approval choices. */
    val approvalChoices: List<String> = ChatReducer.APPROVAL_CHOICES

    private var pendingPublish: Job? = null

    // loading state while the VM factory resolves resume/createSession
    private val _loading = MutableStateFlow(source != null)

    /** true while [ChatSource] is being resolved (resume / createSession). */
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    init {
        // when a nav source is supplied, the VM calls resume / createSession itself
        source?.let { src -> viewModelScope.launch { load(src) } }
        // collect connection.events; apply ChatReducer.reduce(state, ids, event)
        viewModelScope.launch {
            connection.events.collect { event -> onEvent(event) }
        }
        // on reconnected -> resume again + REPLACE messages (no duplicates)
        viewModelScope.launch {
            connection.reconnected.collect { onReconnected() }
        }
    }

    private suspend fun load(src: ChatSource) {
        try {
            when (src) {
                is ChatSource.Stored -> {
                    val resumed = connection.resume(src.stored)   // session.resume
                    ids = resumed.ids
                    applyImmediate { it.copy(messages = resumed.messages, busy = resumed.running, streaming = false) }
                }
                ChatSource.New -> {
                    val newIds = connection.createSession()        // session.create -> ChatIds; empty transcript
                    ids = newIds
                    applyImmediate { it.copy(messages = emptyList(), busy = false, streaming = false) }
                }
            }
        } catch (t: Throwable) {
            applyImmediate { it.copy(error = t.message ?: "Couldn't open chat.") }
        } finally {
            _loading.value = false
        }
    }

    // --- composer ---

    fun onComposerChange(text: String) { _composer.value = text }

    // --- send / stop / approval ---

    /**
     * `ChatReducer.userSent`, clear composer immediately, then
     * `connection.send(ids.live ?: ids.stored, text)`. On failure set
     * `state.error` and keep the text in the composer.
     */
    fun send(text: String) {
        if (text.isBlank()) return
        applyImmediate { ChatReducer.userSent(it, text) }   // append user message immediately
        _composer.value = ""                                 // clear composer immediately
        val target = ids.live ?: ids.stored
        viewModelScope.launch {
            try {
                connection.send(target, text)
            } catch (t: Throwable) {
                applyImmediate { it.copy(error = t.message ?: "Couldn't send message.", busy = false) }
                _composer.value = text                       // keep the text in the composer
            }
        }
    }

    /** Convenience: send current composer text. */
    fun sendComposer() = send(_composer.value)

    /** `connection.interrupt(ids.live ?: ids.stored)`. */
    fun stop() {
        val target = ids.live ?: ids.stored
        viewModelScope.launch {
            try {
                connection.interrupt(target)
            } catch (t: Throwable) {
                applyImmediate { it.copy(error = t.message ?: "Couldn't stop.") }
            }
        }
    }

    /** Answer the pending approval. `choice` in once/session/always/deny. */
    fun answerApproval(choice: String) {
        val approval = _source.value.approval ?: return
        viewModelScope.launch {
            try {
                connection.answerApproval(approval, choice)
                applyImmediate { it.copy(approval = null) }
            } catch (t: Throwable) {
                applyImmediate { it.copy(error = t.message ?: "Couldn't answer approval.") }
            }
        }
    }

    /** Clear the current error. */
    fun clearError() = applyImmediate { it.copy(error = null) }

    // --- internals ---

    private fun onEvent(event: StreamEvent) {
        _source.value = ChatReducer.reduce(_source.value, ids, event)
        scheduleThrottledPublish()
    }

    private fun onReconnected() {
        viewModelScope.launch {
            try {
                val resumed = connection.resume(ids.stored)   // resume again for its session
                ids = resumed.ids
                val prev = _source.value
                val lastIsAssistant = resumed.messages.lastOrNull()?.role == Role.Assistant
                // busy if resumed running OR previous state was streaming/busy
                val busy = resumed.running || prev.streaming || prev.busy
                // continue an in-flight assistant message instead of a duplicate
                val streaming = resumed.running && lastIsAssistant
                // REPLACE messages (no duplicates)
                applyImmediate { it.copy(messages = resumed.messages, busy = busy, streaming = streaming) }
            } catch (t: Throwable) {
                applyImmediate { it.copy(error = t.message ?: "Couldn't reconnect.") }
            }
        }
    }

    private fun applyImmediate(f: (ChatState) -> ChatState) {
        _source.value = f(_source.value)
        pendingPublish?.cancel()
        pendingPublish = null
        _state.value = _source.value   // immediate, no coalescing for user actions
    }

    /** At most one trailing emission per [COALESCE_MS]. */
    private fun scheduleThrottledPublish() {
        if (_state.value == _source.value) return
        if (pendingPublish?.isActive == true) return
        pendingPublish = viewModelScope.launch {
            delay(COALESCE_MS)
            _state.value = _source.value
            pendingPublish = null
        }
    }

    companion object {
        /** Coalescing window: at most one state emission per 50 ms while streaming. */
        const val COALESCE_MS = 50L

        /** Approval buttons → choices. */
        val APPROVAL_CHOICES = ChatReducer.APPROVAL_CHOICES

        /** Open an existing chat: `connection.resume(stored)`. */
        suspend fun open(connection: ConduitConnection, stored: String): ChatViewModel {
            val resumed = connection.resume(stored)
            return fromResumed(connection, resumed)
        }

        /** Build from an already-fetched [Resumed]. */
        fun fromResumed(connection: ConduitConnection, resumed: Resumed): ChatViewModel =
            ChatViewModel(
                connection = connection,
                ids = resumed.ids,
                initialMessages = resumed.messages,
                initialBusy = resumed.running,
            )

        /** New empty chat from freshly created [ChatIds]. */
        fun new(connection: ConduitConnection, ids: ChatIds): ChatViewModel =
            ChatViewModel(connection = connection, ids = ids, initialMessages = emptyList(), initialBusy = false)

        /** nav "chat/{stored}": VM factory calls `connection.resume(stored)`. */
        fun forStored(connection: ConduitConnection, stored: String): ChatViewModel =
            ChatViewModel(
                connection = connection,
                ids = ChatIds(live = null, stored = stored),
                initialMessages = emptyList(),
                initialBusy = false,
                source = ChatSource.Stored(stored),
            )

        /** nav "chat/new": VM factory calls `connection.createSession()`. */
        fun forNew(connection: ConduitConnection): ChatViewModel =
            ChatViewModel(
                connection = connection,
                ids = ChatIds(live = null, stored = ""),
                initialMessages = emptyList(),
                initialBusy = false,
                source = ChatSource.New,
            )
    }
}

/** Where the open chat comes from. */
sealed interface ChatSource {
    /** Existing chat by STORED id; `session.resume`. */
    data class Stored(val stored: String) : ChatSource

    /** New chat; `session.create`. */
    data object New : ChatSource
}
