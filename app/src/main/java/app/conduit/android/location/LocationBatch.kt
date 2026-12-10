package app.conduit.android.location

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.ZoneId
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow

/**
 * What one sealed upload says (iOS `Shared/Location/LocationBatch.swift`,
 * designs/location-v1-contract.md section 2), with the precision rules applied on
 * the phone before sealing. The host applies them again, so a bug here can't
 * widen what it keeps:
 *
 * - places: the saved place the fix is in, if any. No coordinates, no accuracy,
 *   no area, no distances.
 * - area: the coordinate rounded to 2 decimals (about 1 km), accuracy at least
 *   1000 m, the on-phone geocoded area, distances to saved places rounded to 100 m.
 * - precise: the coordinate and accuracy as measured, the area, distances rounded
 *   to 10 m, speed and course.
 * - Inside a private place, at any precision: that place's id and nothing else,
 *   so the host says "at a private place".
 */
data class LocationFixRecord(
    val id: String = LocationIds.fixId(),
    val source: LocationFixSource,
    val raw: LocationRawFix,
    val area: LocationArea? = null,
)

object LocationPrecisionRules {
    /** Area precision never claims better than this. */
    const val AREA_MINIMUM_ACCURACY = 1_000.0

    /** Past this accuracy (an approximate-only fix) a saved place can't be told apart from its neighbours: no place is named. */
    const val PLACE_MATCH_MAXIMUM_ACCURACY = 500.0

    /** What the host lists a private place as. English, like the relay's generic copy: it's the agent's text, not the app's. */
    const val PRIVATE_PLACE_NAME = "Private place"

    /** The saved place the fix is in: the one whose center is nearest relative to its radius. */
    fun containingPlace(raw: LocationRawFix, places: List<LocationSavedPlace>): LocationSavedPlace? {
        if (raw.accuracy > PLACE_MATCH_MAXIMUM_ACCURACY) return null
        return places
            .map { it to it.distanceTo(raw.latitude, raw.longitude) / it.radius }
            .filter { it.second <= 1 }
            .minByOrNull { it.second }?.first
    }

    /**
     * The private place the fix's raw coordinate falls in, whatever its accuracy:
     * where a private place is must never follow from a fix sent near it.
     */
    fun containingPrivatePlace(raw: LocationRawFix, places: List<LocationSavedPlace>): LocationSavedPlace? =
        places.filter { it.isPrivate }
            .map { it to it.distanceTo(raw.latitude, raw.longitude) / it.radius }
            .filter { it.second <= 1 }
            .minByOrNull { it.second }?.first

    /** Rounds half away from zero, as Swift's `rounded()`. */
    fun roundHalfAway(value: Double): Double = if (value < 0) -floor(-value + 0.5) else floor(value + 0.5)

    fun rounded(value: Double, decimals: Int): Double {
        val scale = 10.0.pow(decimals)
        return roundHalfAway(value * scale) / scale
    }

    fun roundedDistance(meters: Double, step: Double): Long = (roundHalfAway(meters / step) * step).toLong()

    /**
     * The `fix` object at the requested precision. [approximateOnly]: Android gave
     * only an approximate position, so no place is named and nothing is precise.
     */
    fun fixJson(
        fix: LocationFixRecord,
        requested: LocationPrecision,
        places: List<LocationSavedPlace>,
        approximateOnly: Boolean,
        zone: ZoneId,
    ): JsonObject {
        val precision = if (approximateOnly) requested.cappedAt(LocationPrecision.AREA) else requested
        val out = LinkedHashMap<String, JsonElement>()
        out["id"] = JsonPrimitive(fix.id)
        out["at"] = JsonPrimitive(LocationTime.format(fix.raw.timestampMillis, zone))
        out["source"] = JsonPrimitive(fix.source.wire)
        out["precision"] = JsonPrimitive(precision.wire)
        // Inside a private place only its id goes, even for a fix too rough to name an ordinary place.
        containingPrivatePlace(fix.raw, places)?.let {
            out["place_id"] = JsonPrimitive(it.id)
            return JsonObject(out)
        }
        if (!approximateOnly) {
            containingPlace(fix.raw, places)?.let { out["place_id"] = JsonPrimitive(it.id) }
        }
        if (precision == LocationPrecision.PLACES) return JsonObject(out)

        val step = if (precision == LocationPrecision.PRECISE) 10.0 else 100.0
        val distances = LinkedHashMap<String, JsonElement>()
        for (other in places) {
            if (other.isPrivate) continue
            distances[other.id] = JsonPrimitive(roundedDistance(other.distanceTo(fix.raw.latitude, fix.raw.longitude), step))
        }
        if (distances.isNotEmpty()) out["distances_m"] = JsonObject(distances)
        fix.area?.takeIf { !it.isEmpty }?.let { out["area"] = it.toWire() }

        when (precision) {
            LocationPrecision.AREA -> {
                out["lat"] = JsonPrimitive(rounded(fix.raw.latitude, 2))
                out["lon"] = JsonPrimitive(rounded(fix.raw.longitude, 2))
                out["accuracy_m"] = JsonPrimitive(roundHalfAway(max(AREA_MINIMUM_ACCURACY, fix.raw.accuracy)).toLong())
            }
            LocationPrecision.PRECISE -> {
                out["lat"] = JsonPrimitive(rounded(fix.raw.latitude, 6))
                out["lon"] = JsonPrimitive(rounded(fix.raw.longitude, 6))
                out["accuracy_m"] = JsonPrimitive(roundHalfAway(fix.raw.accuracy).toLong())
                fix.raw.speed?.let { out["speed_mps"] = JsonPrimitive(rounded(it, 1)) }
                fix.raw.course?.let { out["course"] = JsonPrimitive(rounded(it, 0)) }
            }
            LocationPrecision.PLACES -> Unit
        }
        return JsonObject(out)
    }

    /** The `places` list: names and kinds only. A private place is listed without its name or kind. */
    fun placesJson(places: List<LocationSavedPlace>): JsonArray = JsonArray(
        places.take(LocationSavedPlace.MAX_COUNT).map { place ->
            JsonObject(
                mapOf(
                    "id" to JsonPrimitive(place.id),
                    "name" to JsonPrimitive(if (place.isPrivate) PRIVATE_PLACE_NAME else place.name.take(LocationSavedPlace.MAX_NAME_LENGTH)),
                    "kind" to JsonPrimitive(if (place.isPrivate) LocationPlaceKind.OTHER.wire else place.kind.wire),
                    "private" to JsonPrimitive(place.isPrivate),
                ),
            )
        },
    )

    /** Changes when anything the host keeps about the places changes. */
    fun placesDigest(places: List<LocationSavedPlace>): String =
        places.take(LocationSavedPlace.MAX_COUNT).joinToString("\n") { place ->
            val name = if (place.isPrivate) PRIVATE_PLACE_NAME else place.name.take(LocationSavedPlace.MAX_NAME_LENGTH)
            val kind = if (place.isPrivate) LocationPlaceKind.OTHER.wire else place.kind.wire
            listOf(place.id, name, kind, if (place.isPrivate) "1" else "0").joinToString("|")
        }
}

/** One upload's plaintext. */
data class LocationBatch(
    val batchId: String = LocationIds.batchId(),
    val sentAtMillis: Long,
    val settings: LocationSharingSettings,
    val zone: ZoneId = ZoneId.systemDefault(),
    val approximateOnly: Boolean = false,
    /** The saved places, when the host's copy needs replacing. */
    val places: List<LocationSavedPlace>? = null,
    /** All saved places, for naming the place a fix is in and distances. */
    val knownPlaces: List<LocationSavedPlace> = emptyList(),
    val fix: LocationFixRecord? = null,
    val events: List<LocationPlaceEvent> = emptyList(),
    val locateId: String? = null,
    /** What this phone can answer for the host. Android answers no maps lookups, so none. */
    val features: List<String> = PHONE_FEATURES,
    /** The live voice modes the user lets read the shared location; every batch carries it, an empty list takes it back. */
    val voiceReaders: List<String> = emptyList(),
    /**
     * Walking past (LocationSpots): the shops this phone came near, and how
     * many it can watch. Set (even empty) when it watches shops for Pulse, so
     * the host's answer carries a sealed list of what to watch.
     */
    val spotEntries: List<LocationSpotEntry>? = null,
    val spotsRoom: Int? = null,
) {
    fun toJson(): JsonObject {
        val sharing = LinkedHashMap(settings.toWire(sentAtMillis, zone))
        if (features.isNotEmpty()) sharing["features"] = JsonArray(features.map { JsonPrimitive(it) })
        sharing["voice_readers"] = JsonArray(voiceReaders.map { JsonPrimitive(it) })
        val out = LinkedHashMap<String, JsonElement>()
        out["batch_id"] = JsonPrimitive(batchId)
        out["sent_at"] = JsonPrimitive(LocationTime.format(sentAtMillis, zone))
        out["sharing"] = JsonObject(sharing)
        places?.let { out["places"] = LocationPrecisionRules.placesJson(it) }
        fix?.let {
            out["fix"] = LocationPrecisionRules.fixJson(it, settings.precisionFor(it.source), knownPlaces, approximateOnly, zone)
        }
        if (events.isNotEmpty()) out["events"] = JsonArray(events.map { it.toWire(zone) })
        locateId?.let { out["locate_id"] = JsonPrimitive(it) }
        spotEntries?.let { entries -> out["spot_entries"] = JsonArray(entries.map { it.toJson(zone) }) }
        spotsRoom?.let { out["spots_room"] = JsonPrimitive(it) }
        return JsonObject(out)
    }

    fun plaintext(): ByteArray = toJson().toString().toByteArray(Charsets.UTF_8)

    companion object {
        /** iOS answers "maps" (MapKit lookups); Android has no maps answer yet, so it says nothing. */
        val PHONE_FEATURES: List<String> = emptyList()
    }
}
