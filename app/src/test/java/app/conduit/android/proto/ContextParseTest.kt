package app.conduit.android.proto

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plan 2 task 2.7 slice A: `session.context_breakdown` (plan2.md §8),
 * `session.usage` / `context.update` (plan2.md §10) and the prompt cache's
 * deadline, against the recorded fixtures and the iOS parser's shapes
 * (`StreamEventParser.swift:219-247`, `PromptCache.swift:27-61`).
 */
class ContextParseTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResource("fixtures/plan2/$name")!!.readText()

    private fun frame(text: String): JsonObject = json.parseToJsonElement(text).jsonObject

    // --- session.context_breakdown (context_breakdown.json) ---

    @Test
    fun `breakdown from fixture reads categories and the window`() {
        val breakdown = ContextParse.breakdown(json.parseToJsonElement(fixture("context_breakdown.json")))
        assertNotNull(breakdown)
        breakdown!!
        assertEquals(6, breakdown.categories.size)
        assertEquals("system_prompt", breakdown.categories.first().id)
        assertEquals("System prompt", breakdown.categories.first().label)
        assertEquals("var(--context-usage-system)", breakdown.categories.first().color)
        assertEquals(524288, breakdown.contextMax)
        assertEquals(4.0, breakdown.contextPercent, 0.0)
        assertEquals(19902, breakdown.contextUsed)
        assertEquals(20108, breakdown.estimatedTotal)
        assertEquals("upstage/solar-mini4:free", breakdown.model)
    }

    @Test
    fun `resolved percent prefers the token totals and normalizes a fraction`() {
        assertEquals(19902, ContextParse.breakdown(json.parseToJsonElement(fixture("context_breakdown.json")))!!.resolvedUsed)
        val fraction = ContextParse.breakdown(frame("""{"context_percent":0.25,"context_max":0}"""))!!
        assertEquals(25.0, fraction.resolvedPercent, 0.0)
        val tokens = ContextParse.breakdown(frame("""{"context_percent":1,"context_used":10,"context_max":40}"""))!!
        // iOS normalizes a context_percent inside 0…1 as a fraction, so the
        // explicit 1 reads as a full window (Hermes sends 0–100 otherwise).
        assertEquals(100.0, tokens.resolvedPercent, 0.0)
    }

    // --- session.usage ticks (StreamEventParser.swift:228-247) ---

    @Test
    fun `usage tick reads the context window and the prompt cache deadline`() {
        val tick = ContextParse.usageTick(
            frame(
                """
                {"session_id":"s1",
                 "usage":{"context_used":19902,"context_max":524288,"context_percent":4},
                 "prompt_cache_warm_until":1796109440.5}
                """.trimIndent(),
            ),
        )
        assertNotNull(tick)
        assertEquals(19902, tick!!.context!!.used)
        assertEquals(524288, tick.context!!.max)
        assertEquals(4.0, tick.context!!.percent, 0.0)
        val until = tick.promptCache as PromptCacheReading.Until
        assertEquals(1796109440.5, until.at, 0.0)
    }

    @Test
    fun `a tick without usage carries no context and no deadline`() {
        val tick = ContextParse.usageTick(frame("""{"session_id":"s1"}"""))
        assertNull(tick)
        val usageOnly = ContextParse.usageTick(
            frame("""{"usage":{"cache_warm_until":123.0,"calls":2}}"""),
        )!!
        assertNull(usageOnly.context)
        assertEquals(123.0, (usageOnly.promptCache as PromptCacheReading.Until).at, 0.0)
    }

    @Test
    fun `a complete usage view without a deadline makes the cache unknown`() {
        val tick = ContextParse.usageTick(frame("""{"usage":{"calls":2,"context_used":5,"context_max":10}}"""))!!
        assertTrue(tick.promptCache is PromptCacheReading.Unknown)
        val partial = ContextParse.usageTick(frame("""{"usage":{"context_used":5}}"""))
        // No context reading without a max, no complete usage view: nothing to say.
        assertNull(partial)
    }

    @Test
    fun `prompt cache readings keep, clear or replace the deadline`() {
        assertEquals(9.0, PromptCacheReading.Unchanged.applied(9.0)!!, 0.0)
        assertNull(PromptCacheReading.Unknown.applied(9.0))
        assertEquals(0.0, PromptCacheReading.Until(0.0).applied(9.0)!!, 0.0)
    }

    // --- context.update (StreamEventParser.swift:219-225) ---

    @Test
    fun `context update reads percent used and max`() {
        val reading = ContextParse.contextUpdate(
            frame("""{"context_percent":12.5,"context_used":1000,"context_max":8000}"""),
        )
        assertEquals(12.5, reading.percent, 0.0)
        assertEquals(1000, reading.used)
        assertEquals(8000, reading.max)
        assertEquals(12.5, reading.normalizedPercent, 0.0)
    }

    // --- Parse.event wiring (plan2.md §10) ---

    @Test
    fun `event maps context update`() {
        val event = Parse.event(
            frame(
                """{"type":"context.update","session_id":"s1",
                    "payload":{"context_percent":50,"context_used":5,"context_max":10}}""",
            ),
        ) as StreamEvent.ContextUpdated
        assertEquals("s1", event.sessionId)
        assertEquals(50.0, event.percent, 0.0)
        assertEquals(5, event.used)
        assertEquals(10, event.max)
    }

    @Test
    fun `event maps a usage tick and drops an empty one`() {
        val event = Parse.event(
            frame(
                """{"type":"session.usage","session_id":"s1",
                    "payload":{"usage":{"context_used":5,"context_max":10},
                               "prompt_cache_warm_until":55.0}}""",
            ),
        ) as StreamEvent.UsageTick
        assertEquals(5, event.context!!.used)
        assertEquals(55.0, (event.promptCache as PromptCacheReading.Until).at, 0.0)
        assertNull(Parse.event(frame("""{"type":"session.usage","session_id":"s1","payload":{}}""")))
    }

    @Test
    fun `session info carries the window and the cache deadline with its running flag`() {
        val event = Parse.event(
            frame(
                """{"type":"session.info","session_id":"s1",
                    "payload":{"running":true,
                               "usage":{"context_used":5,"context_max":10,"cache_warm_until":77.0}}}""",
            ),
        ) as StreamEvent.Running
        assertTrue(event.running)
        assertEquals(5, event.context!!.used)
        assertEquals(77.0, (event.promptCache as PromptCacheReading.Until).at, 0.0)
    }

    @Test
    fun `session info without usage says nothing about the window`() {
        val event = Parse.event(
            frame("""{"type":"session.info","session_id":"s1","payload":{"running":false}}"""),
        ) as StreamEvent.Running
        assertNull(event.context)
        assertTrue(event.promptCache is PromptCacheReading.Unchanged)
    }

    // --- session.compress (session_compress.json, plan2.md §9) ---

    @Test
    fun `compress result reads its status and summary headline`() {
        val result = ContextParse.compressResult(json.parseToJsonElement(fixture("session_compress.json")))
        assertEquals("compressed", result.status)
        assertTrue(result.summaryNoop)
        assertEquals("No changes from compression: 4 messages", result.headline)
        assertEquals(0, result.removed)
        assertEquals(4, result.beforeMessages)
        assertEquals(4, result.afterMessages)
        assertTrue(result.record!!.startsWith("No changes from compression: 4 messages"))
        // The post-compress history is adopted by the chat, as iOS does.
        assertEquals(4, result.messages.size)
        assertEquals("Reply with the single word pong.", result.messages.first().text)
        assertEquals(Role.User, result.messages.first().role)
    }

    @Test
    fun `a compression with nothing to say still leaves hermes' words`() {
        val empty = SessionCompress(status = "compressed")
        assertEquals("Nothing to compress.", empty.record)
        assertEquals("Compressed 3 messages.", SessionCompress(status = "compressed", removed = 3).record)
        assertEquals(
            "⚠️ Context compression was aborted; the transcript is unchanged.",
            SessionCompress(status = "aborted").record,
        )
        assertEquals(
            "Compression is already in progress.",
            SessionCompress(lockHeld = true).record,
        )
    }
}
