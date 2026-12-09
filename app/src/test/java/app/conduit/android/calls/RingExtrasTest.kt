package app.conduit.android.calls

import app.conduit.android.proto.HermesCallRequest
import app.conduit.android.proto.HermesTestCallResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A call's fields as the extras its notification, its alarms and its Telecom
 * connection carry them (`IncomingCalls.Ring.toExtras`/`fromExtras`): the
 * Bundle round trip without Android on the JVM.
 */
class RingExtrasTest {

    private val call = HermesCallRequest(
        id = "call_12345678",
        kind = HermesCallRequest.Kind.Question,
        title = "Ship the release?",
        sessionIds = listOf("stored-1", "live-2"),
        reason = "Hermes needs your OK.",
    )

    private fun roundTrip(ring: IncomingCalls.Ring): IncomingCalls.Ring {
        val extras = ring.toExtras()
        return IncomingCalls.Ring.fromExtras { extras[it] }
    }

    @Test
    fun `a call comes back as it went in`() {
        val ring = IncomingCalls.Ring(
            call = call,
            botName = "Hermes",
            sessionId = "stored-1",
            profile = "work",
            dashboardId = "dash-1",
            line = "Ship the release?",
            sentAtMillis = 1_700_000_000_000L,
        )
        assertEquals(ring, roundTrip(ring))
    }

    @Test
    fun `a call without previews or details keeps its nulls`() {
        val ring = IncomingCalls.Ring(
            call = call.copy(kind = null, title = null, reason = null, sessionIds = emptyList()),
            botName = "Hermes",
            sessionId = null,
            profile = null,
            dashboardId = null,
            line = null,
            sentAtMillis = null,
        )
        val back = roundTrip(ring)
        assertEquals(ring, back)
        assertNull(back.call.kind)
        assertNull(back.sessionId)
        assertNull(back.dashboardId)
        assertNull(back.sentAtMillis)
        assertEquals(emptyList<String>(), back.call.sessionIds)
    }

    @Test
    fun `extras that lost their call still make a call`() {
        val back = IncomingCalls.Ring.fromExtras { null }
        assertEquals("", back.call.id)
        assertEquals("Hermes", back.botName)
        assertNull(back.sessionId)
        assertNull(back.sentAtMillis)
        assertFalse(back.isTest)
    }

    @Test
    fun `an unknown kind reads as no kind`() {
        val extras = mapOf("app.conduit.android.call.kind" to "teleported")
        assertNull(IncomingCalls.Ring.fromExtras { extras[it] }.call.kind)
    }

    @Test
    fun `a test call is recognised by its chat`() {
        val test = IncomingCalls.Ring(
            call = call.copy(sessionIds = emptyList()),
            botName = "Hermes",
            sessionId = HermesTestCallResult.TEST_SESSION_ID,
            profile = null,
            dashboardId = null,
            line = null,
            sentAtMillis = null,
        )
        assertTrue(test.isTest)
        assertTrue(roundTrip(test).isTest)
        assertFalse(
            IncomingCalls.Ring.fromExtras {
                mapOf("app.conduit.android.call.session" to "stored-1")[it]
            }.isTest,
        )
    }

    @Test
    fun `one call keeps one id, and two calls don't share it`() {
        val ring = IncomingCalls.Ring(
            call = call,
            botName = "Hermes",
            sessionId = "stored-1",
            profile = null,
            dashboardId = null,
            line = null,
            sentAtMillis = 1_700_000_000_000L,
        )
        assertEquals(ring.notificationId, roundTrip(ring).notificationId)
        // A call with no id of its own is told apart by when it was sent.
        val anonymous = ring.copy(call = call.copy(id = ""))
        assertNotEquals(anonymous.notificationId, anonymous.copy(sentAtMillis = 1_700_000_001_000L).notificationId)
        assertNotEquals(ring.notificationId, ring.copy(call = call.copy(id = "call_87654321")).notificationId)
    }
}
