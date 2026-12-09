package app.conduit.android.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The bot directory, after iOS BotDirectory.swift. */
class BotDirectoryTest {
    private fun obj(text: String) = Json.parseToJsonElement(text) as JsonObject

    private val entry = """{"id":"e1","title":"Passport scan","summary":"in the safe","relation":"maintains","category":"identity","sensitive":true,"via":"x",
        "visibility":{"level":"selected","own":"selected","bots":["b1","b2"]},"confirmed_at":1700000000,"needs_confirmation":false,
        "checked_at":1700000100,"check_ok":true,"found":3,"asked":1}"""

    @Test
    fun `an entry parses with its own setting, standing and file check`() {
        val hold = BotHold.parse(obj(entry))!!
        assertEquals("Passport scan", hold.title)
        assertEquals(BotHold.Relation.Maintains, hold.relation)
        assertEquals(BotDirectoryLevel.Selected, hold.level)
        assertEquals(BotDirectoryVisibility(BotDirectoryVisibility.Level.Selected, listOf("b1", "b2")), hold.own)
        assertEquals(BotHold.Standing.Confirmed(1_700_000_000L), hold.standing)
        assertEquals(BotHold.FileCheck(true, 1_700_000_100L), hold.fileCheck)
        assertEquals(3, hold.found)
        assertEquals("b1, Bee", BotHold.foundBy(hold, listOf(BotDirectoryBot("b1", "b1"), BotDirectoryBot("b2", "Bee"))))
    }

    @Test
    fun `an entry following its category has no bots of its own and flags set the standing`() {
        val following = BotHold.parse(obj("""{"id":"e","title":"t","category":"documents","visibility":{"level":"selected","own":"category","bots":["b1"]},"needs_confirmation":true,"confirmed_at":5}"""))!!
        assertEquals(BotDirectoryVisibility(BotDirectoryVisibility.Level.Category, emptyList()), following.own)
        assertEquals(BotHold.Standing.NeedsConfirmation(5L), following.standing)
        assertEquals(BotHold.Relation.Has, following.relation)
        assertNull(following.fileCheck)
        val moved = BotHold.parse(obj("""{"id":"e","title":"t","category":"c","visibility":{},"flag":"moved","flag_detail":"the NAS"}"""))!!
        assertEquals(BotHold.Standing.Moved("the NAS"), moved.standing)
        assertEquals(BotDirectoryLevel.Private, moved.level)
        assertEquals(BotHold.Standing.NoLongerHeld, BotHold.parse(obj("""{"id":"e","title":"t","category":"c","visibility":{},"flag":"no_longer_held"}"""))!!.standing)
        assertNull(BotHold.parse(obj("""{"id":"","title":"t","category":"c","visibility":{}}""")))
        assertNull(BotHold.parse(obj("""{"id":"e","title":"t","category":"c"}""")))
    }

    @Test
    fun `holds list keeps readable entries, default limit and bot names`() {
        val holds = BotHolds.parse(obj("""{"ok":true,"entries":[$entry,{"id":"bad"}],"bots":[{"profile":"b1","name":""},{"profile":""}]}"""))
        assertEquals(1, holds.entries.size)
        assertEquals(60, holds.limit)
        assertEquals(listOf(BotDirectoryBot("b1", "b1")), holds.bots)
        try { BotHolds.parse(obj("""{"ok":false}""")); fail() } catch (_: BotDirectoryMalformed) {}
        assertEquals(0, holds.without("e1").entries.size)
    }

    @Test
    fun `policy rows default by sensitivity and only selected keeps bots`() {
        val policy = BotDirectoryPolicy.parse(obj("""{"ok":true,"categories":[
            {"category":"health","sensitive":true,"level":"private"},
            {"category":"documents","level":"selected","bots":["b1"]},
            {"category":"finance","level":"my_bots","bots":["b1"],"default":"private"},
            {"category":"x","level":"nope"}],"bots":[{"profile":"b1","name":"One"}]}"""))
        assertEquals(3, policy.categories.size)
        assertEquals(BotDirectoryLevel.Private, policy.categories[0].defaultLevel)
        assertEquals(listOf("b1"), policy.categories[1].bots)
        assertEquals(BotDirectoryLevel.MyBots, policy.categories[1].defaultLevel)
        assertEquals(emptyList<String>(), policy.categories[2].bots)
        assertEquals(BotDirectoryLevel.Private, policy.categories[2].defaultLevel)
        val saved = policy.categories[2].copy(level = BotDirectoryLevel.Private)
        assertEquals(BotDirectoryLevel.Private, policy.replacing(saved).categories[2].level)
    }

    @Test
    fun `category titles fall back to the key`() {
        assertEquals("Identity documents", BotDirectoryCategories.title("identity"))
        assertEquals("zebra", BotDirectoryCategories.title("zebra"))
    }

    @Test
    fun `requests go to the right routes with the right bodies`() = runBlocking {
        val seen = ArrayList<List<Any?>>()
        val api = BotDirectoryApi { method, path, profile, _, body ->
            seen += listOf(method, path, profile, body)
            when {
                path.endsWith("/holds") -> obj("""{"ok":true,"entries":[],"bots":[]}""")
                path.endsWith("/remove") -> obj("""{"ok":true}""")
                path.endsWith("/visibility") -> obj("""{"ok":true,"entry":$entry}""")
                else -> obj("""{"ok":true,"category":{"category":"documents","level":"private"}}""")
            }
        }
        api.holds("ann")
        api.remove("e1", "ann")
        assertEquals("e1", api.setVisibility("e1", BotDirectoryVisibility(BotDirectoryVisibility.Level.MyBots), "ann").id)
        val saved = api.setPolicy("documents", BotDirectoryLevel.Private, listOf("ignored"), "ann")
        assertEquals("documents", saved.category)
        assertEquals(listOf("GET", BotDirectoryApi.HOLDS_PATH, "ann", null), seen[0])
        assertEquals("POST", seen[1][0]); assertEquals("${BotDirectoryApi.HOLDS_PATH}/remove", seen[1][1])
        val vis = seen[2][3] as JsonObject
        assertEquals("my_bots", (vis["visibility"] as JsonPrimitive).content)
        val policyBody = seen[3][3] as JsonObject
        assertEquals("private", (policyBody["level"] as JsonPrimitive).content)
        assertTrue((policyBody["bots"] as JsonArray).isEmpty())
    }
}
