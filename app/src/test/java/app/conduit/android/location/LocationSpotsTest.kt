package app.conduit.android.location

import app.conduit.android.push.NotificationE2E
import com.google.crypto.tink.subtle.ChaCha20Poly1305
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** Walking past (iOS `LocationSpotsTests`): the sealed reply, the watches, the entry and the watcher state. */
class LocationSpotsTest {
    private val utc = ZoneId.of("UTC")

    private fun reply(json: String): List<LocationSpotWatch> =
        LocationSpotWatch.parse(Json.parseToJsonElement(json).jsonObject, LocationHostDates::parse)

    @Test fun `valid watches parse, circles are clamped and a bad spot is dropped not the rest`() {
        val watches = reply(
            """
            {"spots":[
              {"id":"0.c1","query":"pharmacy","until":"2026-10-28T09:00:00+01:00","intent":"errand","radius":{"walk":10,"drive":90000}},
              {"id":"nope","query":"florist","until":"2026-10-28T00:00:00Z","radius":{"walk":750,"drive":3000}},
              {"id":"0.i2","query":"","until":"2026-10-28T00:00:00Z","radius":{"walk":750,"drive":3000}},
              {"id":"1.i3","query":"Costco","until":"soon","radius":{"walk":100,"drive":100}},
              {"id":"1.i4","query":"Costco","until":"2026-10-28T00:00:00Z"},
              {"id":"2.c9","query":"florist","until":"2026-10-28T00:00:00.250Z","intent":"whenever","radius":{"walk":750,"drive":3000}}
            ]}
            """.trimIndent(),
        )
        assertEquals(listOf("0.c1", "2.c9"), watches.map { it.id })
        assertEquals(50.0, watches[0].walkRadius, 0.0)
        assertEquals(5_000.0, watches[0].driveRadius, 0.0)
        assertEquals(5_000.0, watches[0].radius(driving = true), 0.0)
        assertEquals(750.0, watches[0].radius(driving = false), 50.0)
        assertEquals("errand", watches[0].intent)
        // An intent the app doesn't know (or none) is an opportunity; fractions parse too.
        assertEquals("opportunity", watches[1].intent)
        assertEquals(1_793_145_600_250L, watches[1].untilMillis)
    }

    @Test fun `at most six watches are read, query length and id shape are held`() {
        val spots = (0 until 7).joinToString(",") { index ->
            """{"id":"0.c$index","query":"q$index","until":"2026-10-28T00:00:00Z","radius":{"walk":100,"drive":200}}"""
        }
        assertEquals(6, reply("""{"spots":[$spots]}""").size)
        val tooLong = "x".repeat(LocationSpotWatch.MAX_QUERY_LENGTH + 1)
        assertTrue(reply("""{"spots":[{"id":"0.c1","query":"$tooLong","until":"2026-10-28T00:00:00Z","radius":{"walk":100,"drive":200}}]}""").isEmpty())
        assertTrue(reply("""{"spots":"nope"}""").isEmpty())
        assertTrue(reply("""{}""").isEmpty())

        assertTrue(LocationSpotWatch.isWatchId("0.c12"))
        assertTrue(LocationSpotWatch.isWatchId("12.i123456789012"))
        assertFalse(LocationSpotWatch.isWatchId("123.c1"))
        assertFalse(LocationSpotWatch.isWatchId("0.x1"))
        assertFalse(LocationSpotWatch.isWatchId("0.c"))
        assertFalse(LocationSpotWatch.isWatchId("0.c1234567890123"))
        assertFalse(LocationSpotWatch.isWatchId("s_0123456789abcdef01234567"))
    }

    @Test fun `an entry goes on the wire rounded, truncated and without coordinates`() {
        val entry = LocationSpotEntry(
            id = "s_test1",
            spotId = "0.c12",
            name = "Bloom & Co " + "x".repeat(200),
            atMillis = 1_760_430_000_000L,
            fixAtMillis = 1_760_430_009_000L,
            distance = 412.4,
            accuracy = 8.6,
            speed = 1.26,
            radius = 750.0,
        )
        val json = entry.toJson(utc)
        assertEquals("s_test1", json["id"]!!.let { (it as JsonPrimitive).contentOrNull })
        assertEquals("0.c12", (json["spot_id"] as JsonPrimitive).contentOrNull)
        assertEquals(LocationSpotEntry.MAX_NAME_LENGTH, (json["name"] as JsonPrimitive).contentOrNull!!.length)
        assertEquals("750", (json["radius_m"] as JsonPrimitive).contentOrNull)
        assertEquals("412", (json["distance_m"] as JsonPrimitive).contentOrNull)
        assertEquals("9", (json["accuracy_m"] as JsonPrimitive).contentOrNull)
        assertEquals(1.3, (json["speed_mps"] as JsonPrimitive).doubleOrNull!!, 0.0)
        assertEquals("2025-10-14T08:20:00Z", (entry.toJson(utc)["at"] as JsonPrimitive).contentOrNull)
        assertTrue(json["fix_at"] != null)
        // No coordinates, ever.
        assertNull(json["lat"])
        assertNull(json["lon"])
        assertNull(json["latitude"])
        assertNull(json["longitude"])
        // A negative accuracy or speed (no fix) is left out rather than sent.
        val bare = entry.copy(accuracy = -1.0, speed = -1.0, distance = null, fixAtMillis = null).toJson(utc)
        assertNull(bare["accuracy_m"])
        assertNull(bare["speed_mps"])
        assertNull(bare["distance_m"])
        assertNull(bare["fix_at"])
        // A fresh entry's id is s_ plus 24 hex digits.
        assertTrue(Regex("^s_[0-9a-f]{24}$").matches(LocationSpotEntry(spotId = "0.c1", name = "Shop", atMillis = 0, radius = 100.0).id))
    }

    @Test fun `the sealed spots reply opens round trip and a tampered batch does not`() {
        val keyBytes = ByteArray(32) { it.toByte() }
        val key = SealingScheme.SessionKey("kid1", keyBytes, "dev1")
        val plaintext = """{"spots":[{"id":"0.c12","query":"florist","until":"2026-10-28T00:00:00Z","radius":{"walk":750,"drive":3000}}]}"""
            .toByteArray(Charsets.UTF_8)
        val aad = "conduit-location/1\nspots\nkid=kid1\ndev=dev1\nbatch=batch1".toByteArray()
        assertTrue(
            LocationCrypto.scheme.taggedAad("spots", "kid1", "dev1", "batch1").contentEquals(aad),
        )
        val sealed = ChaCha20Poly1305(keyBytes).encrypt(plaintext, aad)
        val reply = JsonObject(
            mapOf(
                "nonce" to JsonPrimitive(NotificationE2E.base64Url(sealed.copyOfRange(0, 12))),
                "ct" to JsonPrimitive(NotificationE2E.base64Url(sealed.copyOfRange(12, sealed.size))),
            ),
        )
        val opened = LocationCrypto.openSpotsReply(reply, key, "batch1")
        assertEquals(plaintext.toString(Charsets.UTF_8), opened?.toString(Charsets.UTF_8))
        val watches = LocationSpotWatch.parse(
            Json.parseToJsonElement(opened!!.toString(Charsets.UTF_8)).jsonObject,
            LocationHostDates::parse,
        )
        assertEquals(listOf("0.c12"), watches.map { it.id })
        assertEquals("florist", watches[0].query)
        // Another batch's reply doesn't open (the AAD binds the batch), nor a missing or malformed one.
        assertNull(LocationCrypto.openSpotsReply(reply, key, "batch2"))
        assertNull(LocationCrypto.openSpotsReply(null, key, "batch1"))
        assertNull(LocationCrypto.openSpotsReply(JsonObject(mapOf("nonce" to JsonPrimitive("AAAA"))), key, "batch1"))
    }

    @Test fun `the notifier's spots vector opens and parses`() {
        // tests/location_vector.json "spots" in hermes-conduit-notifier (as in iOS LocationSpotsTests).
        val kid = "4186c0bc93b7b264b5991464ab3e4c1f"
        val keyHex = "e97fd9902f44b9a9c5ffacd40612f58a471a56b5ab28c6e66f87efc04840fa6e"
        val keyBytes = keyHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val key = SealingScheme.SessionKey(kid, keyBytes, "device-vector-1")
        val reply = JsonObject(
            mapOf<String, kotlinx.serialization.json.JsonElement>(
                "nonce" to JsonPrimitive("AAAAAAAAAAAAAAAB"),
                "ct" to JsonPrimitive(
                    "RSb-7Nwq_9jt-B7HWAv_SPltlJEc6LxRt7X3SZpkRAPmQpIwx2XqSgbozttH4e7PXIBz7--wx6SvijJ4rB52grSIcH1P5lW--qyBlDHqv8LF8X36fLS865DAjZ1lHblttmF43FSZy6jgBAUa4kWH3830Do-kgxQGJqhlLIsAmlKOJZYXJwtuI4MbFThcMw6ZptFoTpazrq8FEoHF_G0",
                ),
            ),
        )
        val opened = LocationCrypto.openSpotsReply(reply, key, "batch-vector-1")
        val watches = LocationSpotWatch.parse(
            Json.parseToJsonElement(opened!!.toString(Charsets.UTF_8)).jsonObject,
            LocationHostDates::parse,
        )
        assertEquals(1, watches.size)
        assertEquals("0.c12", watches[0].id)
        assertEquals("florist", watches[0].query)
        assertEquals("opportunity", watches[0].intent)
        assertEquals(750.0, watches[0].walkRadius, 0.0)
        assertEquals(3_000.0, watches[0].driveRadius, 0.0)
        assertEquals(1_793_145_600_000L, watches[0].untilMillis)
        assertNull(LocationCrypto.openSpotsReply(reply, key, "batch-vector-2"))
    }

    @Test fun `watcher state survives its stored json and drops what it cannot read`() {
        val state = PulseSpotState(
            watches = listOf(
                LocationSpotWatch("0.c12", "florist", 1_800_000_000_000L, "errand", 750.0, 3_000.0),
            ),
            spots = listOf(PulseSpotState.Spot("s1", "0.c12", "Bloom & Co", 51.53, -0.07, 750.0)),
            inside = mapOf("s1" to true),
            searchLatitude = 51.5,
            searchLongitude = -0.12,
            searchedAtMillis = 1_760_430_000_000L,
            driving = true,
        )
        val back = PulseSpotState.fromJson(Json.parseToJsonElement(state.toJson().toString()))
        assertEquals(state, back)
        assertEquals(PulseSpotState(), PulseSpotState.fromJson(null))
        assertEquals(PulseSpotState(), PulseSpotState.fromJson(JsonObject(emptyMap())))
        val broken = Json.parseToJsonElement(
            """{"watches":[{"id":"0.c1"}],"spots":[{"id":"s1","watchId":"0.c1","name":"x","latitude":1.0,"longitude":2.0,"radius":100.0}],"inside":{"s1":true}}""",
        ).jsonObject
        val read = PulseSpotState.fromJson(broken)
        assertTrue(read.watches.isEmpty())
        assertEquals(1, read.spots.size)
        assertEquals(mapOf("s1" to true), read.inside)
    }

    @Test fun `unsent entries are kept once and the newest few`() {
        var unsent = mutableListOf<LocationSpotEntry>()
        fun keep(entry: LocationSpotEntry) {
            if (unsent.any { it.id == entry.id }) return
            unsent = (unsent + entry).sortedBy { it.atMillis }.takeLast(LocationSpotEntry.MAX_UNSENT).toMutableList()
        }
        for (index in 0 until LocationSpotEntry.MAX_UNSENT + 3) {
            keep(
                LocationSpotEntry(
                    id = "s_$index", spotId = "0.c1", name = "Shop",
                    atMillis = 1_760_430_000_000L + index * 1_000L, radius = 100.0,
                ),
            )
        }
        keep(LocationSpotEntry(id = "s_22", spotId = "0.c1", name = "Shop", atMillis = 1_760_430_000_000L, radius = 100.0))
        assertEquals(LocationSpotEntry.MAX_UNSENT, unsent.size)
        assertEquals("s_3", unsent.first().id)
        assertEquals(
            unsent.map { it.id },
            unsent.mapNotNull { LocationSpotEntry.fromStoredJson(Json.parseToJsonElement(it.toStoredJson().toString()))?.id },
        )
    }
}
