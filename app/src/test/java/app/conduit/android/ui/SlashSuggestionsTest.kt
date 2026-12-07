package app.conduit.android.ui

import app.conduit.android.proto.Parse
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The composer's slash list, against the recorded `commands_catalog.json`. */
class SlashSuggestionsTest {

    private val catalog = Parse.slashCatalog(
        Json.parseToJsonElement(
            javaClass.classLoader!!.getResource("fixtures/plan2/commands_catalog.json")!!.readText(),
        ),
    )

    @Test
    fun `typing a slash prefix lists matching commands and aliases`() {
        val rows = SlashSuggest.suggestions("/st", catalog.commands, catalog.subcommands)
        val names = rows.map { it.name }
        assertTrue("status" in names)
        assertTrue("steer" in names)
        assertTrue("stop" in names)
        assertFalse("new" in names)

        val byAlias = SlashSuggest.suggestions("/q", catalog.commands, catalog.subcommands)
        assertTrue("queue" in byAlias.map { it.name })
    }

    @Test
    fun `a bare slash lists the whole catalog`() {
        assertEquals(catalog.commands, SlashSuggest.suggestions("/", catalog.commands, catalog.subcommands))
    }

    @Test
    fun `plain text offers nothing`() {
        assertTrue(SlashSuggest.suggestions("hello", catalog.commands, catalog.subcommands).isEmpty())
    }

    @Test
    fun `a command's argument word offers its subcommands`() {
        val rows = SlashSuggest.suggestions("/fast ul", catalog.commands, catalog.subcommands)
        assertEquals(listOf("/fast ultrafast", "/fast ultra"), rows.map { "/${it.name}" })
        assertTrue(SlashSuggest.suggestions("/fast ", catalog.commands, catalog.subcommands).size >= 9)
    }

    @Test
    fun `reads as slash command only when the slash leads`() {
        assertTrue(SlashSuggest.readsAsSlashCommand("  /status"))
        assertFalse(SlashSuggest.readsAsSlashCommand("hi /status"))
        assertEquals("title", SlashSuggest.slashPrefix("/title"))
        assertEquals(null, SlashSuggest.slashPrefix("/title Re"))
    }

    @Test
    fun `blockquote puts every line behind a marker and keeps blank lines inside`() {
        assertEquals(">  a\n>\n> b", ChatQuote.blockquote("\n a \n\nb \n"))
        assertEquals("", ChatQuote.blockquote("   \n\n"))
        assertEquals("> one", ChatQuote.blockquote("one"))
    }

    @Test
    fun `inserting a quote keeps the draft above it`() {
        assertEquals("> hi\n\n", ChatQuote.inserting("> hi", ""))
        assertEquals("draft\n\n> hi\n\n", ChatQuote.inserting("> hi", "draft"))
        assertEquals("draft\n\n> hi\n\n", ChatQuote.inserting("> hi", "draft  \n"))
        assertEquals("draft", ChatQuote.inserting("", "draft"))
    }
}
