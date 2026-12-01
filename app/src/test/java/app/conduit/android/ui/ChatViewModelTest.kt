package app.conduit.android.ui

import app.conduit.android.data.ChatIds
import app.conduit.android.data.ChatState
import app.conduit.android.proto.Approval
import app.conduit.android.proto.ChatMessage
import app.conduit.android.proto.Role
import app.conduit.android.proto.StreamEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val live = "e7d5f071"
    private val stored = "20261201_102828_12a6b6"
    private val ids = ChatIds(live = live, stored = stored)

    @Before fun setUp() { Dispatchers.setMain(dispatcher) }
    @After fun tearDown() { Dispatchers.resetMain() }

    // --- seeding ---

    @Test
    fun `seeds ChatState from Resumed messages busy running streaming false`() = runTest {
        val conn = FakeConnection()
        val seed = listOf(ChatMessage(id = "1", role = Role.User, text = "hi"), ChatMessage(id = "2", role = Role.Assistant, text = "yo"))
        val vm = ChatViewModel(conn, ids, seed, initialBusy = true)
        assertEquals(seed, vm.state.value.messages)
        assertTrue(vm.state.value.busy)
        assertFalse(vm.state.value.streaming)
        assertEquals(ids, vm.ids)
    }

    @Test
    fun `open calls resume on stored and seeds from Resumed`() = runTest {
        val conn = FakeConnection()
        conn.resumeMessages = listOf(ChatMessage(id = "a", role = Role.Assistant, text = "pong"))
        conn.resumeRunning = true
        val vm = ChatViewModel.open(conn, stored)
        advanceUntilIdle()
        assertEquals(listOf(stored), conn.resumeCalls)
        assertEquals(stored, vm.ids.stored)
        assertEquals("pong", vm.state.value.messages.single().text)
        assertTrue(vm.state.value.busy)        // busy = running
        assertFalse(vm.state.value.streaming)  // streaming = false
    }

    // --- apply reducer to connection.events ---

    @Test
    fun `applies ChatReducer reduce for matching session`() = runTest {
        val conn = FakeConnection()
        val vm = ChatViewModel(conn, ids)
        advanceUntilIdle()

        conn.tryEmitEvent(StreamEvent.MessageStart(live))
        conn.tryEmitEvent(StreamEvent.MessageDelta(live, "po"))
        conn.tryEmitEvent(StreamEvent.MessageDelta(live, "ng"))
        advanceUntilIdle()
        advanceTimeBy(60); advanceUntilIdle()   // coalescing window

        assertEquals("pong", vm.state.value.messages.lastOrNull { it.role == Role.Assistant }?.text)
        assertTrue(vm.state.value.busy)
    }

    @Test
    fun `ignores events for other sessions`() = runTest {
        val conn = FakeConnection()
        val vm = ChatViewModel(conn, ids)
        advanceUntilIdle()
        val before = vm.state.value
        conn.tryEmitEvent(StreamEvent.MessageDelta("other-session", "nope"))
        advanceTimeBy(100); advanceUntilIdle()
        assertEquals(before, vm.state.value)
    }

    // --- coalescing ---

    @Test
    fun `coalescesDeltas`() = runTest {
        val conn = FakeConnection()
        val vm = ChatViewModel(conn, ids)
        val emissions = mutableListOf<ChatState>()
        val job = launch { vm.state.collect { emissions.add(it) } }
        advanceUntilIdle()
        val before = emissions.size

        // 100 deltas emitted within 50 ms
        conn.tryEmitEvent(StreamEvent.MessageStart(live))
        val pieces = (0 until 100).map { "p$it" }
        pieces.forEach { conn.tryEmitEvent(StreamEvent.MessageDelta(live, it)) }
        advanceUntilIdle()
        advanceTimeBy(60); advanceUntilIdle()

        val published = emissions.drop(before)
        assertTrue("expected <= 3 emissions, got ${published.size}", published.size <= 3)

        val finalText = vm.state.value.messages.lastOrNull { it.role == Role.Assistant }?.text.orEmpty()
        assertEquals(pieces.joinToString(""), finalText)
        job.cancel()
    }

    // --- reconnected ---

    @Test
    fun `on reconnected calls resume again for its session and REPLACES messages no duplicates`() = runTest {
        val conn = FakeConnection()
        val vm = ChatViewModel(conn, ids, listOf(ChatMessage(id = "old", role = Role.Assistant, text = "po")))  // partial "po"
        advanceUntilIdle()
        // server truth after drop:
        conn.resumeResult = app.conduit.android.data.Resumed(
            ids = ids,
            messages = listOf(
                ChatMessage(id = "u", role = Role.User, text = "hi"),
                ChatMessage(id = "a", role = Role.Assistant, text = "pong"),
            ),
            running = false,
        )
        conn.emitReconnected(); advanceUntilIdle()

        assertEquals(listOf(stored), conn.resumeCalls)          // resume(ids.stored)
        assertEquals(2, vm.state.value.messages.size)           // no duplicates
        assertEquals("pong", vm.state.value.messages.last().text)
        assertFalse(vm.state.value.streaming)
    }

    // --- sending ---

    @Test
    fun `sending clears the composer and appends the user message immediately`() = runTest {
        val conn = FakeConnection()
        val vm = ChatViewModel(conn, ids)
        advanceUntilIdle()

        vm.onComposerChange("hello world")
        vm.send("hello world")

        // immediate, before any coroutine advance:
        assertEquals("", vm.composer.value)                                  // composer cleared
        assertEquals("hello world", vm.state.value.messages.last().text)     // user message appended
        assertEquals(Role.User, vm.state.value.messages.last().role)
        assertTrue(vm.state.value.busy)

        advanceUntilIdle()
        assertEquals(listOf(live to "hello world"), conn.sendCalls)          // connection.send(live ?: stored, text)
    }

    @Test
    fun `send uses stored id when live is null`() = runTest {
        val conn = FakeConnection()
        val vm = ChatViewModel(conn, ChatIds(live = null, stored = stored))
        advanceUntilIdle()
        vm.send("hi"); advanceUntilIdle()
        assertEquals(listOf(stored to "hi"), conn.sendCalls)
    }

    @Test
    fun `send failure sets state error and keeps text in composer`() = runTest {
        val conn = FakeConnection()
        conn.sendError = RuntimeException("boom")
        val vm = ChatViewModel(conn, ids)
        advanceUntilIdle()

        vm.send("keep me"); advanceUntilIdle()

        assertEquals("keep me", vm.composer.value)   // text kept in composer
        assertTrue(vm.state.value.error != null)     // state.error set
        assertEquals("boom", vm.state.value.error)
    }

    @Test
    fun `ChatReducer userSent then connection send order`() = runTest {
        val conn = FakeConnection()
        val vm = ChatViewModel(conn, ids)
        advanceUntilIdle()
        vm.send("x"); advanceUntilIdle()
        assertEquals("x", vm.state.value.messages.last().text)
        assertEquals(listOf(live to "x"), conn.sendCalls)
    }

    // --- stop ---

    @Test
    fun `stop calls connection interrupt on live or stored`() = runTest {
        val conn = FakeConnection()
        val vm = ChatViewModel(conn, ids)
        advanceUntilIdle()
        vm.stop(); advanceUntilIdle()
        assertEquals(listOf(live), conn.interruptCalls)
    }

    // --- approvals ---

    @Test
    fun `approval buttons answer once session always deny`() = runTest {
        val conn = FakeConnection()
        val vm = ChatViewModel(conn, ids)
        advanceUntilIdle()
        val approval = Approval(sessionId = live, requestId = "r1", command = "ls", description = null)
        conn.tryEmitEvent(StreamEvent.ApprovalRequest(live, approval))
        advanceTimeBy(60); advanceUntilIdle()
        assertEquals(approval, vm.state.value.approval)

        vm.answerApproval("once"); advanceUntilIdle()
        assertEquals(listOf(approval to "once"), conn.approvalCalls)

        // exactly once/session/always/deny
        assertEquals(listOf("once", "session", "always", "deny"), vm.approvalChoices)
        assertEquals(listOf("once", "session", "always", "deny"), ChatViewModel.APPROVAL_CHOICES)
    }

    @Test
    fun `no error initially`() = runTest {
        val conn = FakeConnection()
        val vm = ChatViewModel(conn, ids)
        assertNull(vm.state.value.error)
    }
}
