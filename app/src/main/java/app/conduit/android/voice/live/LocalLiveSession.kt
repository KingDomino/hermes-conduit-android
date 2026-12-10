package app.conduit.android.voice.live

import app.conduit.android.data.tr
import app.conduit.android.data.trf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.util.Base64

/**
 * One Local Live call through the Hermes host's relay to the user's own speech server. Ported from
 * iOS `LocalLiveSession` (`Shared/LocalLive/LocalLiveSession.swift`), Hermes-turns mode only.
 *
 * The first frame is the session update (turn detection that answers on its own, PCM both ways). Once
 * the server confirms it, a readiness check has the server ask for a reply the way every turn does; the
 * call is ready when that ask reaches this socket as a turn, so it shows connecting until the whole path
 * works (the server warmed up, its model address pointed at this profile's plugin). The server listens,
 * decides when the user finished, and speaks the answer; the answer itself comes from Hermes, as the
 * `conduit.turn` frames the plugin sends on this socket ([Listener.onTurn]), which the call answers with
 * [sendTurnDelta] and [sendTurnDone].
 *
 * One connection at a time: each has its own [GrokLiveAdapter] (the server speaks the OpenAI Realtime
 * dialect Grok Live's protocol reads) and its own identity, so a stale socket's callbacks are ignored.
 *
 * Not built or run: written without an Android SDK.
 *
 * Not ported: agent mode (Live > Local: `conduit.agent`/`conduit.tool.*` frames, the fast model's
 * setup, the greeting setting, and the asked-turn queue that goes with them), the call trace, the
 * Watch's audio bridge, and `LocalLiveProtocol`'s readFailed half.
 */
class LocalLiveSession(
    private val scope: CoroutineScope,
    /** Opens one relay connection with a dashboard ticket (the app's `openLocalLiveRelay`). */
    private val openSocket: suspend (WebSocketListener) -> WebSocket?,
    private val listener: Listener,
) {
    interface Listener {
        /** Main thread: one decoded server event. */
        fun onEvent(event: GeminiLiveProtocol.ServerEvent)

        /** Main thread: the call is set up, checked and ready for audio. */
        fun onReady()

        /** Main thread: a running call's connection dropped and a new one is being opened. */
        fun onReconnecting()

        /** Main thread: the call can't go on; [message] is user-facing. */
        fun onFailed(message: String)

        /** Main thread: the speech server wants the reply to [text], as Hermes' turn [turnId]. */
        fun onTurn(turnId: String, text: String)

        /** Main thread: the server moved on from [turnId]; its reply is no longer wanted. */
        fun onTurnCancel(turnId: String)

        /** Main thread: the connection the open turns came on ended. */
        fun onTurnsDropped()
    }

    /** One relay connection and the state only it owns. */
    private class Connection(val attempt: Int, val adapter: GrokLiveAdapter) {
        @Volatile var socket: WebSocket? = null

        /** Set up and past the readiness check. */
        @Volatile var ready = false

        /** Still waiting for the server's `session.updated`. */
        @Volatile var awaitingSetup = true
        @Volatile var close: LiveServerClose? = null
        @Volatile var closed = false
    }

    /** The readiness check still waiting for its turn, and the words it asked with. */
    private class Readiness(val connection: Connection, val marker: String)

    private val lock = Any()

    /** The connection's capture, upsampled as one 16 kHz → 24 kHz stream. */
    private val upsampler = GrokInputUpsampler()

    /** The connection frames go out on and come in from; only its own callbacks may touch it. */
    @Volatile private var active: Connection? = null
    private var connectJob: Job? = null
    private var keepaliveJob: Job? = null
    private var setupJob: Job? = null
    private var readinessJob: Job? = null
    private var readinessClearJob: Job? = null
    @Volatile private var stopped = false

    private var readiness: Readiness? = null

    /** The check's own response hasn't finished: its events aren't the call's. */
    @Volatile private var readinessResponseOpen = false

    /** Words of this call's checks: an ask for one that comes after the call went ready gets nothing. */
    private val answeredMarkers = mutableSetOf<String>()

    /** Turns the plugin opened on the current connection: only those can be answered there. */
    private val openTurns = mutableSetOf<String>()

    private var lastClose: LiveServerClose? = null

    val isOpen: Boolean get() = active?.ready == true

    fun start() {
        stopped = false
        answeredMarkers.clear()
        lastClose = null
        connect(attempt = 0)
    }

    fun stop() {
        stopped = true
        connectJob?.cancel(); connectJob = null
        keepaliveJob?.cancel(); keepaliveJob = null
        setupJob?.cancel(); setupJob = null
        readinessJob?.cancel(); readinessJob = null
        readinessClearJob?.cancel(); readinessClearJob = null
        synchronized(lock) {
            active?.socket?.close(NORMAL_CLOSURE, null)
            active = null
        }
    }

    // --- microphone and controls ---

    /** One microphone chunk (16 kHz PCM16), upsampled and sent; dropped when the connection is behind. */
    fun sendAudio(pcm16: ByteArray) {
        val connection = synchronized(lock) { active } ?: return
        if (!connection.ready) return
        val socket = connection.socket ?: return
        // Past this much queued audio a new chunk is dropped, not played late (as GeminiLiveSession does).
        if (socket.queueSize() > GeminiLiveSession.MAX_QUEUED_AUDIO_BYTES) return
        val audio = Base64.getEncoder().encodeToString(upsampler.upsample(pcm16))
        socket.send(LocalLiveProtocol.encode(JSONObject().put("type", "input_audio_buffer.append").put("audio", audio)))
    }

    /**
     * Ends a muted utterance: 0.8 s of 24 kHz silence, the Grok adapter's own SILENCE, which is
     * longer than the server's turn detector needs.
     */
    fun sendSilenceEnd() {
        val socket = readySocket() ?: return
        socket.send(LocalLiveProtocol.encode(JSONObject().put("type", "input_audio_buffer.append").put("audio", SILENCE)))
    }

    /** The user stopped the reply on the phone: the server stops it too. */
    fun cancelResponse() {
        val socket = readySocket() ?: return
        socket.send(LocalLiveProtocol.encode(LocalLiveProtocol.responseCancel()))
    }

    /** Part of the reply to the plugin's turn [turnId], in pieces the plugin takes whole. */
    fun sendTurnDelta(turnId: String, text: String) {
        if (!synchronized(lock) { turnId in openTurns }) return
        val socket = synchronized(lock) { active }?.socket ?: return
        for (chunk in LocalLiveProtocol.deltaChunks(text)) {
            socket.send(LocalLiveProtocol.encode(LocalLiveProtocol.turnDelta(turnId, chunk)))
        }
    }

    /** The reply to [turnId] is complete. */
    fun sendTurnDone(turnId: String) {
        if (!synchronized(lock) { openTurns.remove(turnId) }) return
        val socket = synchronized(lock) { active }?.socket ?: return
        socket.send(LocalLiveProtocol.encode(LocalLiveProtocol.turnDone(turnId)))
    }

    private fun readySocket(): WebSocket? {
        val connection = synchronized(lock) { active } ?: return null
        return if (connection.ready) connection.socket else null
    }

    // --- connection ---

    private fun connect(attempt: Int) {
        if (stopped) return
        connectJob?.cancel()
        connectJob = scope.launch {
            val connection = Connection(attempt, GrokLiveAdapter())
            val socketListener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    // The session update goes first: the server's turn detection and PCM rates.
                    webSocket.send(LocalLiveProtocol.encode(LocalLiveProtocol.sessionUpdate()))
                }

                override fun onMessage(webSocket: WebSocket, text: String) = received(connection, text)

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) = received(connection, bytes.utf8())

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    connection.close = LiveServerClose(code, reason)
                    webSocket.close(NORMAL_CLOSURE, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (connection.close == null) connection.close = LiveServerClose(code, reason)
                    connection.closed = true
                    connectionFailed(connection)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    // A refused upgrade surfaces here with the HTTP status.
                    if (connection.close == null && response != null) {
                        connection.close = LiveServerClose(response.code, response.message, isHttpStatus = true)
                    }
                    connection.closed = true
                    connectionFailed(connection)
                }
            }
            val socket = try {
                openSocket(socketListener)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (socket == null) {
                if (stopped) return@launch
                retry(connection)
                return@launch
            }
            if (stopped) {
                socket.close(NORMAL_CLOSURE, null)
                return@launch
            }
            connection.socket = socket
            upsampler.reset()
            synchronized(lock) { active = connection }
            // It may have failed before it became this session's connection.
            if (connection.closed) {
                connectionFailed(connection)
                return@launch
            }
            armSetupTimeout(connection)
            startKeepalive(connection)
        }
    }

    /** A server that neither confirms the session nor closes would leave the call connecting forever. */
    private fun armSetupTimeout(connection: Connection) {
        setupJob?.cancel()
        setupJob = scope.launch {
            delay(SETUP_TIMEOUT_MS)
            if (!connection.awaitingSetup) return@launch
            if (synchronized(lock) { active } !== connection) return@launch
            connectionFailed(connection)
        }
    }

    private fun startKeepalive(connection: Connection) {
        keepaliveJob?.cancel()
        keepaliveJob = scope.launch {
            while (true) {
                delay(LocalLiveProtocol.KEEPALIVE_INTERVAL_MS)
                if (stopped || synchronized(lock) { active } !== connection) return@launch
                connection.socket?.send(LocalLiveProtocol.encode(LocalLiveProtocol.keepalive()))
            }
        }
    }

    private fun connectionFailed(connection: Connection, close: LiveServerClose? = connection.close) {
        if (stopped) return
        synchronized(lock) { if (active !== connection) return }
        if (close != null) lastClose = close
        if (close != null && close.isRefusal) {
            fail(refusalMessage(close))
            return
        }
        val wasReady = connection.ready
        synchronized(lock) { active = null }
        connection.socket?.close(NORMAL_CLOSURE, null)
        setupJob?.cancel(); setupJob = null
        keepaliveJob?.cancel(); keepaliveJob = null
        readinessJob?.cancel(); readinessJob = null
        readinessClearJob?.cancel(); readinessClearJob = null
        readiness = null
        readinessResponseOpen = false
        upsampler.reset()
        dropTurns()
        if (wasReady) {
            // A running call dropped: connect again, fresh.
            post { listener.onReconnecting() }
            connect(attempt = 0)
            return
        }
        retry(connection)
    }

    private fun retry(connection: Connection) {
        // iOS `maximumReconnectAttempts`: three more tries after this one.
        val next = connection.attempt + 1
        if (next > MAX_RECONNECT_ATTEMPTS) {
            val last = lastClose
            fail(
                if (last != null) trf("Couldn't connect to your speech server: %s", last.summary)
                else tr("Couldn't connect to your speech server."),
            )
            return
        }
        scope.launch {
            delay(RECONNECT_DELAY_MS * next)
            if (stopped) return@launch
            connect(next)
        }
    }

    private fun dropTurns() {
        val hadTurns = synchronized(lock) { openTurns.isNotEmpty() }
        synchronized(lock) { openTurns.clear() }
        if (hadTurns) post { listener.onTurnsDropped() }
    }

    // --- inbound ---

    private fun received(connection: Connection, text: String) {
        if (stopped) return
        synchronized(lock) { if (active !== connection) return }
        when (val inbound = LocalLiveProtocol.inbound(text)) {
            is LocalLiveProtocol.Inbound.Turn -> handleTurn(connection, inbound.frame)
            is LocalLiveProtocol.Inbound.Server -> handleServer(connection, inbound)
        }
    }

    private fun handleTurn(connection: Connection, frame: LocalLiveProtocol.TurnFrame) {
        when (frame) {
            is LocalLiveProtocol.TurnFrame.Turn -> {
                val turnId = frame.id
                synchronized(lock) { openTurns += turnId }
                val check = synchronized(lock) { readiness }
                if (check != null && check.connection === connection) {
                    // The check's ask: answered with nothing so the server says nothing. No greeting:
                    // this app has no greeting setting (iOS speaks one here).
                    val isCheck = frame.text.trim() == check.marker
                    sendTurnDone(turnId)
                    if (isCheck) becomeReady()
                    return
                }
                if (synchronized(lock) { frame.text.trim() in answeredMarkers }) {
                    // A late ask for a check already answered here: never a Hermes turn.
                    sendTurnDone(turnId)
                    return
                }
                // The server asks for a new reply only once the check's response is over.
                readinessResponseOpen = false
                post { listener.onTurn(turnId, frame.text) }
            }
            is LocalLiveProtocol.TurnFrame.Cancel -> {
                val wasOpen = synchronized(lock) { openTurns.remove(frame.id) }
                if (wasOpen) post { listener.onTurnCancel(frame.id) }
            }
        }
    }

    private fun handleServer(connection: Connection, server: LocalLiveProtocol.Inbound.Server) {
        // Stopped first, so no audio already queued plays on; the check's own response is said by no one.
        if (server.stopsPlayback && !readinessResponseOpen) {
            post { listener.onEvent(GeminiLiveProtocol.ServerEvent.Interrupted) }
        }
        val mapped = try {
            connection.adapter.inbound(server.text)
        } catch (e: LiveWireException) {
            refused(connection, e)
            return
        }
        // The adapter only adds a reply for an asked turn (a response.create), which a turn-driven
        // call never makes, so nothing is owed back to the server here.
        for (event in mapped.events) deliver(connection, event)
    }

    private fun deliver(connection: Connection, event: GeminiLiveProtocol.ServerEvent) {
        when (event) {
            GeminiLiveProtocol.ServerEvent.SetupComplete -> {
                if (!connection.awaitingSetup) return
                connection.awaitingSetup = false
                setupJob?.cancel(); setupJob = null
                lastClose = null
                startReadinessCheck(connection)
            }
            is GeminiLiveProtocol.ServerEvent.Audio ->
                if (!readinessResponseOpen) post { listener.onEvent(event) }
            is GeminiLiveProtocol.ServerEvent.OutputTranscription ->
                if (!readinessResponseOpen) post { listener.onEvent(event) }
            GeminiLiveProtocol.ServerEvent.TurnComplete -> {
                if (readinessResponseOpen) {
                    // The check's response ended without its ask reaching this call: the server's
                    // model address isn't this profile's plugin. (After becomeReady cleared the check,
                    // this only clears the flag.)
                    readinessResponseOpen = false
                    val check = synchronized(lock) { readiness }
                    if (check != null && check.connection === connection) {
                        fail(tr(LocalLiveProtocol.ANSWERED_WITHOUT_HERMES_REASON))
                    }
                } else {
                    post { listener.onEvent(event) }
                }
            }
            else -> post { listener.onEvent(event) }
        }
    }

    /** The Grok adapter's `LiveWireException`: before setup the server refused the session. */
    private fun refused(connection: Connection, e: LiveWireException) {
        val detail = e.detail?.lineSequence()?.firstOrNull()?.trim().orEmpty().let {
            if (it.length > 300) it.take(300) + "…" else it
        }
        when {
            connection.awaitingSetup -> fail(
                if (detail.isEmpty()) tr("Your speech server refused the call.")
                else trf("Your speech server refused the call: %s", detail),
            )
            // A server that can't take the readiness check can't say it's ready: the call goes ready.
            synchronized(lock) { readiness }?.connection === connection -> becomeReady()
            // Once ready, a refused request isn't the call's concern.
            else -> Unit
        }
    }

    // --- readiness ---

    private fun startReadinessCheck(connection: Connection) {
        val marker = LocalLiveProtocol.readinessMarker()
        synchronized(lock) {
            readiness = Readiness(connection, marker)
            // However late the ask comes, even after an error let the call go ready, it never
            // reaches Hermes.
            answeredMarkers += marker
        }
        readinessResponseOpen = true
        connection.socket?.send(LocalLiveProtocol.encode(LocalLiveProtocol.readinessCheck(marker)))
        readinessJob?.cancel()
        readinessJob = scope.launch {
            delay(LocalLiveProtocol.READINESS_TIMEOUT_MS)
            val check = synchronized(lock) { readiness }
            if (check == null || check.connection !== connection) return@launch
            fail(tr(LocalLiveProtocol.READINESS_TIMED_OUT_REASON))
        }
    }

    private fun becomeReady() {
        synchronized(lock) { readiness = null }
        readinessJob?.cancel(); readinessJob = null
        val connection = synchronized(lock) { active }
        if (readinessResponseOpen) {
            // The check's response ends right after its empty answer; a server that never says so
            // mustn't hide the call's own replies.
            readinessClearJob?.cancel()
            readinessClearJob = scope.launch {
                delay(READINESS_RESPONSE_CLEAR_MS)
                if (synchronized(lock) { active } === connection) readinessResponseOpen = false
            }
        }
        if (connection != null) connection.ready = true
        post { listener.onReady() }
    }

    private fun refusalMessage(close: LiveServerClose): String =
        if (close.isHttpStatus && close.code == 404) {
            tr(LocalLiveProtocol.PLUGIN_MISSING_REASON)
        } else {
            trf("Your speech server refused the call: %s", close.summary)
        }

    private fun fail(message: String) {
        if (stopped) return
        post { listener.onFailed(message) }
        stop()
    }

    private fun post(block: () -> Unit) {
        scope.launch { block() }
    }

    companion object {
        const val NORMAL_CLOSURE = 1000

        /** iOS `maximumReconnectAttempts`. */
        const val MAX_RECONNECT_ATTEMPTS = 3

        /** iOS reconnect spacing for the first attempts. */
        const val RECONNECT_DELAY_MS = 800L

        /** iOS `setupTimeout`. */
        const val SETUP_TIMEOUT_MS = 15_000L

        /** How long the check's own response may keep the call's replies back (iOS `becomeReady`). */
        const val READINESS_RESPONSE_CLEAR_MS = 5_000L

        /** 0.8 s of 24 kHz PCM16 silence: longer than the turn detector's silence window. */
        private val SILENCE: String =
            Base64.getEncoder().encodeToString(ByteArray((LocalLiveProtocol.SAMPLE_RATE * 0.8).toInt() * 2))
    }
}
