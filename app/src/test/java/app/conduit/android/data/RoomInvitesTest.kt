package app.conduit.android.data

import app.conduit.android.net.DashboardHttpException
import app.conduit.android.proto.BotProfile
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.util.Locale

/** Room invites (the invited side), after iOS GroupChatModelsTests+Invites. */
class RoomInvitesTest {
    private fun obj(text: String) = Json.parseToJsonElement(text) as JsonObject

    private val choices = """{"tools":"talk","share":"helps","search_chats":false,"takes_part":"asked","daily_limit":20,"note":"n","run_work":true,"custom_tools":["a"]}"""

    private fun invite(status: String = "waiting", extra: String = "") = RoomInvitesApi.parseInvite(
        obj(
            """{"link":"L1","room_id":"r1","name":"Trip","from":"Mona","status":"$status","slots":2,"expires_at":1800000000,
               "people":["Kaz"],"agents":[{"display_name":"Host bot"}],
               "profiles":[{"profile":"ann","choices":$choices},{"profile":"bad","choices":{"tools":"talk"}},{"profile":"ann","choices":$choices}]$extra}""",
        ),
    )!!

    @Test
    fun `parses an invite and keeps only profiles with readable choices once`() {
        val i = invite()
        assertEquals("L1/r1", i.id)
        assertEquals("Mona", i.from)
        assertEquals(listOf("Kaz"), i.people)
        assertEquals(listOf("Host bot"), i.hostAgents)
        assertEquals(2, i.places)
        assertEquals(1_800_000_000L, i.expiresAtSeconds)
        assertEquals(listOf("ann"), i.profiles)
        val c = i.choices.getValue("ann")
        assertEquals("asked", c.takesPart)
        assertEquals(20, c.dailyLimit)
        assertEquals(true, c.runWork)
        assertEquals(listOf("a"), c.customTools)
        assertFalse(c.saved)
    }

    @Test
    fun `an invite without a room link name or status is left out of the list`() {
        val list = RoomInvitesApi.parseList(obj("""{"ok":true,"invites":[{"link":"L","room_id":"r","name":"x","status":"waiting"},{"link":"","room_id":"r","name":"x","status":"waiting"},{"room_id":"r"}]}"""))
        assertEquals(1, list.size)
        try { RoomInvitesApi.parseList(obj("""{"ok":false}""")); throw AssertionError() } catch (_: RoomInviteMalformed) {}
    }

    @Test
    fun `rows keep waiting and joined and hide removed or dismissed finished ones`() {
        val all = listOf(
            invite("waiting"), invite("joined"), invite("started"), invite("declined"), invite("left"),
            invite("cancelled"), invite("lapsed"), invite("ended"), invite("whatever"),
        ).mapIndexed { n, i -> i.copy(roomId = "r$n") }
        assertEquals(
            listOf("waiting", "joined", "started", "cancelled", "lapsed", "ended"),
            RoomInviteRows.rows(all, emptySet()).map { it.status },
        )
        val dismissed = setOf(all[2].id)
        assertEquals(5, RoomInviteRows.rows(all, dismissed).size)
        assertEquals(4, RoomInviteRows.rows(all.map { if (it.status == "ended") it.copy(removed = true) else it }, dismissed).size)
        assertFalse(RoomInviteRows.canRemove(all[0]))
        assertTrue(RoomInviteRows.canRemove(all[2]))
    }

    @Test
    fun `join limits follow places and the five agent cap`() {
        assertTrue(RoomInviteLimits.canPick(0, 2))
        assertFalse(RoomInviteLimits.canPick(2, 2))
        assertFalse(RoomInviteLimits.canPick(5, 9))
        assertFalse(RoomInviteLimits.canJoin(0, 3))
        assertTrue(RoomInviteLimits.canJoin(3, 3))
        assertFalse(RoomInviteLimits.canJoin(4, 3))
        assertEquals(setOf("x"), RoomInviteLimits.unlisted(setOf("x", "ann"), listOf("ann")))
    }

    @Test
    fun `status lines`() {
        assertEquals("Mona invited you", RoomInviteText.line(invite()))
        assertEquals("Someone you've linked with invited you", RoomInviteText.line(invite().copy(from = "")))
        assertEquals("Mona took it back", RoomInviteText.line(invite("cancelled", ",\"reason\":\"withdrawn\"")))
        assertEquals("Mona took your agents out", RoomInviteText.line(invite("ended", ",\"reason\":\"removed\"")))
        assertEquals("You left", RoomInviteText.line(invite("left").copy(justMe = true)))
        assertEquals("Your agents left", RoomInviteText.line(invite("left")))
        assertEquals("It ended", RoomInviteText.line(invite("brand-new")))
        val row = RoomInviteText.rowLine(invite(), Locale.US, ZoneId.of("UTC"))
        assertTrue(row, row.startsWith("Mona invited you, answer by "))
        assertEquals("You joined, waiting for the room to start", RoomInviteText.rowLine(invite("joined")))
    }

    @Test
    fun `a 504 is still sending, other failures say joining or declining`() {
        assertTrue(RoomInviteText.answerRefusal(DashboardHttpException(504, "x"), true).startsWith("Your Hermes is still sending"))
        assertEquals("Could not join: boom", RoomInviteText.answerRefusal(java.io.IOException("boom"), true))
        assertEquals("Could not decline: boom", RoomInviteText.answerRefusal(java.io.IOException("boom"), false))
    }

    @Test
    fun `answer body carries link room agents choices and just me`() = runBlocking {
        var captured: Pair<String, JsonObject?>? = null
        val api = RoomInvitesApi { method, path, body ->
            captured = "$method $path" to body
            obj("""{"ok":true,"invite":{"link":"L1","room_id":"r1","name":"Trip","status":"joined"}}""")
        }
        val bot = BotProfile(name = "ann", botTitle = "Ann")
        val agents = RoomInviteAgent.agents(listOf(bot), mapOf("ann" to invite().choices.getValue("ann")))!!
        val answered = api.answer(invite(), agents)
        assertEquals("joined", answered.status)
        assertEquals("POST ${RoomInvitesApi.PATH}/answer", captured!!.first)
        val body = captured!!.second!!
        assertEquals("L1", (body["link"] as kotlinx.serialization.json.JsonPrimitive).content)
        val agent = (body["agents"] as kotlinx.serialization.json.JsonArray)[0] as JsonObject
        assertEquals("ann", (agent["profile"] as kotlinx.serialization.json.JsonPrimitive).content)
        assertNotNull(agent["choices"])
        assertNull(body["just_me"])
        api.answer(invite(), emptyList(), justMe = true)
        assertNotNull(captured!!.second!!["just_me"])
    }

    @Test
    fun `agents are null when a bot has no choices`() {
        val bot = BotProfile(name = "ann", botTitle = "Ann")
        assertNull(RoomInviteAgent.agents(listOf(bot), emptyMap()))
    }

    @Test
    fun `note is cut at the plugin's code point limit and steps include the current value`() {
        val long = "😀".repeat(1100)
        assertEquals(1000, RoomChoices.clippedNote(long).codePointCount(0, RoomChoices.clippedNote(long).length))
        assertEquals("short", RoomChoices.clippedNote("short"))
        assertEquals(listOf(5, 10, 20, 33, 40, 80, 150, 300, 500), RoomChoices.dailyLimitSteps(33))
    }

    @Test
    fun `adopting an answered invite replaces it or goes first`() {
        val a = invite().copy(roomId = "a")
        val b = invite().copy(roomId = "b")
        val answered = b.copy(status = "joined")
        assertEquals(listOf(a, answered), listOf(a, b).adopting(answered))
        assertEquals(listOf(answered, a), listOf(a).adopting(answered))
    }
}
