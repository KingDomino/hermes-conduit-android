package app.conduit.android.data

import app.conduit.android.proto.Approval
import app.conduit.android.proto.ChatMessage
import app.conduit.android.proto.Parse
import app.conduit.android.proto.Role
import app.conduit.android.proto.StreamEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatReducerTest {

    private val LIVE = "e7d5f071"
    private val ids = ChatIds(live = "e7d5f071", stored = "20261201_102828_12a6b6")
    private val empty = ChatState()

    // --- helpers ---

    private fun reduce(s: ChatState, e: StreamEvent, ids: ChatIds = this.ids): ChatState =
        ChatReducer.reduce(s, ids, e)

    private fun assistant(text: String, id: String = "a1") = ChatMessage(id = id, role = Role.Assistant, text = text)

    // --- plan Task 4 base behaviors ---

    @Test
    fun `start then deltas then complete content replaces streamed text with one assistant pong`() {
        var s = empty
        s = reduce(s, StreamEvent.MessageStart(LIVE))
        assertTrue(s.busy)
        s = reduce(s, StreamEvent.MessageDelta(LIVE, "po"))
        s = reduce(s, StreamEvent.MessageDelta(LIVE, "ng"))
        s = reduce(s, StreamEvent.MessageComplete(LIVE, messageId = null, content = "pong"))

        assertEquals(1, s.messages.size)
        assertEquals(Role.Assistant, s.messages.single().role)
        assertEquals("pong", s.messages.single().text)
        assertFalse(s.busy)
    }

    @Test
    fun `message start sets busy true and appends empty assistant with live id`() {
        val s = reduce(empty, StreamEvent.MessageStart(LIVE))
        assertTrue(s.busy)
        assertEquals(1, s.messages.size)
        val msg = s.messages.single()
        assertEquals(Role.Assistant, msg.role)
        assertEquals("", msg.text)
        assertTrue("id should be live-<n>, was ${msg.id}", msg.id.startsWith("live-"))
    }

    @Test
    fun `message complete content replaces streamed text`() {
        var s = reduce(empty, StreamEvent.MessageStart(LIVE))
        s = reduce(s, StreamEvent.MessageDelta(LIVE, "some streamed draft"))
        s = reduce(s, StreamEvent.MessageComplete(LIVE, messageId = null, content = "final"))
        assertEquals("final", s.messages.last().text)
        assertFalse(s.busy)
    }

    @Test
    fun `message complete null content keeps streamed text`() {
        var s = reduce(empty, StreamEvent.MessageStart(LIVE))
        s = reduce(s, StreamEvent.MessageDelta(LIVE, "streamed"))
        s = reduce(s, StreamEvent.MessageComplete(LIVE, messageId = null, content = null))
        assertEquals("streamed", s.messages.last().text)
        assertFalse(s.busy)
    }

    @Test
    fun `message complete status interrupted or error sets busy false`() {
        for (status in listOf("interrupted", "error")) {
            var s = reduce(empty, StreamEvent.MessageStart(LIVE))
            s = reduce(s, StreamEvent.MessageDelta(LIVE, "partial"))
            s = reduce(s, StreamEvent.MessageComplete(LIVE, messageId = null, content = null, status = status))
            assertFalse("status=$status should clear busy", s.busy)
        }
    }

    // --- CHANGE E: no merging into a previous finished reply ---

    @Test
    fun `delta after completed assistant does not merge into finished reply`() {
        // finished previous reply, nothing streaming
        val start = ChatState(messages = listOf(assistant("pong")), busy = false, approval = null, error = null)
        val s = reduce(start, StreamEvent.MessageDelta(LIVE, " extra"))
        // previous finished reply untouched, and delta is not merged into it
        assertEquals("pong", s.messages.first { it.text == "pong" }.text)
        assertFalse(s.messages.any { it.text == "pong extra" })
    }

    @Test
    fun `message start after finished reply appends a new streaming message not merge`() {
        val start = ChatState(messages = listOf(assistant("pong")), busy = false, approval = null, error = null)
        var s = reduce(start, StreamEvent.MessageStart(LIVE))
        s = reduce(s, StreamEvent.MessageDelta(LIVE, "new"))
        assertEquals(2, s.messages.size)
        assertEquals("pong", s.messages[0].text)
        assertEquals("new", s.messages[1].text)
    }

    // --- CHANGE A: chat identity matching ---

    @Test
    fun `accepts events matching live id`() {
        val s = reduce(empty, StreamEvent.MessageStart("e7d5f071"))
        assertTrue(s.busy)
    }

    @Test
    fun `accepts events matching stored id`() {
        val s = reduce(empty, StreamEvent.MessageStart("20261201_102828_12a6b6"))
        assertTrue("event carrying stored id should be accepted", s.busy)
    }

    @Test
    fun `ignores other sessions`() {
        var s = reduce(empty, StreamEvent.MessageStart(LIVE))
        val before = s
        s = reduce(s, StreamEvent.MessageDelta("some-other-session", "junk"))
        s = reduce(s, StreamEvent.MessageStart("some-other-session"))
        s = reduce(s, StreamEvent.MessageComplete("some-other-session", null, "junk"))
        s = reduce(s, StreamEvent.Interrupted("some-other-session"))
        s = reduce(s, StreamEvent.Error("some-other-session", "junk"))
        assertEquals(before, s)
    }

    @Test
    fun `works with null live id matching only stored`() {
        val idsNoLive = ChatIds(live = null, stored = "20261201_102828_12a6b6")
        val s = reduce(empty, StreamEvent.MessageStart("20261201_102828_12a6b6"), idsNoLive)
        assertTrue(s.busy)
    }

    // --- tool steps ---

    @Test
    fun `tool start then tool complete same tool id yields one done tool step`() {
        var s = reduce(empty, StreamEvent.MessageStart(LIVE))
        s = reduce(s, StreamEvent.ToolStart(LIVE, name = "terminal", input = "ls", toolId = "t1"))
        s = reduce(s, StreamEvent.ToolComplete(LIVE, name = "terminal", output = "ok", toolId = "t1"))

        val tools = s.messages.last().tools
        assertEquals(1, tools.size)
        assertEquals("t1", tools.single().id)
        assertEquals("terminal", tools.single().name)
        assertEquals("ls", tools.single().input)
        assertEquals("ok", tools.single().output)
        assertTrue(tools.single().done)
    }

    // --- approval ---

    @Test
    fun `approval request sets approval next delta keeps it message complete clears it`() {
        val approval = Approval(sessionId = LIVE, requestId = "r1", command = "rm -rf /", description = "danger")
        var s = reduce(empty, StreamEvent.MessageStart(LIVE))
        s = reduce(s, StreamEvent.ApprovalRequest(LIVE, approval))
        assertEquals(approval, s.approval)
        s = reduce(s, StreamEvent.MessageDelta(LIVE, "x"))
        assertEquals(approval, s.approval)
        s = reduce(s, StreamEvent.MessageComplete(LIVE, null, null))
        assertNull(s.approval)
    }

    // --- interrupted / error ---

    @Test
    fun `interrupted clears busy`() {
        var s = reduce(empty, StreamEvent.MessageStart(LIVE))
        s = reduce(s, StreamEvent.Interrupted(LIVE))
        assertFalse(s.busy)
    }

    @Test
    fun `error event sets error`() {
        val s = reduce(empty, StreamEvent.Error(LIVE, "boom"))
        assertEquals("boom", s.error)
    }

    // --- resumeAfterDropReplacesPartialStream ---

    @Test
    fun resumeAfterDropReplacesPartialStream() {
        // partial stream in progress ("po"), then a drop; the turn completes /
        // re-resumes with full content -> replace streamed text, no duplicate.
        var partial = reduce(empty, StreamEvent.MessageStart(LIVE))
        partial = reduce(partial, StreamEvent.MessageDelta(LIVE, "po"))
        assertEquals("po", partial.messages.last().text)

        val restored = reduce(partial, StreamEvent.MessageComplete(LIVE, messageId = null, content = "pong"))

        assertEquals(1, restored.messages.count { it.role == Role.Assistant })
        assertEquals("pong", restored.messages.last().text)
        assertFalse(restored.busy)
    }

    // --- REVISION A: explicit streaming, no text loss ---

    @Test
    fun deltasAfterMissedStartStillShow() {
        // user opens a chat mid-reply / reconnects: message.start already happened
        val start = ChatState(
            messages = listOf(ChatMessage(id = "1", role = Role.User, text = "hi")),
            busy = false,
            approval = null,
            error = null,
        )
        var s = reduce(start, StreamEvent.MessageDelta(LIVE, "po"))
        s = reduce(s, StreamEvent.MessageDelta(LIVE, "ng"))
        s = reduce(s, StreamEvent.MessageComplete(LIVE, messageId = null, content = null))

        val last = s.messages.last()
        assertEquals(Role.Assistant, last.role)
        assertEquals("pong", last.text)
        assertFalse(s.busy)
        assertFalse(s.streaming)
    }

    @Test
    fun completeWithoutStreamAppendsContent() {
        val start = ChatState(
            messages = listOf(ChatMessage(id = "1", role = Role.User, text = "hi")),
            busy = false,
            approval = null,
            error = null,
        )
        val s = reduce(start, StreamEvent.MessageComplete(LIVE, messageId = null, content = "pong"))

        assertEquals(2, s.messages.size)
        assertEquals(Role.Assistant, s.messages.last().role)
        assertEquals("pong", s.messages.last().text)
        assertFalse(s.busy)
        assertFalse(s.streaming)
    }

    @Test
    fun toolAfterFinishedReplyStartsNewMessage() {
        val finished = assistant("done", id = "a1")
        val start = ChatState(messages = listOf(finished), busy = false, approval = null, error = null)

        val s = reduce(start, StreamEvent.ToolStart(LIVE, name = "terminal", input = "ls", toolId = "t9"))

        assertEquals(2, s.messages.size)
        assertTrue("tool must not attach to earlier finished reply", s.messages[0].tools.isEmpty())
        assertEquals(1, s.messages.last().tools.size)
        assertEquals(Role.Assistant, s.messages.last().role)
        assertTrue(s.streaming)
    }

    @Test
    fun `message start sets streaming true and message complete clears it`() {
        var s = reduce(empty, StreamEvent.MessageStart(LIVE))
        assertTrue(s.streaming)
        s = reduce(s, StreamEvent.MessageComplete(LIVE, null, null))
        assertFalse(s.streaming)
    }

    @Test
    fun `interrupted clears streaming`() {
        var s = reduce(empty, StreamEvent.MessageStart(LIVE))
        s = reduce(s, StreamEvent.Interrupted(LIVE))
        assertFalse(s.streaming)
        assertFalse(s.busy)
    }

    // --- userSent ---

    @Test
    fun `user sent appends user message sets busy clears error`() {
        val s = ChatReducer.userSent(ChatState(error = "old"), "hello")
        assertEquals(1, s.messages.size)
        assertEquals(Role.User, s.messages.single().role)
        assertEquals("hello", s.messages.single().text)
        assertTrue(s.busy)
        assertNull(s.error)
    }

    // --- CHANGE F: replay fixture ---

    @Test
    fun `replay turn events fixture yields pong exactly once and not busy`() {
        val stream = javaClass.classLoader?.getResourceAsStream("fixtures/turn_events.jsonl")
        assertNotNull("fixture turn_events.jsonl missing", stream)
        val text = stream!!.bufferedReader().readText()

        var s = empty
        for (line in text.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val element = runCatching { Json.parseToJsonElement(trimmed) }.getOrNull() ?: continue
            val params = element as? JsonObject ?: continue
            val event = Parse.event(params) ?: continue
            s = reduce(s, event)
        }

        assertFalse("busy should be false after message.complete", s.busy)
        val assistant = s.messages.lastOrNull { it.role == Role.Assistant }
        assertNotNull("no assistant message", assistant)
        val finalText = assistant!!.text
        val count = Regex("pong", RegexOption.IGNORE_CASE).findAll(finalText).count()
        assertEquals("final assistant text should contain pong exactly once, was: $finalText", 1, count)
    }
}
