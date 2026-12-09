package app.conduit.android.calls

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CallPlanTest {

    private val now = 10_000_000L

    @Test
    fun `a fresh call rings`() {
        assertEquals(CallPlan.Ring, CallPlan.plan(now - 5_000, now, ringsLikeCall = true, inCall = false))
        assertEquals(CallPlan.Ring, CallPlan.plan(null, now, ringsLikeCall = true, inCall = false))
    }

    @Test
    fun `a call that arrives late is missed, even with ringing off`() {
        assertEquals(CallPlan.Missed, CallPlan.plan(now - 91_000, now, ringsLikeCall = true, inCall = false))
        assertEquals(CallPlan.Missed, CallPlan.plan(now - 91_000, now, ringsLikeCall = false, inCall = false))
        assertEquals(CallPlan.Ring, CallPlan.plan(now - 90_000, now, ringsLikeCall = true, inCall = false))
    }

    @Test
    fun `with ringing off the usual notification comes`() {
        assertEquals(CallPlan.Notify, CallPlan.plan(now, now, ringsLikeCall = false, inCall = false))
        assertEquals(CallPlan.Notify, CallPlan.plan(now, now, ringsLikeCall = false, inCall = true))
    }

    @Test
    fun `a call while on another call does not ring`() {
        assertEquals(CallPlan.Busy, CallPlan.plan(now, now, ringsLikeCall = true, inCall = true))
    }

    @Test
    fun `the relay's sent_at is read from either place, in seconds`() {
        assertEquals(1_700_000_000_500L, CallPlan.sentAtMillis(Json.parseToJsonElement("""{"conduit":{"sent_at":1700000000.5}}""").jsonObject))
        assertEquals(1_700_000_000_000L, CallPlan.sentAtMillis(Json.parseToJsonElement("""{"body":{"conduit":{"sent_at":1700000000}}}""").jsonObject))
        assertNull(CallPlan.sentAtMillis(Json.parseToJsonElement("""{"conduit":{}}""").jsonObject))
        assertNull(CallPlan.sentAtMillis(Json.parseToJsonElement("""{}""").jsonObject))
    }
}
