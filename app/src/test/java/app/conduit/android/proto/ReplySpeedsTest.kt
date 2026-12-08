package app.conduit.android.proto

import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplySpeedsTest {
    private fun parse(json: String) = ReplySpeeds.parse(Json.parseToJsonElement(json).jsonObject)

    @Test
    fun `saved rows and the newest unsaved turn are read`() {
        val speeds = parse(
            """{"replies":[{"row_id":12,"tokens_per_s":42.5},{"row_id":14,"tokens_per_s":4.54},{"tokens_per_s":30}]}""",
        )
        assertEquals(mapOf(12L to 42.5, 14L to 4.54), speeds.byRow)
        assertEquals(30.0, speeds.unsaved!!, 0.0)
    }

    @Test
    fun `an unsaved reply that is not the last one is dropped`() {
        val speeds = parse("""{"replies":[{"tokens_per_s":30},{"row_id":3,"tokens_per_s":10}]}""")
        assertNull(speeds.unsaved)
        assertEquals(mapOf(3L to 10.0), speeds.byRow)
    }

    @Test
    fun `zero, negative, boolean and string rates are skipped`() {
        val speeds = parse(
            """{"replies":[{"row_id":1,"tokens_per_s":0},{"row_id":2,"tokens_per_s":-3},{"row_id":3,"tokens_per_s":true},{"row_id":4,"tokens_per_s":"9"}]}""",
        )
        assertEquals(emptyMap<Long, Double>(), speeds.byRow)
        assertNull(speeds.unsaved)
    }

    @Test
    fun `a boolean or non-positive row id is not a row`() {
        val speeds = parse("""{"replies":[{"row_id":true,"tokens_per_s":9},{"row_id":0,"tokens_per_s":8}]}""")
        assertEquals(emptyMap<Long, Double>(), speeds.byRow)
        assertEquals(8.0, speeds.unsaved!!, 0.0)
    }

    @Test
    fun `a body with no replies reads as nothing`() {
        val speeds = parse("""{}""")
        assertEquals(ReplySpeeds(), speeds)
    }

    @Test
    fun `labels use one decimal under 10 and none above`() {
        assertEquals("4.5 tok/s", ReplySpeeds.label(4.54, Locale.US))
        assertEquals("42 tok/s", ReplySpeeds.label(42.4, Locale.US))
        assertEquals("Written at 42 tokens per second", ReplySpeeds.spokenLabel(42.4, Locale.US))
    }

    @Test
    fun `the row shows its own speed, else the newest turn's once the turn is done`() {
        val speeds = ReplySpeeds(byRow = mapOf(5L to 20.0), unsaved = 33.0)
        assertEquals(20.0, speeds.speedFor(5, isLatestAssistant = false, busy = true)!!, 0.0)
        assertEquals(33.0, speeds.speedFor(null, isLatestAssistant = true, busy = false)!!, 0.0)
        assertNull(speeds.speedFor(null, isLatestAssistant = true, busy = true))
        assertNull(speeds.speedFor(null, isLatestAssistant = false, busy = false))
        assertNull(speeds.withoutUnsaved().speedFor(null, isLatestAssistant = true, busy = false))
    }
}
