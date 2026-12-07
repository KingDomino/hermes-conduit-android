package app.conduit.android.data

import app.conduit.android.proto.ChatMessage
import app.conduit.android.proto.ClarifyActivity
import app.conduit.android.proto.ClarifyChoice
import app.conduit.android.proto.ClarifyQuestion
import app.conduit.android.proto.Role
import app.conduit.android.proto.StreamEvent
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A card sits at the point in the transcript where the question was asked,
 * live, and stays there once answered — never pinned under a later reply
 * (iOS `applyClarifyActivity`, `AppState+Clarify.swift:725-815`).
 */
class ClarifyPlacementTest {

    private val live = "e7d5f071"
    private val ids = ChatIds(live = live, stored = "20261201_102828_12a6b6")

    private fun question(id: String = "q0", text: String = "Which environment?") = ClarifyQuestion(
        id = id,
        text = text,
        choices = listOf(ClarifyChoice("staging", "staging"), ClarifyChoice("production", "production")),
    )

    private fun activity(vararg questions: ClarifyQuestion, requestId: String = "srq-1") =
        ClarifyActivity(requestId = requestId, questions = questions.toList())

    private fun reduce(s: ChatState, e: StreamEvent) = ChatReducer.reduce(s, ids, e)

    @Test
    fun `a live card lands between the text before it and the reply after it`() {
        var s = reduce(ChatState(), StreamEvent.MessageStart(live, "turn-1"))
        s = reduce(s, StreamEvent.MessageDelta(live, "Let me ask. ", "turn-1"))
        s = reduce(s, StreamEvent.ClarifyRequest(live, activity(question())))
        s = reduce(s, StreamEvent.MessageDelta(live, "Thanks!", "turn-1"))
        s = reduce(s, StreamEvent.MessageComplete(live, null, "Thanks!", "complete"))

        assertEquals(
            listOf(Role.Assistant, Role.Clarify, Role.Assistant),
            s.messages.map { it.role },
        )
        assertEquals("Let me ask. ", s.messages[0].text)
        assertEquals("Thanks!", s.messages[2].text)
        assertEquals("srq-1", s.clarifies.single().requestId)
    }

    @Test
    fun `an answered card stays where it was asked`() {
        var s = reduce(ChatState(), StreamEvent.MessageStart(live, "turn-1"))
        s = reduce(s, StreamEvent.MessageDelta(live, "Let me ask. ", "turn-1"))
        s = reduce(s, StreamEvent.ClarifyRequest(live, activity(question())))
        s = reduce(s, StreamEvent.MessageStart(live, "turn-2"))
        s = reduce(s, StreamEvent.MessageDelta(live, "Deploying now.", "turn-2"))
        s = reduce(s, StreamEvent.MessageComplete(live, null, "Deploying now.", "complete"))

        s = ChatReducer.beginClarifyAnswer(s, "srq-1", "q0")
        s = ChatReducer.settleClarifyAnswer(s, "srq-1", "q0", "staging", remaining = emptyList())

        assertEquals(
            listOf(Role.Assistant, Role.Clarify, Role.Assistant),
            s.messages.map { it.role },
        )
        assertEquals(1, s.messages.indexOfFirst { it.role == Role.Clarify })
        assertEquals("Deploying now.", s.messages.last().text)
        assertEquals(app.conduit.android.proto.ClarifyStatus.Answered, s.clarifies.single().presentationStatus)
    }

    @Test
    fun `two questions keep the order they were asked in`() {
        var s = reduce(ChatState(), StreamEvent.ClarifyRequest(live, activity(question("q0", "First?"), requestId = "srq-1")))
        s = s.copy(messages = s.messages + ChatMessage(id = "a1", role = Role.Assistant, text = "Working."))
        s = reduce(s, StreamEvent.ClarifyRequest(live, activity(question("q1", "Second?"), requestId = "srq-2")))

        assertEquals(listOf("srq-1", "srq-2"), s.clarifies.map { it.requestId })
        assertEquals(
            listOf(Role.Clarify, Role.Assistant, Role.Clarify),
            s.messages.map { it.role },
        )
    }

    @Test
    fun `a user's next message goes below an answered card`() {
        var s = reduce(ChatState(), StreamEvent.ClarifyRequest(live, activity(question())))
        s = ChatReducer.settleClarifyAnswer(s, "srq-1", "q0", "staging", remaining = emptyList())
        s = ChatReducer.userSent(s, "Now ship it")

        assertEquals(
            listOf(Role.Clarify, Role.User),
            s.messages.map { it.role },
        )
        assertEquals(0, s.messages.indexOfFirst { it.role == Role.Clarify })
    }
}
