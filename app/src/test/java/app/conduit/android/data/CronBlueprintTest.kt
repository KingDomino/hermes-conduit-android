package app.conduit.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Hermes' blueprint catalog, after iOS `CronBlueprint` (CronJobDraft.swift:444-540). */
class CronBlueprintTest {

    private fun read(json: String) = CronParse.blueprints(Json.parseToJsonElement(json).jsonObject)

    @Test
    fun `blueprints read in Hermes' order with their fields`() {
        val blueprints = read(
            """{"blueprints":[
                {"key":"morning","title":"Morning brief","description":"A short daily report",
                 "category":"reports","scheduleHuman":"weekdays at 08:00",
                 "fields":[
                   {"name":"time","type":"time","label":"Time","default":"08:00"},
                   {"name":"days","type":"weekdays","default":"weekdays","options":["everyday","weekdays","weekends"]},
                   {"name":"deliver","type":"enum","default":"local","options":["local","telegram"],"optional":true},
                   {"name":"note","type":"text","default":3,"help":"What to say"}
                 ]},
                {"title":"No key"},
                {"key":"plain"}
            ]}""",
        )
        assertEquals(listOf("morning", "plain"), blueprints.map { it.key })
        val brief = blueprints.first()
        assertEquals("Morning brief", brief.title)
        assertEquals("A short daily report", brief.summary)
        assertEquals("reports", brief.category)
        assertEquals("weekdays at 08:00", brief.scheduleText)
        assertEquals(listOf("time", "days", "deliver", "note"), brief.fields.map { it.name })
        assertEquals(CronBlueprint.Kind.TIME, brief.fields[0].kind)
        assertEquals("08:00", brief.fields[0].defaultValue)
        assertEquals(CronBlueprint.Kind.WEEKDAYS, brief.fields[1].kind)
        assertEquals(listOf("everyday", "weekdays", "weekends"), brief.fields[1].options)
        assertEquals(true, brief.fields[2].optional)
        assertEquals("What to say", brief.fields[3].help)
        // A number default reads as its digits, as iOS' NSNumber.stringValue does.
        assertEquals("3", brief.fields[3].defaultValue)
        // A blueprint with only a key keeps the key as its title and has no fields.
        assertEquals("plain", blueprints[1].title)
        assertEquals(emptyList<CronBlueprint.Field>(), blueprints[1].fields)
    }

    @Test
    fun `a field of an unknown type and a repeated name are dropped`() {
        val blueprint = read(
            """{"blueprints":[{"key":"k","fields":[
                {"name":"a","type":"time"},
                {"name":"a","type":"text"},
                {"name":"b","type":"slider"},
                {"type":"text"}
            ]}]}""",
        ).single()
        assertEquals(listOf("a"), blueprint.fields.map { it.name })
        // A missing label reads as the field's name.
        assertEquals("a", blueprint.fields.single().label)
    }

    @Test
    fun `defaults and instantiate values leave blanks out`() {
        val blueprint = read(
            """{"blueprints":[{"key":"k","fields":[
                {"name":"time","type":"time","default":"09:00"},
                {"name":"note","type":"text","default":"","optional":true}
            ]}]}""",
        ).single()
        assertEquals(mapOf("time" to "09:00", "note" to ""), blueprint.defaultValues())
        val values = CronBlueprint.instantiateValues(mapOf("time" to " 10:30 ", "note" to "  "), blueprint.fields)
        assertEquals(mapOf("time" to "10:30"), values)
        assertEquals(emptyMap<String, String>(), CronBlueprint.instantiateValues(emptyMap(), blueprint.fields))
    }

    @Test
    fun `a clock reads HH MM`() {
        assertEquals(8 to 5, CronBlueprint.clock("08:05"))
        assertEquals(23 to 59, CronBlueprint.clock("23:59"))
        assertNull(CronBlueprint.clock("24:00"))
        assertNull(CronBlueprint.clock("8"))
        assertNull(CronBlueprint.clock("eight"))
        assertEquals("08:05", CronBlueprint.clockText(8, 5))
        assertEquals("23:59", CronBlueprint.clockText(23, 59))
    }
}
