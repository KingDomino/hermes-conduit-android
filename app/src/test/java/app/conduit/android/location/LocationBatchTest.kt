package app.conduit.android.location

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** A batch says it watches shops only when it does (iOS `LocationBatch` spot fields). */
class LocationBatchTest {
    private val utc = ZoneId.of("UTC")

    private fun batch(entries: List<LocationSpotEntry>? = null, room: Int? = null) = LocationBatch(
        sentAtMillis = 1_760_430_000_000L,
        settings = LocationSharingSettings(),
        zone = utc,
        spotEntries = entries,
        spotsRoom = room,
    )

    @Test fun `spot entries and room appear only when set, even empty`() {
        val absent = batch().toJson()
        assertNull(absent["spot_entries"])
        assertNull(absent["spots_room"])

        val watching = batch(entries = emptyList(), room = 8).toJson()
        assertEquals(JsonArray(emptyList()), watching["spot_entries"])
        assertEquals("8", watching["spots_room"]!!.jsonPrimitive.contentOrNull)

        val entry = LocationSpotEntry(
            id = "s_test1", spotId = "0.c12", name = "Bloom & Co",
            atMillis = 1_760_430_000_000L, fixAtMillis = 1_760_430_009_000L,
            distance = 412.4, accuracy = 8.6, speed = 1.26, radius = 750.0,
        )
        val withEntry = batch(entries = listOf(entry), room = 8).toJson()
        val entries = withEntry["spot_entries"] as? JsonArray
        assertEquals(1, entries!!.size)
        val one = entries[0].jsonObject
        assertEquals("s_test1", one["id"]!!.jsonPrimitive.contentOrNull)
        assertEquals("0.c12", one["spot_id"]!!.jsonPrimitive.contentOrNull)
        assertEquals("Bloom & Co", one["name"]!!.jsonPrimitive.contentOrNull)
        assertEquals("412", one["distance_m"]!!.jsonPrimitive.contentOrNull)
        assertEquals("9", one["accuracy_m"]!!.jsonPrimitive.contentOrNull)
        assertEquals("750", one["radius_m"]!!.jsonPrimitive.contentOrNull)
        assertTrue(one["fix_at"] != null)
        assertNull(one["lat"])
        assertNull(one["lon"])
    }
}
