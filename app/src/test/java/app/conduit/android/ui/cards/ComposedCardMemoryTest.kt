package app.conduit.android.ui.cards

import app.conduit.android.proto.Cards
import app.conduit.android.proto.ComposedCard
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What a composed card keeps while it's drawn again (iOS `RichCardFieldMemory`, `RichCardTapMemory`). */
class ComposedCardMemoryTest {

    private fun card(text: String = "a"): ComposedCard = Cards.cards(
        Json.parseToJsonElement(
            """[{"type":"composed","sections":[{"items":[
                {"kind":"field","id":"f","input":"text"},
                {"kind":"button","label":"$text","action":"tap","id":"go"}]}]}]""",
        ),
    ).single() as ComposedCard

    @Test
    fun `typed values come back for the same card in the same chat only`() {
        val memory = ComposedFieldMemory()
        memory.keep(card(), "chat-1", mapOf("f" to "hello"), open = true)
        assertEquals(ComposedFieldMemory.Kept(mapOf("f" to "hello"), true), memory.kept(card(), "chat-1"))
        assertNull(memory.kept(card(), "chat-2"))
        assertNull(memory.kept(card("changed"), "chat-1"))
        assertNull(memory.kept(card(), ""))
    }

    @Test
    fun `fifty cards are kept and the least recent goes first`() {
        val memory = ComposedFieldMemory()
        for (n in 1..51) memory.keep(card("c$n"), "chat", mapOf("f" to "$n"), open = false)
        assertNull(memory.kept(card("c1"), "chat"))
        assertEquals("2", memory.kept(card("c2"), "chat")?.values?.get("f"))
        assertEquals("51", memory.kept(card("c51"), "chat")?.values?.get("f"))
    }

    @Test
    fun `a sent tap shows for two minutes and one on its way never lapses`() {
        var now = 1_000L
        val memory = ComposedTapMemory { now }
        val key = memory.key(card(), "go", "chat")
        assertNull(memory.state(key))
        memory.set(key, ComposedTapMemory.State.Sending)
        now += 10 * 60_000
        assertEquals(ComposedTapMemory.State.Sending, memory.state(key))
        memory.set(key, ComposedTapMemory.State.Sent)
        now += 119_000
        assertEquals(ComposedTapMemory.State.Sent, memory.state(key))
        now += 2_000
        assertNull(memory.state(key))
    }

    @Test
    fun `a failed tap is forgotten and another chat's tap is its own`() {
        val memory = ComposedTapMemory { 0L }
        val here = memory.key(card(), "go", "chat-1")
        memory.set(here, ComposedTapMemory.State.Sending)
        assertNull(memory.state(memory.key(card(), "go", "chat-2")))
        assertNull(memory.state(memory.key(card("new"), "go", "chat-1")))
        memory.set(here, null)
        assertNull(memory.state(here))
    }
}
