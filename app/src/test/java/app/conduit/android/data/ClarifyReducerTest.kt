package app.conduit.android.data

import app.conduit.android.proto.ClarifyActivity
import app.conduit.android.proto.ClarifyChoice
import app.conduit.android.proto.ClarifyQuestion
import app.conduit.android.proto.ClarifyStatus
import app.conduit.android.proto.StreamEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plan 2 Task 2.4: the chat's clarify state, from request to answer to expiry. */
class ClarifyReducerTest {

    private val LIVE = "e7d5f071"
    private val ids = ChatIds(live = LIVE, stored = "20261201_102828_12a6b6")
    private val empty = ChatState()

    private fun reduce(s: ChatState, e: StreamEvent): ChatState = ChatReducer.reduce(s, ids, e)

    private fun question(
        id: String = "q0",
        text: String = "Which environment?",
        choices: List<ClarifyChoice> = listOf(ClarifyChoice("staging", "staging"), ClarifyChoice("production", "production")),
    ) = ClarifyQuestion(id = id, text = text, choices = choices)

    private fun request(vararg questions: ClarifyQuestion, requestId: String = "srq-1") =
        StreamEvent.ClarifyRequest(LIVE, ClarifyActivity(requestId = requestId, questions = questions.toList()))

    private fun withCard(vararg questions: ClarifyQuestion): ChatState =
        reduce(empty, request(*questions))

    // --- arrival ---

    @Test
    fun `a clarify request adds one pending card`() {
        val s = withCard(question())
        assertEquals(1, s.clarifies.size)
        val card = s.clarifies.single()
        assertEquals("srq-1", card.requestId)
        assertEquals(ClarifyStatus.Pending, card.presentationStatus)
        assertTrue(card.needsAnswer)
    }

    @Test
    fun `a request for another session is ignored`() {
        val s = reduce(empty, StreamEvent.ClarifyRequest("other", ClarifyActivity("srq-1", listOf(question()))))
        assertEquals(empty, s)
    }

    @Test
    fun `a replayed request keeps the answer this device already gave`() {
        var s = withCard(question())
        s = ChatReducer.beginClarifyAnswer(s, "srq-1", "q0")
        s = ChatReducer.settleClarifyAnswer(s, "srq-1", "q0", "staging", remaining = emptyList())
        assertEquals(ClarifyStatus.Answered, s.clarifies.single().questions.single().status)

        // The same request arrives again as still pending: it must not re-arm.
        s = reduce(s, request(question()))
        val q = s.clarifies.single().questions.single()
        assertEquals(ClarifyStatus.Answered, q.status)
        assertEquals("staging", q.answer)
    }

    // --- answering ---

    @Test
    fun `begin marks the question sending and a second begin cannot send twice`() {
        var s = withCard(question())
        s = ChatReducer.beginClarifyAnswer(s, "srq-1", "q0")
        assertEquals(ClarifyStatus.Submitting, s.clarifies.single().questions.single().status)

        s = ChatReducer.beginClarifyAnswer(s, "srq-1", "q0")
        assertEquals(ClarifyStatus.Submitting, s.clarifies.single().questions.single().status)
        assertFalse(s.clarifies.single().questions.single().isAnswerable)
    }

    @Test
    fun `an accepted answer settles the question`() {
        var s = withCard(question())
        s = ChatReducer.beginClarifyAnswer(s, "srq-1", "q0")
        s = ChatReducer.settleClarifyAnswer(s, "srq-1", "q0", "production", remaining = listOf())
        val card = s.clarifies.single()
        assertEquals(ClarifyStatus.Answered, card.presentationStatus)
        assertEquals("production", card.questions.single().answer)
        assertNull(card.questions.single().error)
    }

    @Test
    fun `an explicit remaining list settles the siblings it omits`() {
        var s = withCard(question("q0"), question("q1"))
        s = ChatReducer.beginClarifyAnswer(s, "srq-1", "q0")
        s = ChatReducer.settleClarifyAnswer(s, "srq-1", "q0", "staging", remaining = listOf())
        val sibling = s.clarifies.single().questions.first { it.id == "q1" }
        assertEquals(ClarifyStatus.Answered, sibling.status)
        assertNull("not this device's answer text", sibling.answer)
    }

    @Test
    fun `an omitted remaining list leaves siblings waiting`() {
        var s = withCard(question("q0"), question("q1"))
        s = ChatReducer.beginClarifyAnswer(s, "srq-1", "q0")
        s = ChatReducer.settleClarifyAnswer(s, "srq-1", "q0", "staging", remaining = null)
        val sibling = s.clarifies.single().questions.first { it.id == "q1" }
        assertEquals(ClarifyStatus.Pending, sibling.status)
        assertEquals(ClarifyStatus.Pending, s.clarifies.single().presentationStatus)
    }

    @Test
    fun `a failed answer can be retried`() {
        var s = withCard(question())
        s = ChatReducer.beginClarifyAnswer(s, "srq-1", "q0")
        s = ChatReducer.failClarifyAnswer(s, "srq-1", "q0", "Gateway connection is unavailable.")
        val q = s.clarifies.single().questions.single()
        assertEquals(ClarifyStatus.Error, q.status)
        assertEquals("Gateway connection is unavailable.", q.error)
        assertTrue(q.isAnswerable)
        assertEquals(ClarifyStatus.Error, s.clarifies.single().presentationStatus)
    }

    @Test
    fun `a form marks every answerable field sending in one step`() {
        var s = withCard(question("q0"), question("q1"))
        s = ChatReducer.beginClarifyForm(s, "srq-1")
        assertTrue(s.clarifies.single().questions.all { it.status == ClarifyStatus.Submitting })
        assertEquals(ClarifyStatus.Submitting, s.clarifies.single().presentationStatus)
    }

    // --- expiry ---

    @Test
    fun `expiry marks open questions expired with the timeout notice`() {
        val s = reduce(withCard(question()), StreamEvent.ClarifyExpired(LIVE, "srq-1", "timeout"))
        val card = s.clarifies.single()
        assertEquals(ClarifyStatus.Expired, card.presentationStatus)
        assertEquals(ClarifyStatus.Expired, card.questions.single().status)
        assertEquals(
            "This question is no longer active — Hermes timed it out and continued.",
            card.error,
        )
    }

    @Test
    fun `expiry keeps a question this device already answered`() {
        var s = withCard(question("q0"), question("q1"))
        s = ChatReducer.beginClarifyAnswer(s, "srq-1", "q0")
        s = ChatReducer.settleClarifyAnswer(s, "srq-1", "q0", "staging", remaining = null)
        s = reduce(s, StreamEvent.ClarifyExpired(LIVE, "srq-1", null))
        val card = s.clarifies.single()
        assertEquals(ClarifyStatus.Answered, card.questions.first { it.id == "q0" }.status)
        assertEquals("staging", card.questions.first { it.id == "q0" }.answer)
        assertEquals(ClarifyStatus.Expired, card.questions.first { it.id == "q1" }.status)
    }

    @Test
    fun `an answered elsewhere expiry says so instead of claiming a timeout`() {
        val s = reduce(withCard(question()), StreamEvent.ClarifyExpired(LIVE, "srq-1", "answered_elsewhere"))
        assertEquals("This question was answered elsewhere.", s.clarifies.single().error)
    }

    @Test
    fun `a late accepted answer cannot resurrect an expired request`() {
        var s = reduce(withCard(question()), StreamEvent.ClarifyExpired(LIVE, "srq-1", "timeout"))
        s = ChatReducer.settleClarifyAnswer(s, "srq-1", "q0", "staging", remaining = emptyList())
        val card = s.clarifies.single()
        assertEquals(ClarifyStatus.Expired, card.presentationStatus)
        assertNull(card.questions.single().answer)
    }

    @Test
    fun `a second expiry keeps the first notice`() {
        var s = reduce(withCard(question()), StreamEvent.ClarifyExpired(LIVE, "srq-1", "superseded"))
        val notice = s.clarifies.single().error
        s = reduce(s, StreamEvent.ClarifyExpired(LIVE, "srq-1", "timeout"))
        assertEquals(notice, s.clarifies.single().error)
        assertEquals(
            "You wrote a message instead, so Hermes stopped waiting for this question.",
            notice,
        )
    }

    @Test
    fun `unknown request ids are ignored`() {
        assertTrue(reduce(empty, StreamEvent.ClarifyExpired(LIVE, "srq-nope", null)).clarifies.isEmpty())
        assertEquals(empty, ChatReducer.beginClarifyAnswer(empty, "srq-nope", "q0"))
    }
}
