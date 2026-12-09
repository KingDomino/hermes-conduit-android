package app.conduit.android.data

import app.conduit.android.proto.GroupDecoders
import app.conduit.android.proto.GroupEvent
import app.conduit.android.proto.GroupMember
import app.conduit.android.proto.GroupRoomContext
import app.conduit.android.proto.GroupRouting
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Room settings, turn limit and captions, after iOS GroupChatModelsTests (context, Continue). */
class GroupRoomSettingsTest {
    private fun ev(seq: Int, kind: String, payload: String = "{}", actorKind: String = "user"): GroupEvent =
        GroupDecoders.event(
            Json.parseToJsonElement(
                """{"room_id":"r","seq":$seq,"event_id":"e$seq","kind":"$kind","actor":{"kind":"$actorKind","id":"u"},"payload":$payload,"created_at":1.0}""",
            ),
        )!!

    private val members = listOf(
        GroupMember("ann", "ann", "ann", "Ann"),
        GroupMember("bo", "bo", "bo", "Bo"),
    )

    @Test
    fun `context keeps a newer routing mode and drops the lead unless lead`() {
        val c = GroupDecoders.context(Json.parseToJsonElement("""{"purpose":"p","routing":"swarm","lead_member_id":"ann"}"""))!!
        assertEquals(GroupRouting.Everyone, c.routing)
        assertEquals("swarm", c.newerRouting)
        assertEquals("", c.leadMemberId)
        val lead = GroupDecoders.context(Json.parseToJsonElement("""{"routing":"lead","lead_member_id":"ann"}"""))!!
        assertEquals("ann", lead.leadMemberId)
        assertEquals("", lead.newerRouting)
    }

    @Test
    fun `driver status reads routing modes and continues`() {
        val s = GroupDecoders.driverStatus(
            Json.parseToJsonElement("""{"running":true,"routing_modes":["everyone","lead","auto"],"max_continues":2,"max_rounds":0}"""),
        )!!
        assertEquals(listOf("everyone", "lead", "auto"), s.routingModes)
        assertEquals(2, s.maxContinues)
        assertNull(s.maxRounds)
    }

    @Test
    fun `normalize puts the purpose on one line and trims notes`() {
        val n = GroupRoomSettings.normalized(GroupRoomContext(purpose = "  plan \n  the trip ", notes = "  a\nb  "))
        assertEquals("plan the trip", n.purpose)
        assertEquals("a\nb", n.notes)
    }

    @Test
    fun `save needs a change, a valid lead and limits`() {
        val original = GroupRoomContext(purpose = "x")
        assertFalse(GroupRoomSettings.canSave(original, original, members, false))
        assertTrue(GroupRoomSettings.canSave(original.copy(purpose = "y"), original, members, false))
        assertFalse(GroupRoomSettings.canSave(original.copy(purpose = "y"), original, members, true))
        assertFalse(GroupRoomSettings.canSave(original.copy(purpose = "y".repeat(501)), original, members, false))
        val lead = original.copy(routing = GroupRouting.Lead, leadMemberId = "nobody")
        assertFalse(GroupRoomSettings.canSave(lead, original, members, false))
        assertTrue(GroupRoomSettings.canSave(lead.copy(leadMemberId = "BO"), original, members, false))
    }

    @Test
    fun `picking Lead starts with the first member and Everyone clears it`() {
        val d = GroupRoomSettings.withMode(GroupRoomContext(), GroupRouting.Lead, members)
        assertEquals("ann", d.leadMemberId)
        assertEquals("", GroupRoomSettings.withMode(d, GroupRouting.Auto, members).leadMemberId)
        assertEquals("bo", GroupRoomSettings.withMode(d.copy(leadMemberId = "bo"), GroupRouting.Lead, members).leadMemberId)
    }

    @Test
    fun `routing travels only when offered and changed`() {
        val o = GroupRoomContext(routing = GroupRouting.Auto)
        assertFalse(GroupRoomSettings.includesRouting(o.copy(purpose = "z"), o, true))
        assertTrue(GroupRoomSettings.includesRouting(o.copy(routing = GroupRouting.Everyone), o, true))
        assertFalse(GroupRoomSettings.includesRouting(o.copy(routing = GroupRouting.Everyone), o, false))
        assertTrue(GroupRoomSettings.includesRouting(o, null, true))
    }

    @Test
    fun `modes offer Everyone alone for a newer mode the host lists nothing for`() {
        val newer = GroupRoomContext(newerRouting = "swarm")
        assertEquals(listOf(GroupRouting.Everyone), GroupRoomSettings.modes(null, newer))
        assertEquals(listOf(GroupRouting.Everyone, GroupRouting.Auto), GroupRoomSettings.modes(listOf("everyone", "auto", "x"), newer))
        assertTrue(GroupRoomSettings.modes(null, GroupRoomContext()).isEmpty())
    }

    @Test
    fun `a bounded discussion can be continued until a stop or a newer message`() {
        val first = ev(1, "message.user", """{"text":"go","thread_id":"t1"}""")
        val bounded = ev(2, "room.activity", """{"status":"bounded","discussion_event_id":"e1","thread_id":"t1"}""", "gateway")
        val pauses = GroupRoomSettings.continuablePauses(listOf(first, bounded))
        assertEquals(GroupPause("e1", 1), pauses["e2"])

        val stopped = listOf(first, bounded, ev(3, "room.stop_requested"))
        assertTrue(GroupRoomSettings.continuablePauses(stopped).isEmpty())

        val replied = listOf(first, bounded, ev(3, "message.user", """{"text":"more","thread_id":"t1"}"""))
        assertTrue(GroupRoomSettings.continuablePauses(replied).isEmpty())

        val otherThread = listOf(first, bounded, ev(3, "message.user", """{"text":"x","thread_id":"t9"}"""))
        assertEquals(1, GroupRoomSettings.continuablePauses(otherThread).size)
    }

    @Test
    fun `a continue reopens the discussion and the next grant counts it`() {
        val first = ev(1, "message.user", """{"text":"go","thread_id":"t1"}""")
        val b1 = ev(2, "room.activity", """{"status":"bounded","discussion_event_id":"e1","thread_id":"t1"}""")
        val cont = ev(3, "room.continued", """{"discussion_event_id":"e1"}""")
        assertTrue(GroupRoomSettings.continuablePauses(listOf(first, b1, cont)).isEmpty())
        val b2 = ev(4, "room.activity", """{"status":"bounded","discussion_event_id":"e1","thread_id":"t1"}""")
        val pauses = GroupRoomSettings.continuablePauses(listOf(first, b1, cont, b2))
        assertEquals(2, pauses["e4"]?.grant)
        assertEquals(1, GroupRoomSettings.continuable(listOf(first, b1, cont, b2), 2).size)
        assertTrue(GroupRoomSettings.continuable(listOf(first, b1, cont, b2), 1).isEmpty())
        assertTrue(GroupRoomSettings.continuable(listOf(first, b1), null).isEmpty())
    }

    @Test
    fun `a pause whose message is out of the tail needs the complete log`() {
        val b = ev(5, "room.activity", """{"status":"bounded","discussion_event_id":"gone","thread_id":"t"}""")
        assertTrue(GroupRoomSettings.continuablePauses(listOf(b), complete = false).isEmpty())
        assertEquals(1, GroupRoomSettings.continuablePauses(listOf(b), complete = true).size)
    }

    @Test
    fun `settled activity is bookkeeping and bounded keeps a captioned row`() {
        val settled = ev(2, "room.activity", """{"status":"settled"}""")
        val bounded = ev(3, "room.activity", """{"status":"bounded","discussion_event_id":"e1"}""")
        assertFalse(GroupRoomSettings.isCaptionKind(settled))
        assertTrue(GroupRoomSettings.isCaptionKind(bounded))
        assertEquals("The conversation reached its turn limit.", GroupRoomSettings.caption(bounded, members))
        val rows = GroupTranscript.rows(listOf(settled, bounded, ev(4, "turn.settled")), members)
        assertEquals(1, rows.size)
        assertTrue((rows[0] as GroupRow.Caption).turnLimit)
    }

    @Test
    fun `assignment and routing captions name the members`() {
        val kept = ev(1, "room.assignment", """{"lead_member_id":"ann","member_ids":["ann"]}""")
        assertEquals("Ann is taking this.", GroupRoomSettings.caption(kept, members))
        val gave = ev(2, "room.assignment", """{"lead_member_id":"ann","member_ids":["bo"]}""")
        assertEquals("Ann gave this to Bo.", GroupRoomSettings.caption(gave, members))
        assertEquals("Assigned to everyone.", GroupRoomSettings.caption(ev(3, "room.routed", """{"everyone":true}"""), members))
        assertEquals("Assigned to Bo.", GroupRoomSettings.caption(ev(4, "room.routed", """{"member_ids":["bo"]}"""), members))
        assertEquals(
            "Couldn't choose who answers, so everyone will.",
            GroupRoomSettings.caption(ev(5, "room.routed", """{"fallback":true}"""), members),
        )
    }
}
