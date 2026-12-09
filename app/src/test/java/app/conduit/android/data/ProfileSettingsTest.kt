package app.conduit.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The profile settings model, ported from iOS AppState+ProfileConfig.swift. */
class ProfileSettingsTest {

    private fun obj(json: String): JsonObject = Json.parseToJsonElement(json) as JsonObject

    private fun field(
        key: String,
        control: ProfileSettingControl,
        requiresSchema: Boolean = false,
    ) = ProfileSettingField(key, "Label", "Help", control, requiresSchema)

    @Test
    fun `reads a nested value by dot key`() {
        val config = obj("""{"memory":{"provider":"openai","memory_enabled":true}}""")

        assertEquals(
            ProfileSettingValue.Text("openai"),
            ProfileSettings.readValue(config, "memory.provider"),
        )
        assertEquals(
            ProfileSettingValue.Bool(true),
            ProfileSettings.readValue(config, "memory.memory_enabled"),
        )
        assertNull(ProfileSettings.readValue(config, "memory.missing"))
        assertNull(ProfileSettings.readValue(config, "not.there"))
    }

    @Test
    fun `reads a JSON boolean as a bool and a number as a number`() {
        val config = obj("""{"count":300,"ratio":0.8,"switch":true,"flag":false,"one":1}""")

        assertEquals(ProfileSettingValue.Number(300.0), ProfileSettings.readValue(config, "count"))
        assertEquals(ProfileSettingValue.Number(0.8), ProfileSettings.readValue(config, "ratio"))
        assertEquals(ProfileSettingValue.Bool(true), ProfileSettings.readValue(config, "switch"))
        assertEquals(ProfileSettingValue.Bool(false), ProfileSettings.readValue(config, "flag"))
        // A count of 1 is a number, not a switch (iOS AnyCodable.isBoolean).
        assertEquals(ProfileSettingValue.Number(1.0), ProfileSettings.readValue(config, "one"))
    }

    @Test
    fun `a string that says true stays text`() {
        val config = obj("""{"a":"true","b":"1"}""")

        assertEquals(ProfileSettingValue.Text("true"), ProfileSettings.readValue(config, "a"))
        assertEquals(ProfileSettingValue.Text("1"), ProfileSettings.readValue(config, "b"))
    }

    @Test
    fun `a json null reads as unset`() {
        val config = obj("""{"memory":{"provider":null}}""")

        assertNull(ProfileSettings.readValue(config, "memory.provider"))
    }

    @Test
    fun `writes a nested value and keeps every other key`() {
        val config = obj(
            """{"model":"m","memory":{"provider":"old","user_profile_enabled":true,"extra":7},"other":[1,2]}""",
        )

        val updated = ProfileSettings.writeValue(
            config,
            "memory.provider",
            ProfileSettingValue.Text("new"),
        )!!

        val memory = updated["memory"] as JsonObject
        assertEquals("new", (memory["provider"] as JsonPrimitive).content)
        assertTrue((memory["user_profile_enabled"] as JsonPrimitive).boolean)
        assertEquals(7.0, (memory["extra"] as JsonPrimitive).double, 0.0)
        assertEquals("m", (updated["model"] as JsonPrimitive).content)
        assertEquals("[1,2]", updated["other"].toString())
    }

    @Test
    fun `writes a key whose parent is missing`() {
        val updated = ProfileSettings.writeValue(
            obj("""{"model":"m"}"""),
            "delegation.max_iterations",
            ProfileSettingValue.Number(250.0),
        )!!

        val delegation = updated["delegation"] as JsonObject
        assertEquals(250.0, (delegation["max_iterations"] as JsonPrimitive).double, 0.0)
        assertEquals("m", (updated["model"] as JsonPrimitive).content)
    }

    @Test
    fun `a string list round trips`() {
        val updated = ProfileSettings.writeValue(
            obj("""{"command_allowlist":["ls"]}"""),
            "command_allowlist",
            ProfileSettingValue.StringList(listOf("git status", "make")),
        )!!
        val value = ProfileSettings.readValue(updated, "command_allowlist")

        assertEquals(
            ProfileSettingValue.StringList(listOf("git status", "make")),
            value,
        )
        assertEquals("git status\nmake", value?.textValue)
    }

    @Test
    fun `a stray number in a list reads as text`() {
        val config = obj("""{"list":["a",3]}""")

        assertEquals(
            ProfileSettingValue.StringList(listOf("a", "3")),
            ProfileSettings.readValue(config, "list"),
        )
    }

    @Test
    fun `thinking reads from display and writes back into it`() {
        val config = obj(
            """{"display":{"show_reasoning":false,"conduit_thinking_on_request":false,"other":1}}""",
        )
        assertEquals(
            ProfileSettingValue.Text(ProfileSettings.REASONING_OFF),
            ProfileSettings.readValue(config, ProfileSettings.REASONING_DISPLAY_KEY),
        )

        val onRequest = ProfileSettings.writeValue(
            config,
            ProfileSettings.REASONING_DISPLAY_KEY,
            ProfileSettingValue.Text(ProfileSettings.REASONING_ON_REQUEST),
        )!!
        val display = onRequest["display"] as JsonObject
        assertEquals(false, (display["show_reasoning"] as JsonPrimitive).boolean)
        assertEquals(true, (display["conduit_thinking_on_request"] as JsonPrimitive).boolean)
        assertEquals(1.0, (display["other"] as JsonPrimitive).double, 0.0)

        // Show leaves Conduit's own key as it was, so leaving Show goes back to it.
        val show = ProfileSettings.writeValue(
            onRequest,
            ProfileSettings.REASONING_DISPLAY_KEY,
            ProfileSettingValue.Text(ProfileSettings.REASONING_SHOW),
        )!!
        val showDisplay = show["display"] as JsonObject
        assertEquals(true, (showDisplay["show_reasoning"] as JsonPrimitive).boolean)
        assertEquals(true, (showDisplay["conduit_thinking_on_request"] as JsonPrimitive).boolean)
    }

    @Test
    fun `thinking defaults to show and on request to on`() {
        assertEquals(
            ProfileSettingValue.Text(ProfileSettings.REASONING_SHOW),
            ProfileSettings.readValue(obj("{}"), ProfileSettings.REASONING_DISPLAY_KEY),
        )
        assertEquals(
            ProfileSettingValue.Text(ProfileSettings.REASONING_ON_REQUEST),
            ProfileSettings.readValue(
                obj("""{"display":{"show_reasoning":false}}"""),
                ProfileSettings.REASONING_DISPLAY_KEY,
            ),
        )
    }

    @Test
    fun `open tool cards reads expand_tools and the running key`() {
        assertEquals(
            ProfileSettingValue.Text(ProfileSettings.TOOL_CARDS_ALWAYS),
            ProfileSettings.readValue(
                obj("""{"display":{"expand_tools":true}}"""),
                ProfileSettings.TOOL_CARDS_OPEN_KEY,
            ),
        )
        assertEquals(
            ProfileSettingValue.Text(ProfileSettings.TOOL_CARDS_RUNNING),
            ProfileSettings.readValue(obj("{}"), ProfileSettings.TOOL_CARDS_OPEN_KEY),
        )
        assertEquals(
            ProfileSettingValue.Text(ProfileSettings.TOOL_CARDS_NEVER),
            ProfileSettings.readValue(
                obj("""{"display":{"expand_tools":false,"conduit_open_running_steps":false}}"""),
                ProfileSettings.TOOL_CARDS_OPEN_KEY,
            ),
        )

        val never = ProfileSettings.writeValue(
            obj("""{"display":{"expand_tools":true}}"""),
            ProfileSettings.TOOL_CARDS_OPEN_KEY,
            ProfileSettingValue.Text(ProfileSettings.TOOL_CARDS_NEVER),
        )!!
        val display = never["display"] as JsonObject
        assertEquals(false, (display["expand_tools"] as JsonPrimitive).boolean)
        assertEquals(false, (display["conduit_open_running_steps"] as JsonPrimitive).boolean)
    }

    @Test
    fun `an unknown thinking choice cannot be written`() {
        assertNull(
            ProfileSettings.writeValue(
                obj("{}"),
                ProfileSettings.REASONING_DISPLAY_KEY,
                ProfileSettingValue.Text("sometimes"),
            ),
        )
    }

    @Test
    fun `an empty schema shows every field`() {
        val schema = ProfileConfigSchema()
        val required = field("sessions.auto_archive", ProfileSettingControl.Toggle(false), requiresSchema = true)

        assertEquals(required, schema.resolve(required))
    }

    @Test
    fun `a schema hides keys it lacks when the field requires it`() {
        val schema = ProfileConfigSchema.fromJson(
            obj("""{"fields":{"terminal.cwd":{"type":"string"}}}"""),
        )

        assertNull(schema.resolve(field("terminal.persistent_shell", ProfileSettingControl.Toggle(true), true)))
        assertNotNull(schema.resolve(field("terminal.cwd", ProfileSettingControl.Text(""), false)))
        // A field the schema lacks but doesn't require stays.
        assertNotNull(schema.resolve(field("security.redact_secrets", ProfileSettingControl.Toggle(true), false)))
    }

    @Test
    fun `a schema fills an empty options list`() {
        val schema = ProfileConfigSchema.fromJson(
            obj("""{"fields":{"updates.non_interactive_local_changes":{"type":"select","options":["stash","discard"]}}}"""),
        )
        val resolved = schema.resolve(
            field(
                "updates.non_interactive_local_changes",
                ProfileSettingControl.Options(emptyList(), "stash"),
                requiresSchema = true,
            ),
        )

        assertEquals(
            ProfileSettingControl.Options(listOf("stash", "discard"), "stash"),
            resolved?.control,
        )
    }

    @Test
    fun `number text keeps whole numbers whole`() {
        assertEquals("300", ProfileSettingValue.numberText(300.0))
        assertEquals("0.8", ProfileSettingValue.numberText(0.8))
        assertEquals("0", ProfileSettingValue.numberText(0.0))
    }

    @Test
    fun `parse number accepts a comma and refuses nonsense`() {
        assertEquals(300.0, ProfileSettingValue.parseNumber(" 300 ")!!, 0.0)
        assertEquals(0.8, ProfileSettingValue.parseNumber("0,8")!!, 0.0)
        assertEquals(0.8, ProfileSettingValue.parseNumber("0.8")!!, 0.0)
        assertNull(ProfileSettingValue.parseNumber(""))
        assertNull(ProfileSettingValue.parseNumber("1,2,3"))
        assertNull(ProfileSettingValue.parseNumber("1.2,3"))
        assertNull(ProfileSettingValue.parseNumber("NaN"))
        assertNull(ProfileSettingValue.parseNumber("Infinity"))
    }

    @Test
    fun `a legacy context engine shows as compressor`() {
        assertEquals("compressor", ProfileSettings.shownValue("context.engine", "default"))
        assertEquals("compressor", ProfileSettings.shownValue("context.engine", "custom"))
        assertEquals("compressor", ProfileSettings.shownValue("context.engine", "compressor"))
        assertEquals("manual", ProfileSettings.shownValue("approvals.mode", "manual"))
    }

    @Test
    fun `choice labels come from the iOS display map`() {
        assertEquals("Manual", ProfileSettings.labelFor("approvals.mode", "manual"))
        assertEquals("Automatic", ProfileSettings.labelFor("agent.image_input_mode", "auto"))
        assertEquals("Default", ProfileSettings.labelFor("display.personality", ""))
        assertEquals("Default", ProfileSettings.labelFor("anything", ""))
        assertEquals("custom", ProfileSettings.labelFor("anything", "custom"))
    }

    @Test
    fun `dynamic options fill memory, context and personality`() {
        val config = obj("""{"agent":{"personalities":{"noir":{},"helpful":{}}}}""")
        val plugins = obj(
            """{"providers":{"memory_options":[{"name":"zep","status":"ready"},{"name":"off","status":"missing"}],"context_options":[{"name":"compressor"},{"name":"smart"}]}}""",
        )

        val options = ProfileSettings.options(config, plugins)

        assertEquals(listOf("helpful", "noir"), options.personalities)
        assertEquals(listOf("zep"), options.memoryProviders)
        assertEquals(listOf("compressor", "smart"), options.contextEngines)

        val memory = field("memory.provider", ProfileSettingControl.Options(emptyList(), ""))
        assertEquals(listOf("zep"), ProfileSettings.choices(memory, options))

        val personality = field("display.personality", ProfileSettingControl.Options(emptyList(), ""))
        assertTrue(ProfileSettings.choices(personality, options).containsAll(listOf("", "helpful", "noir")))
    }

    @Test
    fun `each page carries the iOS keys`() {
        assertEquals(
            listOf(
                "display.personality",
                "timezone",
                "conduit.reasoning_display",
                "display.tool_progress",
                "conduit.tool_cards_open",
                "display.memory_notifications",
                "agent.image_input_mode",
                "sessions.auto_archive",
                "sessions.auto_archive_days",
            ),
            ProfileSettingsPage.CHAT.keys,
        )
        assertEquals("Chat", ProfileSettingsPage.CHAT.title)
        assertEquals("Hermes", ProfileSettingsPage.CHAT.fieldsHeader)

        assertEquals(listOf("Memory", "Context", "Delegation"), ProfileSettingsPage.MEMORY.sections.map { it.title })
        assertEquals(listOf("Workspace", "Safety", "Browser"), ProfileSettingsPage.WORKSPACE.sections.map { it.title })
        assertEquals(
            listOf("Runtime", "Terminal", "Files & output", "Updates"),
            ProfileSettingsPage.ADVANCED.sections.map { it.title },
        )
        assertEquals("Memory & delegation", ProfileSettingsPage.MEMORY.title)
        assertEquals("Approvals & safety", ProfileSettingsPage.WORKSPACE.title)
        assertEquals("Advanced", ProfileSettingsPage.ADVANCED.title)
    }
}

/** The Models & providers page's own fields (iOS `SettingsView.modelFields`). */
class ProfileSettingsModelPageTest {
    @Test
    fun `the model page lists Fast mode and Context window under Speed and limits`() {
        val page = ProfileSettingsPage.MODEL
        assertEquals("Models & providers", page.title)
        assertEquals("Speed & limits", page.fieldsHeader)
        assertEquals(listOf("agent.service_tier", "model_context_length"), page.keys)
        assertEquals(emptyList<ProfileSettingSection>(), page.sections)
        assertEquals("Fast mode", page.fields[0].label)
        assertEquals(true, page.fields.all { it.requiresSchema })
    }
}
