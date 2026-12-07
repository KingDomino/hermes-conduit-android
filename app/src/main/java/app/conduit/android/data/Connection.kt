package app.conduit.android.data

import app.conduit.android.net.AuthError
import app.conduit.android.net.AuthMode
import app.conduit.android.net.DashboardAuth
import app.conduit.android.net.RpcSocket
import app.conduit.android.net.SocketState
import app.conduit.android.proto.Approval
import app.conduit.android.proto.ChatMessage
import app.conduit.android.proto.Parse
import app.conduit.android.proto.ReactionResult
import app.conduit.android.proto.ReactionTarget
import app.conduit.android.proto.RedirectOutcome
import app.conduit.android.proto.SessionSummary
import app.conduit.android.proto.SlashCatalog
import app.conduit.android.proto.StreamEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap

/**
 * One connection to a Hermes dashboard: sign-in, reconnect, session RPCs and
 * a parsed [StreamEvent] feed. No UI; pure Kotlin/JVM except [CredentialStore].
 *
 * @param store persistence for saved [Credentials].
 * @param http OkHttp client for REST auth + the WebSocket.
 * @param scope coroutine scope for event mapping + reconnect.
 * @param delays backoff schedule; `delays(attempt)` returns milliseconds to
 *   wait before reconnect attempt `attempt` (0-based). Default: 1,2,4,8,16,30,
 *   30,… seconds. Tests inject e.g. `{ 10 }`.
 */
/** Result of [Connection.resume]. */
data class Resumed(val ids: ChatIds, val messages: List<ChatMessage>, val running: Boolean)

class Connection(
    private val store: CredentialStore,
    private val http: OkHttpClient,
    private val scope: CoroutineScope,
    private val delays: (attempt: Int) -> Long = DEFAULT_BACKOFF,
    private val log: (String) -> Unit = {},
) {

    private val socket = RpcSocket(http, scope, log = log)

    /** Connection lifecycle. */
    val state: StateFlow<SocketState> get() = socket.state

    /** Parsed events; raw socket events mapped through [Parse.event], nulls dropped. */
    val events: SharedFlow<StreamEvent> =
        socket.events.mapNotNull { Parse.event(it) }.shareIn(scope, SharingStarted.Eagerly)

    private val _reconnected = MutableSharedFlow<Unit>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private val _lastError = MutableStateFlow<AuthError?>(null)

    /** Emitted once after each successful reconnect reopen (not on initial sign-in). */
    val reconnected: SharedFlow<Unit> = _reconnected.asSharedFlow()

    /** Last auth error (e.g. [AuthError.BadCredentials] stopping the reconnect loop); null when healthy. */
    val lastError: StateFlow<AuthError?> = _lastError.asStateFlow()

    /** Approval choices understood by the gateway. */
    val approvalChoices: List<String> get() = ChatReducer.APPROVAL_CHOICES

    // --- reconnect bookkeeping ---
    @Volatile private var signedIn = false
    @Volatile private var manualClose = false
    private val reconnecting = AtomicBoolean(false)
    @Volatile private var credentials: Credentials? = null
    @Volatile private var reconnectJob: Job? = null

    /** known chats keyed by both stored and live id -> ChatIds. */
    private val knownChats = ConcurrentHashMap<String, ChatIds>()

    // ------------------------------------------------------------------
    // sign in / out
    // ------------------------------------------------------------------

    /**
     * Connect and persist [c] on success. Reconnect loop starts while signed in.
     * @throws AuthError (e.g. [AuthError.BadCredentials], [AuthError.NotHermes],
     *   [AuthError.Network], [AuthError.Server]) on failure.
     */
    suspend fun signIn(c: Credentials) {
        log("signIn")
        manualClose = false
        _lastError.value = null
        try {
            connect(c)
        } catch (e: AuthError) {
            log("signIn failed: ${e::class.simpleName}")
            _lastError.value = e
            throw e
        }
        signedIn = true
        credentials = c
        store.save(c)
        ensureReconnectCollector()
        log("signIn ok")
    }

    /**
     * Resume a saved [Credentials] WITHOUT requiring the initial connect to
     * succeed: marks signed in, persists [c], starts the reconnect collector,
     * and launches [connect] in [scope]. A connect failure is fed to the
     * backoff reconnect loop; [AuthError.BadCredentials] stops it and sets
     * [lastError]. Used at app launch when offline.
     */
    fun resumeSaved(c: Credentials) {
        log("resumeSaved")
        manualClose = false
        _lastError.value = null
        signedIn = true
        credentials = c
        store.save(c)
        ensureReconnectCollector()
    }

    /** Stop reconnecting, close the socket, forget saved credentials. */
    fun signOut() {
        log("signOut")
        manualClose = true
        signedIn = false
        reconnecting.set(false)
        reconnectJob?.cancel()
        reconnectJob = null
        socket.close()
        store.clear()
        _lastError.value = null
    }

    /**
     * Called when the default network is lost/available: drop the socket WITHOUT
     * signing out, so the reconnect loop runs immediately (attempt 0).
     */
    fun networkChanged() {
        log("networkChanged: dropping socket")
        if (manualClose) return
        socket.close()
    }

    /** Saved credentials, if any. */
    fun savedCredentials(): Credentials? = store.load()

    // ------------------------------------------------------------------
    // session RPCs
    // ------------------------------------------------------------------

    suspend fun sessions(): List<SessionSummary> = Parse.sessions(socket.call(METHOD_SESSION_LIST))

    suspend fun profiles(): List<String> = Parse.profiles(socket.call(METHOD_PROFILES_LIST))

    /** `session.create {}` -> ChatIds(live = session_id, stored = stored_session_id). */
    suspend fun createSession(): ChatIds {
        val result = socket.call(METHOD_SESSION_CREATE, JsonObject(emptyMap()))
        val obj = result as? JsonObject ?: JsonObject(emptyMap())
        val live = stringOf(obj["session_id"])
        val stored = stringOf(obj["stored_session_id"]) ?: live ?: ""
        val ids = ChatIds(live = live, stored = stored)
        registerChat(ids)
        return ids
    }

    /**
     * `session.resume {"session_id": stored, "cols": 96, "source": "desktop"}`.
     * Result `session_id` = LIVE id, `resumed` = stored id, `running` = whether
     * a turn is in progress.
     */
    suspend fun resume(stored: String): Resumed {
        val params = buildJsonObject {
            put("session_id", stored)
            put("cols", 96)
            put("source", "desktop")
        }
        val result = socket.call(METHOD_SESSION_RESUME, params)
        val obj = result as? JsonObject ?: JsonObject(emptyMap())
        val live = stringOf(obj["session_id"])
        val storedId = stringOf(obj["resumed"]) ?: stored
        val ids = ChatIds(live = live, stored = storedId)
        registerChat(ids)
        val running = (obj["running"] as? JsonPrimitive)?.booleanOrNull ?: false
        val messages = Parse.transcript(result)
        log("resume ids=${ids.live}/${ids.stored} messages=${messages.size} running=$running")
        return Resumed(ids = ids, messages = messages, running = running)
    }

    /** `prompt.submit {session_id (LIVE), text}`. */
    suspend fun send(id: String, text: String) {
        socket.call(
            METHOD_PROMPT_SUBMIT,
            buildJsonObject {
                put("session_id", liveIdFor(id))
                put("text", text)
            },
        )
    }

    /**
     * `prompt.submit {session_id, text, queued: true}` (Queue, #842): Hermes
     * keeps the message as the next turn instead of steering the running one.
     */
    suspend fun sendQueued(id: String, text: String) {
        socket.call(
            METHOD_PROMPT_SUBMIT,
            buildJsonObject {
                put("session_id", liveIdFor(id))
                put("text", text)
                put("queued", true)
            },
        )
    }

    /** `session.redirect {session_id, text}` (Steer): Hermes rebuilds the live turn. */
    suspend fun redirect(id: String, text: String): RedirectOutcome {
        val result = socket.call(
            METHOD_SESSION_REDIRECT,
            buildJsonObject {
                put("session_id", liveIdFor(id))
                put("text", text)
            },
        )
        return Parse.redirectOutcome(result)
    }

    /**
     * `message.react {session_id, author, emoji | null, row_id | newest_role}`.
     * A null [emoji] retracts the user's reaction.
     */
    suspend fun react(id: String, target: ReactionTarget, emoji: String?): ReactionResult {
        val params = buildJsonObject {
            put("session_id", liveIdFor(id))
            put("author", "user")
            if (emoji == null) put("emoji", JsonNull) else put("emoji", emoji)
            when (target) {
                is ReactionTarget.Row -> put("row_id", target.rowId)
                is ReactionTarget.Newest -> put("newest_role", target.role)
            }
        }
        val result = socket.call(METHOD_MESSAGE_REACT, params)
        return Parse.reactionResult(result) ?: throw IllegalStateException("message.react returned no row")
    }

    /** `commands.catalog {session_id?}` -> commands + Hermes' subcommand words. */
    suspend fun slashCatalog(id: String?): SlashCatalog {
        val params = buildJsonObject {
            if (!id.isNullOrBlank()) put("session_id", liveIdFor(id))
        }
        return Parse.slashCatalog(socket.call(METHOD_COMMANDS_CATALOG, params))
    }

    /** `slash.exec {session_id, command}` (leading slash stripped) -> what it prints, if anything. */
    suspend fun slashExec(id: String, command: String): String? {
        val result = socket.call(
            METHOD_SLASH_EXEC,
            buildJsonObject {
                put("session_id", liveIdFor(id))
                put("command", command)
            },
        )
        return Parse.slashOutput(result)
    }

    /** `session.interrupt {session_id (LIVE)}`. */
    suspend fun interrupt(id: String) {
        socket.call(METHOD_SESSION_INTERRUPT, buildJsonObject { put("session_id", liveIdFor(id)) })
    }

    /** `approval.respond {session_id (LIVE), request_id, choice}`. */
    suspend fun answerApproval(a: Approval, choice: String) {
        socket.call(
            METHOD_APPROVAL_RESPOND,
            buildJsonObject {
                put("session_id", liveIdFor(a.sessionId))
                put("request_id", a.requestId)
                put("choice", choice)
            },
        )
    }

    // ------------------------------------------------------------------
    // reconnect (CHANGE C)
    // ------------------------------------------------------------------

    /**
     * Same connect as sign-in: fresh DashboardAuth, fresh loopback scrape /
     * login + ws-ticket, fresh `socket.open`. [Credentials.profile] applied.
     */
    private suspend fun connect(c: Credentials) {
        val auth = DashboardAuth(c.baseUrl, http)
        // mode = c.mode ?: Token(loopbackToken() ?: throw NotHermes); loopback scraped fresh each connect
        val mode: AuthMode = c.mode ?: AuthMode.Token(auth.loopbackToken() ?: throw AuthError.NotHermes)
        val url = auth.socketUrl(mode)
        log("connect to ${stripQuery(url)}")
        socket.profile = c.profile
        socket.open(url)
    }

    private fun ensureReconnectCollector() {
        if (reconnectJob != null) return
        reconnectJob = scope.launch {
            socket.state.collect { st ->
                log("socket state: $st")
                if (st == SocketState.Closed && signedIn && !manualClose) scheduleReconnect()
            }
        }
    }

    @Synchronized
    private fun scheduleReconnect() {
        if (reconnecting.get() || !signedIn || manualClose) return
        if (!reconnecting.compareAndSet(false, true)) return
        scope.launch {
            try {
                reconnectLoop()
            } finally {
                reconnecting.set(false)
            }
        }
    }

    /**
     * While signed in and the socket is Closed: wait `delays(attempt)`, re-run
     * the same connect (fresh token/ticket), emit [reconnected]. Backoff
     * 1,2,4,8,16,30,30… s by default. [AuthError.BadCredentials] stops the
     * loop and surfaces [lastError]; other errors are retried.
     */
    private suspend fun reconnectLoop() {
        val c = credentials ?: return
        var attempt = 0
        while (signedIn && !manualClose && socket.state.value != SocketState.Open) {
            val delayMs = delays(attempt)
            log("reconnect attempt=$attempt delayMs=$delayMs")
            delay(delayMs)
            attempt++
            if (!signedIn || manualClose) return
            try {
                connect(c)
                _lastError.value = null
                log("reconnect succeeded")
                _reconnected.tryEmit(Unit)
                return
            } catch (e: AuthError.BadCredentials) {
                log("reconnect bad credentials")
                signedIn = false
                _lastError.value = AuthError.BadCredentials
                return
            } catch (e: AuthError.NotHermes) {
                log("reconnect not a hermes dashboard")
                signedIn = false
                _lastError.value = AuthError.BadCredentials
                return
            } catch (e: AuthError) {
                log("reconnect auth error: ${e::class.simpleName}")
                _lastError.value = e
                // transient: retry with next backoff
            } catch (t: Throwable) {
                log("reconnect failure: ${t::class.simpleName}: ${t.message}")
                // socket-level failure: retry with next backoff
            }
        }
    }

    // ------------------------------------------------------------------
    // chat identity
    // ------------------------------------------------------------------

    private fun registerChat(ids: ChatIds) {
        knownChats[ids.stored] = ids
        ids.live?.let { knownChats[it] = ids }
    }

    /** Resolve a caller-supplied id (live or stored) to the LIVE id when known. */
    private fun liveIdFor(id: String): String {
        val chat = knownChats[id] ?: return id
        return chat.live ?: chat.stored
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private fun stringOf(el: JsonElement?): String? = when (el) {
        null, JsonNull -> null
        is JsonPrimitive -> el.contentOrNull?.takeIf { it.isNotBlank() }
        else -> null
    }

    companion object {
        /** Strip query string from a URL for logging (never log tickets/tokens). */
        fun stripQuery(url: String): String = url.substringBefore('?')

        /** Default backoff: 1,2,4,8,16,30,30… s in ms. */
        val DEFAULT_BACKOFF: (attempt: Int) -> Long = { attempt ->
            minOf(1000L shl attempt.coerceAtLeast(0), 30_000L)
        }

        private const val METHOD_SESSION_LIST = "session.list"
        private const val METHOD_PROFILES_LIST = "profiles.list"
        private const val METHOD_SESSION_CREATE = "session.create"
        private const val METHOD_SESSION_RESUME = "session.resume"
        private const val METHOD_PROMPT_SUBMIT = "prompt.submit"
        private const val METHOD_SESSION_INTERRUPT = "session.interrupt"
        private const val METHOD_SESSION_REDIRECT = "session.redirect"
        private const val METHOD_MESSAGE_REACT = "message.react"
        private const val METHOD_COMMANDS_CATALOG = "commands.catalog"
        private const val METHOD_SLASH_EXEC = "slash.exec"
        private const val METHOD_APPROVAL_RESPOND = "approval.respond"
    }
}
