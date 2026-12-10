package app.conduit.android.data

import app.conduit.android.net.RpcError
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** What one `display.status` read came to (iOS `BotScreenSupport.check`). */
class BotScreenSupportTest {
    private fun obj(text: String) = Json.parseToJsonElement(text) as JsonObject

    @Test
    fun `an answer says whether the host can have a screen`() {
        assertEquals(
            BotScreenSupport.Outcome.Answered(true),
            BotScreenSupport.of(BotScreenStatus.parse(obj("""{"supported":true}"""))),
        )
        assertEquals(
            BotScreenSupport.Outcome.Answered(false),
            BotScreenSupport.of(BotScreenStatus.parse(obj("""{"supported":false}"""))),
        )
    }

    @Test
    fun `an unreadable answer is not a no`() {
        assertEquals(
            BotScreenSupport.Outcome.Unreadable,
            BotScreenSupport.of(BotScreenStatus.parse(obj("""{"profile":"ann"}"""))),
        )
    }

    @Test
    fun `a hermes without display says no and any other failure asks again`() {
        assertEquals(
            BotScreenSupport.Outcome.Answered(false),
            BotScreenSupport.of(RpcError(BotScreenApi.METHOD_NOT_FOUND, "no", null)),
        )
        assertEquals(
            BotScreenSupport.Outcome.Retryable,
            BotScreenSupport.of(RpcError(-32000, "boom", null)),
        )
        assertEquals(
            BotScreenSupport.Outcome.Retryable,
            BotScreenSupport.of(java.io.IOException("down")),
        )
    }
}
