package app.conduit.android.ui

import app.conduit.android.data.ChatIds
import app.conduit.android.data.Credentials
import app.conduit.android.net.AuthMode
import app.conduit.android.net.DashboardHttpException
import app.conduit.android.proto.SessionSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Plan 2, task 2.2: the chat's ⋯ menu (V2ConversationScreen + SessionActionMenuItems). */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatManagementTest {

    private val dispatcher = StandardTestDispatcher()
    private val stored = "20261201_144719_e8aa35"
    private val live = "db7b85c7"
    private val ids = ChatIds(live = live, stored = stored)

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        HeldSends.clear()
    }

    @After fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun connection(row: SessionSummary = row()): FakeConnection = FakeConnection().apply {
        saved = Credentials(baseUrl = "https://dash.example", mode = AuthMode.Token("t"), profile = "default")
        sessionsResult = listOf(row)
    }

    private fun row(
        title: String = "Plan2TestChat",
        pinned: Boolean = false,
    ) = SessionSummary(
        id = stored,
        title = title,
        preview = "pong",
        updatedAt = 1796107639.0,
        profile = null,
        archived = false,
        pinned = pinned,
    )

    @Test
    fun `the menu reads the chats title, pin and done mark from the list`() = runTest {
        val conn = connection(row(pinned = true)).apply { doneIdsResult = setOf(stored) }
        val vm = ChatViewModel(conn, ids)
        advanceUntilIdle()

        assertEquals("Plan2TestChat", vm.title.value)
        assertTrue(vm.pinned.value)
        assertTrue(vm.done.value)
        assertEquals(listOf("default"), conn.doneIdsCalls)
    }

    @Test
    fun `rename calls session title with the live id and shows the title kept`() = runTest {
        val conn = connection().apply { renameResult = "Kept title" }
        val vm = ChatViewModel(conn, ids)
        advanceUntilIdle()

        vm.rename("  Kept title ")
        advanceUntilIdle()

        assertEquals(live to "Kept title", conn.renameCalls.single())
        assertEquals("Kept title", vm.title.value)
    }

    @Test
    fun `rename failure says so under the composer`() = runTest {
        val conn = connection().apply {
            renameError = DashboardHttpException(404, "not_found")
        }
        val vm = ChatViewModel(conn, ids)
        advanceUntilIdle()

        vm.rename("Another title")
        advanceUntilIdle()

        val error = vm.state.value.error
        assertNotNull(error)
        assertTrue(error!!.startsWith("Could not rename this conversation:"))
    }

    @Test
    fun `pin and unpin call the session patch`() = runTest {
        val conn = connection()
        val vm = ChatViewModel(conn, ids)
        advanceUntilIdle()

        vm.togglePin()
        advanceUntilIdle()
        assertTrue(vm.pinned.value)
        assertEquals(FakeConnection.PinCall(stored, true, "default"), conn.pinCalls.single())

        vm.togglePin()
        advanceUntilIdle()
        assertFalse(vm.pinned.value)
        assertEquals(FakeConnection.PinCall(stored, false, "default"), conn.pinCalls.last())
    }

    @Test
    fun `a refused pin stays on the phone and says why`() = runTest {
        val conn = connection().apply { pinError = DashboardHttpException(404, "not_found") }
        val vm = ChatViewModel(conn, ids)
        advanceUntilIdle()

        vm.togglePin()
        advanceUntilIdle()

        assertTrue(vm.pinned.value)
        assertTrue(vm.state.value.error!!.startsWith("Pinned on this phone only."))
    }

    @Test
    fun `mark done calls the plugin route`() = runTest {
        val conn = connection().apply { doneWriteResult = setOf(stored) }
        val vm = ChatViewModel(conn, ids)
        advanceUntilIdle()

        vm.toggleDone()
        advanceUntilIdle()

        assertTrue(vm.done.value)
        assertEquals(FakeConnection.DoneCall(listOf(stored), true, "default"), conn.doneWriteCalls.single())
    }

    @Test
    fun `a refused done mark is put back silently`() = runTest {
        val conn = connection().apply { doneWriteError = java.io.IOException("refused") }
        val vm = ChatViewModel(conn, ids)
        advanceUntilIdle()

        vm.toggleDone()
        advanceUntilIdle()

        assertFalse(vm.done.value)
    }

    @Test
    fun `archive patches the chat and leaves it`() = runTest {
        val conn = connection()
        val vm = ChatViewModel(conn, ids)
        advanceUntilIdle()

        vm.archive()
        advanceUntilIdle()

        assertEquals(FakeConnection.ArchiveCall(stored, true, "default"), conn.archiveCalls.single())
        assertTrue(vm.closed.value)
    }

    @Test
    fun `delete removes the chat and leaves it`() = runTest {
        val conn = connection()
        val vm = ChatViewModel(conn, ids)
        advanceUntilIdle()

        vm.delete()
        advanceUntilIdle()

        assertEquals(stored to "default", conn.deleteCalls.single())
        assertTrue(vm.closed.value)
    }

    @Test
    fun `acting on a chat deleted elsewhere shows the error and stays open`() = runTest {
        val conn = connection().apply { deleteError = DashboardHttpException(404, "not_found") }
        val vm = ChatViewModel(conn, ids)
        advanceUntilIdle()

        vm.delete()
        advanceUntilIdle()

        assertFalse(vm.closed.value)
        assertTrue(vm.state.value.error!!.startsWith("Could not delete this conversation:"))
    }

    @Test
    fun `refresh conversation resumes again`() = runTest {
        val conn = connection()
        val vm = ChatViewModel(conn, ids)
        advanceUntilIdle()

        vm.refresh()
        advanceUntilIdle()

        assertEquals(listOf(stored), conn.resumeCalls)
    }
}
