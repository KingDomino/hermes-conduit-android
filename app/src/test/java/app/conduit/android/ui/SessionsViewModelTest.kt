package app.conduit.android.ui

import app.conduit.android.data.Credentials
import app.conduit.android.data.InMemoryCredentialStore
import app.conduit.android.data.SessionManagement
import app.conduit.android.data.SessionsFilter
import app.conduit.android.net.AuthMode
import app.conduit.android.net.DashboardHttpException
import app.conduit.android.net.RpcSocketClosedException
import app.conduit.android.net.SocketState
import app.conduit.android.proto.Parse
import app.conduit.android.proto.SessionSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Plan 2, task 2.2: the Chats list's chat management, over the recorded fixture list. */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val store = InMemoryCredentialStore().apply {
        save(Credentials(baseUrl = "https://dash.example", mode = AuthMode.Token("t"), profile = "default"))
    }

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After fun tearDown() {
        Dispatchers.resetMain()
    }

    /** The recorded `session.list` rows (`fixtures/plan2/session_list.json`). */
    private fun fixtureSessions(): List<SessionSummary> {
        val text = javaClass.classLoader!!.getResource("fixtures/plan2/session_list.json")!!.readText()
        return Parse.sessions(Json.parseToJsonElement(text))
    }

    /** The list's rows once the cron runs are split off (iOS `V2ChatsView.swift:242-289`). */
    private fun chatCount(rows: List<SessionSummary>) = rows.count { !SessionManagement.isCron(it) }

    private fun connection(rows: List<SessionSummary> = fixtureSessions()): FakeConnection =
        FakeConnection().apply {
            sessionsResult = rows
            saved = store.load()
        }

    // --- listing ---

    @Test
    fun `loads the recorded list with no pins and reads the done marks`() = runTest {
        val rows = fixtureSessions()
        val conn = connection(rows)
        val vm = SessionsViewModel(conn, store)
        advanceUntilIdle()

        assertEquals(chatCount(rows), vm.state.value.sessions.size)
        assertEquals(emptyList<SessionSummary>(), vm.state.value.pinned)
        assertEquals(rows.filterNot { SessionManagement.isCron(it) }, vm.state.value.recent)
        assertEquals(SessionsFilter.All, vm.state.value.filter)
        assertEquals(listOf("default"), conn.doneIdsCalls)
    }

    @Test
    fun `a failed profile switch keeps the saved profile`() = runTest {
        // The store flips only once the new sign-in works: a refusal must
        // not strand the app signed in (on reconnect) under a profile whose
        // sign-in just failed, with the header and the list disagreeing.
        val conn = FakeConnection(signInError = RuntimeException("refused")).apply {
            sessionsResult = fixtureSessions()
            saved = store.load()
        }
        val vm = SessionsViewModel(conn, store)
        advanceUntilIdle()

        vm.switchProfile("conduit-chan")
        advanceUntilIdle()

        assertEquals("default", store.load()?.profile)
        assertEquals("default", vm.state.value.currentProfile)
        assertNotNull(vm.state.value.error)
    }

    @Test
    fun `a successful profile switch saves the new profile`() = runTest {
        val conn = connection()
        val vm = SessionsViewModel(conn, store)
        advanceUntilIdle()

        vm.switchProfile("conduit-chan")
        advanceUntilIdle()

        assertEquals("conduit-chan", store.load()?.profile)
        assertEquals("conduit-chan", vm.state.value.currentProfile)
    }

    // --- pin / unpin ---

    @Test
    fun `pinning moves a chat into the pinned section, newest pin on top`() = runTest {
        val rows = fixtureSessions()
        val first = rows[1]
        val second = rows[4]
        val conn = connection(rows)
        val vm = SessionsViewModel(conn, store)
        advanceUntilIdle()

        vm.togglePin(first)
        advanceUntilIdle()
        assertEquals(listOf(first.id), vm.state.value.pinnedIds)
        assertEquals(listOf(first), vm.state.value.pinned)
        assertFalse(vm.state.value.recent.contains(first))
        assertEquals(FakeConnection.PinCall(first.id, true, "default"), conn.pinCalls.last())

        vm.togglePin(second)
        advanceUntilIdle()
        assertEquals(listOf(second.id, first.id), vm.state.value.pinnedIds)
        assertEquals(listOf(second, first), vm.state.value.pinned)
    }

    @Test
    fun `unpinning puts a chat back into recent and leaves the pinned order`() = runTest {
        val rows = fixtureSessions()
        val a = rows[0]
        val b = rows[2]
        val conn = connection(rows)
        val vm = SessionsViewModel(conn, store)
        advanceUntilIdle()

        vm.togglePin(a)
        vm.togglePin(b)
        advanceUntilIdle()
        assertEquals(listOf(b.id, a.id), vm.state.value.pinnedIds)

        vm.togglePin(a)
        advanceUntilIdle()
        assertEquals(listOf(b.id), vm.state.value.pinnedIds)
        assertTrue(vm.state.value.recent.contains(a))
        assertEquals(FakeConnection.PinCall(a.id, false, "default"), conn.pinCalls.last())
    }

    @Test
    fun `a row the host reports pinned joins the pinned section on reload`() = runTest {
        val rows = fixtureSessions()
        val hostPinned = rows[3].copy(pinned = true)
        val conn = connection(rows = listOf(hostPinned) + rows.filterNot { it.id == hostPinned.id })
        val vm = SessionsViewModel(conn, store)
        advanceUntilIdle()

        assertEquals(listOf(hostPinned.id), vm.state.value.pinnedIds)
        assertEquals(hostPinned.id, vm.state.value.pinned.single().id)
    }

    @Test
    fun `reorder pinned chats keeps the users order`() = runTest {
        val rows = fixtureSessions()
        val a = rows[0]
        val b = rows[1]
        val c = rows[2]
        val vm = SessionsViewModel(connection(rows), store)
        advanceUntilIdle()
        vm.togglePin(a)
        vm.togglePin(b)
        vm.togglePin(c)
        advanceUntilIdle()
        // Each new pin goes on top.
        assertEquals(listOf(c.id, b.id, a.id), vm.state.value.pinnedIds)

        vm.movePinned(2, 0)
        assertEquals(listOf(a.id, c.id, b.id), vm.state.value.pinnedIds)
        assertEquals(listOf(a, c, b), vm.state.value.pinned)
    }

    @Test
    fun `reorder pinned chats lists every pin even under a filter`() = runTest {
        val rows = fixtureSessions()
        val a = rows[0]
        val b = rows[1]
        val conn = connection(rows).apply { doneIdsResult = setOf(b.id) }
        val vm = SessionsViewModel(conn, store)
        advanceUntilIdle()
        vm.togglePin(a)
        vm.togglePin(b)
        advanceUntilIdle()

        vm.setFilter(SessionsFilter.Done)
        // The filter shows the done pin only; the reorder sheet still holds both.
        assertEquals(listOf(b.id, a.id), vm.state.value.pinnedIds)
        assertEquals(listOf(b), vm.state.value.pinned)
        assertEquals(listOf(b, a), vm.state.value.pinnedAll)

        vm.movePinned(1, 0)
        assertEquals(listOf(a.id, b.id), vm.state.value.pinnedIds)
        assertEquals(listOf(a, b), vm.state.value.pinnedAll)
    }

    // --- filters ---

    @Test
    fun `All lists the chats and leaves the cron runs to Scheduled`() = runTest {
        val rows = fixtureSessions()
        val vm = SessionsViewModel(connection(rows), store)
        advanceUntilIdle()

        assertEquals(chatCount(rows), vm.state.value.sessions.size)
        assertTrue(vm.state.value.sessions.none { SessionManagement.isCron(it) })

        vm.setFilter(SessionsFilter.Scheduled)
        val runs = vm.state.value.sessions
        assertEquals(rows.count { SessionManagement.isCron(it) }, runs.size)
        assertTrue(runs.all { SessionManagement.isCron(it) })
    }

    @Test
    fun `a pinned cron run joins All and the pinned section`() = runTest {
        val chat = fixtureSessions().first { !SessionManagement.isCron(it) }
        val run = fixtureSessions().first { SessionManagement.isCron(it) }.copy(id = "pinned-run", pinned = true)
        val vm = SessionsViewModel(connection(listOf(chat, run)), store)
        advanceUntilIdle()

        assertEquals(listOf("pinned-run", chat.id), vm.state.value.sessions.map { it.id })
        assertEquals(listOf("pinned-run"), vm.state.value.pinned.map { it.id })

        vm.setFilter(SessionsFilter.Scheduled)
        assertEquals(listOf("pinned-run"), vm.state.value.sessions.map { it.id })
    }

    @Test
    fun `in progress and done filters list the chats by their done mark`() = runTest {
        val rows = fixtureSessions()
        val done = setOf(rows[0].id, rows[5].id)
        val conn = connection(rows).apply { doneIdsResult = done }
        val vm = SessionsViewModel(conn, store)
        advanceUntilIdle()
        assertEquals(done, vm.state.value.doneIds)

        vm.setFilter(SessionsFilter.Done)
        assertEquals(setOf(rows[0].id, rows[5].id), vm.state.value.sessions.map { it.id }.toSet())
        assertEquals(2, vm.state.value.sessions.size)

        vm.setFilter(SessionsFilter.InProgress)
        assertEquals(rows.size - 2, vm.state.value.sessions.size)
        assertTrue(vm.state.value.sessions.none { it.id in done })

        vm.setFilter(SessionsFilter.All)
        assertEquals(chatCount(rows), vm.state.value.sessions.size)
    }

    // --- mark done ---

    @Test
    fun `mark done writes the plugin route and dims the chat`() = runTest {
        val rows = fixtureSessions()
        val conn = connection(rows).apply { doneWriteResult = setOf(rows[0].id) }
        val vm = SessionsViewModel(conn, store)
        advanceUntilIdle()

        vm.setDone(rows[0], done = true)
        advanceUntilIdle()

        assertEquals(
            FakeConnection.DoneCall(listOf(rows[0].id), true, "default"),
            conn.doneWriteCalls.single(),
        )
        assertTrue(vm.state.value.doneIds.contains(rows[0].id))
    }

    @Test
    fun `a refused done mark is put back`() = runTest {
        val rows = fixtureSessions()
        val conn = connection(rows).apply { doneWriteError = java.io.IOException("refused") }
        val vm = SessionsViewModel(conn, store)
        advanceUntilIdle()

        vm.setDone(rows[0], done = true)
        advanceUntilIdle()

        assertFalse(vm.state.value.doneIds.contains(rows[0].id))
    }

    // --- rename ---

    @Test
    fun `rename calls session title and shows the title kept`() = runTest {
        val rows = fixtureSessions()
        val row = rows[2]
        val conn = connection(rows).apply { renameResult = "Renamed chat" }
        val vm = SessionsViewModel(conn, store)
        advanceUntilIdle()

        vm.rename(row, "  Renamed chat  ")
        advanceUntilIdle()

        assertEquals(row.id to "Renamed chat", conn.renameCalls.single())
        assertEquals("Renamed chat", vm.state.value.sessions.first { it.id == row.id }.title)
    }

    @Test
    fun `rename with an empty or unchanged title does nothing`() = runTest {
        val rows = fixtureSessions()
        val row = rows[1]
        val conn = connection(rows)
        val vm = SessionsViewModel(conn, store)
        advanceUntilIdle()

        vm.rename(row, "   ")
        vm.rename(row, row.title)
        advanceUntilIdle()

        assertTrue(conn.renameCalls.isEmpty())
    }

    // --- archive / delete ---

    @Test
    fun `archive calls the patch and takes the chat out of the list`() = runTest {
        val rows = fixtureSessions()
        val row = rows[0]
        val conn = connection(rows)
        val vm = SessionsViewModel(conn, store)
        advanceUntilIdle()
        vm.togglePin(row)
        advanceUntilIdle()

        vm.archive(row)
        advanceUntilIdle()

        assertEquals(FakeConnection.ArchiveCall(row.id, true, "default"), conn.archiveCalls.single())
        assertFalse(vm.state.value.sessions.any { it.id == row.id })
        assertFalse(vm.state.value.pinnedIds.contains(row.id))
    }

    @Test
    fun `delete calls the delete route and takes the chat out of the list`() = runTest {
        val rows = fixtureSessions()
        val row = rows[3]
        val conn = connection(rows)
        val vm = SessionsViewModel(conn, store)
        advanceUntilIdle()

        vm.delete(row)
        advanceUntilIdle()

        assertEquals(row.id to "default", conn.deleteCalls.single())
        assertFalse(vm.state.value.sessions.any { it.id == row.id })
    }

    // --- reconnecting before the first listing ---

    @Test
    fun `a saved sign-in waits for its socket, then lists sessions profiles and Done marks`() = runTest {
        val rows = fixtureSessions()
        val done = setOf(rows[0].id)
        val conn = connection(rows).apply {
            // Reopening the app: resumeSaved has not opened the socket yet.
            state.value = SocketState.Closed
            sessionsError = RpcSocketClosedException("socket is not open")
            doneIdsResult = done
        }
        val vm = SessionsViewModel(conn, store)
        advanceUntilIdle()

        // Still connecting: no listing attempted, no error, no "No Sessions".
        assertEquals(0, conn.sessionsCalls)
        assertNull(vm.state.value.error)
        assertTrue(vm.state.value.loading)
        assertEquals(emptyList<SessionSummary>(), vm.state.value.sessions)

        // The reconnect opens the socket and announces itself.
        conn.sessionsError = null
        conn.state.value = SocketState.Open
        conn.emitReconnected()
        advanceUntilIdle()

        assertEquals(chatCount(rows), vm.state.value.sessions.size)
        assertEquals(listOf("default"), vm.state.value.profiles)
        assertEquals(done, vm.state.value.doneIds)
        assertEquals(listOf("default"), conn.doneIdsCalls)
        assertFalse(vm.state.value.loading)
        assertNull(vm.state.value.error)
    }

    @Test
    fun `a reconnect refreshes the list with the Done marks`() = runTest {
        val rows = fixtureSessions()
        val conn = connection(rows)
        val vm = SessionsViewModel(conn, store)
        advanceUntilIdle()
        assertEquals(chatCount(rows), vm.state.value.sessions.size)

        val after = rows.take(2)
        conn.sessionsResult = after
        conn.doneIdsResult = setOf(after[0].id)
        conn.emitReconnected()
        advanceUntilIdle()

        assertEquals(after, vm.state.value.sessions)
        assertEquals(setOf(after[0].id), vm.state.value.doneIds)
        assertEquals(2, conn.doneIdsCalls.size)
    }

    @Test
    fun `a refresh while the socket is still closed is not shown as an error`() = runTest {
        val rows = fixtureSessions()
        val conn = connection(rows).apply {
            state.value = SocketState.Closed
            sessionsError = RpcSocketClosedException("socket is not open")
        }
        val vm = SessionsViewModel(conn, store)
        advanceUntilIdle()

        vm.refresh()
        advanceUntilIdle()

        assertNull(vm.state.value.error)
        assertTrue(vm.state.value.loading)
        assertFalse(vm.state.value.refreshing)

        conn.sessionsError = null
        conn.state.value = SocketState.Open
        conn.emitReconnected()
        advanceUntilIdle()
        assertEquals(chatCount(rows), vm.state.value.sessions.size)
        assertFalse(vm.state.value.loading)
    }

    // --- Review Focus 2 ---

    @Test
    fun `mutateMissingSessionShowsError`() = runTest {
        val rows = fixtureSessions()
        val gone = rows[1]
        val conn = connection(rows).apply { deleteError = DashboardHttpException(404, "not_found") }
        val vm = SessionsViewModel(conn, store)
        advanceUntilIdle()
        val readsBefore = conn.sessionsCalls

        vm.delete(gone)
        advanceUntilIdle()

        val error = vm.state.value.error
        assertNotNull(error)
        assertTrue(error!!.startsWith("Could not delete this conversation:"))
        // The list refreshed (and the error survived it), so a chat deleted
        // elsewhere leaves the screen instead of crashing.
        assertTrue(conn.sessionsCalls > readsBefore)
        assertEquals(chatCount(rows), vm.state.value.sessions.size)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun `archive of a chat archived elsewhere shows the reason and keeps the row`() = runTest {
        val rows = fixtureSessions()
        val gone = rows[2]
        val conn = connection(rows).apply {
            archiveError = DashboardHttpException(403, "permission_denied")
        }
        val vm = SessionsViewModel(conn, store)
        advanceUntilIdle()

        vm.archive(gone)
        advanceUntilIdle()

        assertEquals(
            "Could not archive this conversation: Hermes only lets the computer it runs on change this older chat. Change it there instead.",
            vm.state.value.error,
        )
        assertTrue(vm.state.value.sessions.any { it.id == gone.id })
        assertFalse(vm.state.value.loading)
    }
}
