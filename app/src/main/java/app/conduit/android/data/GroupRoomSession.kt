package app.conduit.android.data

import app.conduit.android.data.tr
import app.conduit.android.data.trf
import app.conduit.android.net.RpcError
import app.conduit.android.proto.GroupCapabilities
import app.conduit.android.proto.GroupDriverStatus
import app.conduit.android.proto.GroupPendingApproval
import app.conduit.android.proto.GroupRoom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException
import java.util.UUID

/** What an open room shows. */
data class GroupRoomUiState(
    val room: GroupRoom,
    val rows: List<GroupRow> = emptyList(),
    val statuses: Map<String, GroupMemberStatus> = emptyMap(),
    val driver: GroupDriverStatus? = null,
    val loading: Boolean = true,
    val sending: Boolean = false,
    /** A message whose send's outcome is unknown: Retry sends it again under the same id. */
    val pendingText: String? = null,
    val error: String? = null,
    /** The room was disbanded or no longer exists: its page closes. */
    val gone: Boolean = false,
) {
    val pendingApprovals: List<GroupPendingApproval> get() = driver?.pendingApprovals.orEmpty()
    val working: Boolean get() = driver?.working == true
}

/**
 * One open room (iOS `AppState+GroupChats`: `openGroupRoom`,
 * `pollActiveRoomOnce`, `sendGroupRoomMessage`, stop, disband, approve).
 * The room log has no stream, so the screen calls [poll] every
 * [POLL_INTERVAL_MS]; no Android types, so tests drive it with a fake rpc.
 */
class GroupRoomSession(
    private val api: GroupsApi,
    initial: GroupRoom,
    private val capabilities: GroupCapabilities? = null,
    private val mintEventId: () -> String = { "conduit-${UUID.randomUUID().toString().lowercase()}" },
) {
    private val replay = GroupRoomReplay(initial.roomId)
    private val outbox = GroupRoomOutbox()
    private val _state = MutableStateFlow(GroupRoomUiState(initial))
    val state: StateFlow<GroupRoomUiState> = _state.asStateFlow()

    val canStop: Boolean get() = capabilities?.supports("groups.stop") != false
    val canApprove: Boolean get() = capabilities?.supports("groups.approve") != false
    val canRename: Boolean get() = capabilities?.supports("groups.rename") == true

    /** Reads the room's tail and status; the room opens with whatever loaded. */
    suspend fun open() {
        try {
            val (room, driver) = api.state(replay.roomId)
            if (room.isDisbanded) return close(room)
            val page = api.log(replay.roomId, 0, GroupRoomReplay.TAIL_WINDOW)
            replay.adoptInitialTail(page)
            publish(room, driver, loading = false, error = null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (isGone(e)) return close(null)
            _state.update { it.copy(loading = false, error = trf("Could not load this group chat: %s", describe(e))) }
        }
    }

    /** One poll tick: the log's delta since the cursor, then the driver status. */
    suspend fun poll() {
        try {
            val page = api.log(replay.roomId, replay.sinceSeq)
            if (replay.pageSkipsAhead(page)) {
                // A gap: rebuild from the authoritative tail rather than draw a truncated room.
                replay.replaceAll(api.log(replay.roomId, 0, GroupRoomReplay.TAIL_WINDOW))
            } else {
                replay.adopt(page)
            }
            val (room, driver) = api.state(replay.roomId)
            if (room.isDisbanded) return close(room)
            publish(room, driver, loading = false, error = _state.value.error?.takeUnless { it.startsWith("Could not load") })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // A transient failure keeps the room and tries again next tick.
            if (isGone(e)) close(null)
        }
    }

    /**
     * Sends [raw] to the room. A retry of the pending text reuses its event
     * id, so an ambiguous failure never posts a twin. Returns whether the
     * send was registered (the composer clears its draft only then).
     */
    suspend fun send(raw: String): Boolean {
        val text = raw.trim()
        val now = _state.value
        if (text.isEmpty() || now.sending || now.room.isDisbanded) return false
        if (!outbox.accepts(text)) {
            _state.update { it.copy(error = tr("Your previous message is still pending. Retry it from the room, or wait for it to deliver.")) }
            return false
        }
        val pending = outbox.beginSend(text, mintEventId)
        _state.update { it.copy(sending = true, pendingText = pending.text, error = null) }
        try {
            api.send(replay.roomId, pending.eventId, pending.text)
            outbox.accept(pending.eventId)
            _state.update { it.copy(sending = false, pendingText = null) }
            poll()
        } catch (e: CancellationException) {
            _state.update { it.copy(sending = false) }
            throw e
        } catch (e: Throwable) {
            _state.update { it.copy(sending = false, error = "Could not send: ${describe(e)}") }
        }
        return true
    }

    /** Retries the pending message under its first id. */
    suspend fun retry(): Boolean = _state.value.pendingText?.let { send(it) } ?: false

    suspend fun stop() = act("stop") {
        api.stop(replay.roomId)
        poll()
    }

    suspend fun disband(): Boolean = act("disband") { api.disband(replay.roomId) }
        .also { if (it) close(null) }

    suspend fun rename(name: String): Boolean = act("rename") {
        api.rename(replay.roomId, name.trim())
        poll()
    }

    suspend fun approve(approval: GroupPendingApproval, choice: String): Boolean {
        if (!approval.allows(choice)) return false
        return act("answer") {
            api.approve(replay.roomId, approval, choice)
            poll()
        }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    private suspend fun act(what: String, block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        _state.update { it.copy(error = "Could not $what: ${describe(e)}") }
        false
    }

    private fun publish(room: GroupRoom, driver: GroupDriverStatus?, loading: Boolean, error: String?) {
        _state.update {
            it.copy(
                room = room,
                rows = GroupTranscript.rows(replay.events, room.members),
                statuses = GroupTranscript.memberStatuses(replay.events, room.members, driver),
                driver = driver,
                loading = loading,
                error = error,
            )
        }
    }

    private fun close(room: GroupRoom?) {
        _state.update { it.copy(room = room ?: it.room, loading = false, gone = true) }
    }

    private fun isGone(e: Throwable): Boolean =
        e is RpcError && e.message.contains("not found", ignoreCase = true)

    private fun describe(e: Throwable): String = when (e) {
        is RpcError -> e.message
        is IOException -> e.message ?: "Check your connection."
        else -> e.message ?: "Something went wrong."
    }

    companion object {
        const val POLL_INTERVAL_MS = 3_000L
    }
}
