package app.conduit.android.proto

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A finished clarify read back from history, ported from iOS
 * `ClarifyActivity.historyRecord` (`ClarifyHistoryRecord.swift:24`).
 */
class ClarifyHistoryTest {

    private fun tool(
        name: String = "clarify",
        input: String? = null,
        output: String? = null,
        done: Boolean = true,
    ) = ToolStep(id = "t1", name = name, input = input, output = output, done = done)

    @Test
    fun `the current batch result becomes an answered card`() {
        val record = ClarifyHistory.record(
            tool(
                input = """{"questions":[{"question":"Which environment?","choices":["staging","production"],"qid":"q0"}]}""",
                output = """{"responses":[{"question":"Which environment?","choices_offered":["staging","production"],"status":"answered","user_response":"staging"}],"outcome":"answered"}""",
            ),
        )
        assertNotNull(record)
        val question = record!!.questions.single()
        assertEquals("Which environment?", question.text)
        assertEquals(ClarifyStatus.Answered, question.status)
        assertEquals("staging", question.answer)
        assertEquals(listOf("staging", "production"), question.choices.map { it.value })
        assertEquals(ClarifyStatus.Answered, record.presentationStatus)
        assertTrue(record.questions.single().syntheticId)
        assertEquals("history-t1", record.requestId)
    }

    @Test
    fun `a skipped question reads as skipped`() {
        val record = ClarifyHistory.record(
            tool(
                input = """{"question":"Allow the deploy?"}""",
                output = """{"question":"Allow the deploy?","status":"skipped","user_response":""}""",
            ),
        )
        assertNotNull(record)
        assertTrue(record!!.questions.single().isSkipped)
    }

    @Test
    fun `a multi-select answer keeps its array`() {
        val record = ClarifyHistory.record(
            tool(
                input = """{"questions":[{"question":"Which checks?","choices":["lint","unit","e2e"],"multi_select":true}]}""",
                output = """{"responses":[{"question":"Which checks?","status":"answered","user_response":["lint","unit"]}]}""",
            ),
        )
        assertNotNull(record)
        assertEquals("""["lint","unit"]""", record!!.questions.single().answer)
        assertEquals("lint, unit", record.questions.single().resolvedAnswer)
    }

    @Test
    fun `a multi-select answer saved as JSON text keeps its array`() {
        val record = ClarifyHistory.record(
            tool(
                input = """{"questions":[{"question":"Which checks?","choices":["lint","unit"],"multi_select":true}]}""",
                output = """{"responses":[{"question":"Which checks?","status":"answered","user_response":"[\"lint\",\"unit\"]"}]}""",
            ),
        )
        assertNotNull(record)
        assertEquals("""["lint","unit"]""", record!!.questions.single().answer)
    }

    @Test
    fun `an unanswered question is expired with the timeout notice`() {
        val record = ClarifyHistory.record(
            tool(
                input = """{"question":"Allow the deploy?"}""",
                output = """{"responses":[{"question":"Allow the deploy?","status":"unanswered"}],"outcome":"timed_out"}""",
            ),
        )
        assertNotNull(record)
        assertEquals(ClarifyStatus.Expired, record!!.presentationStatus)
        assertEquals(
            "This question is no longer active — Hermes timed it out and continued.",
            record.error,
        )
    }

    @Test
    fun `anything else stays the ordinary tool step`() {
        assertNull(ClarifyHistory.record(tool(name = "terminal", output = """{"question":"x"}""")))
        assertNull(ClarifyHistory.record(tool(output = """{"error":"boom"}""")))
        assertNull(ClarifyHistory.record(tool(output = "not json")))
        assertNull(ClarifyHistory.record(tool(output = """{"responses":[{"question":"x","status":"maybe"}]}""")))
        assertNull(ClarifyHistory.record(tool(output = """{"responses":[{"status":"answered"}]}""")))
        assertNull(ClarifyHistory.record(tool(output = """{"responses":[]}""")))
        assertNull(ClarifyHistory.record(tool(done = false, output = """{"question":"x"}""")))
    }

    // --- after reload: the row sits where the question was asked ---

    @Test
    fun `a saved clarify sits between the reply it interrupted and the follow-up`() {
        val resume = Json.parseToJsonElement(
            """{"messages":[
                {"role":"user","text":"Deploy it","row_id":1},
                {"role":"assistant","text":"Let me ask first.","row_id":2},
                {"role":"tool","name":"clarify","row_id":3,
                 "input":"{\"questions\":[{\"question\":\"Which environment?\",\"choices\":[\"staging\",\"production\"],\"qid\":\"q0\"}]}",
                 "output":"{\"responses\":[{\"question\":\"Which environment?\",\"choices_offered\":[\"staging\",\"production\"],\"status\":\"answered\",\"user_response\":\"staging\"}],\"outcome\":\"answered\"}"},
                {"role":"assistant","text":"Deploying to staging now.","row_id":4}
            ]}""",
        )
        val messages = Parse.transcript(resume)
        assertEquals(
            listOf(Role.User, Role.Assistant, Role.Clarify, Role.Assistant),
            messages.map { it.role },
        )
        assertEquals("Let me ask first.", messages[1].text)
        val card = messages[2].clarify
        assertNotNull(card)
        assertEquals(ClarifyStatus.Answered, card!!.presentationStatus)
        assertEquals("staging", card.questions.single().answer)
        assertEquals("Deploying to staging now.", messages[3].text)
        // The clarify tool call is the card, not a collapsed step.
        assertTrue(messages.flatMap { it.tools }.none { it.name == "clarify" })
    }

    @Test
    fun `a running clarify tool call stays a step and adds no card`() {
        val resume = Json.parseToJsonElement(
            """{"messages":[
                {"role":"user","text":"Deploy it","row_id":1},
                {"role":"tool","name":"clarify","row_id":2,"input":"{}"}
            ]}""",
        )
        val messages = Parse.transcript(resume)
        assertTrue(messages.none { it.role == Role.Clarify })
    }
}
