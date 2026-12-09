package app.conduit.android.health

import java.time.Instant
import java.time.ZoneId

/** A single reading: when and how much. */
data class HealthSample(val timeMillis: Long, val value: Double, val source: String? = null)

/**
 * Min, average and max per hour or day for point readings (Health Connect has no
 * aggregate for most of them), in the user's time zone. Empty buckets are left out.
 */
object HealthSampleBuckets {
    fun stats(samples: List<HealthSample>, grain: HealthGrain, fromMillis: Long, toMillis: Long, zone: ZoneId): List<HealthBucket> {
        val inRange = samples.filter { it.timeMillis in fromMillis until toMillis }
        val groups = inRange.groupBy { start(it.timeMillis, grain, zone) }
        return groups.keys.sorted().map { start ->
            val g = groups.getValue(start)
            val values = g.map { it.value }
            HealthBucket(
                startMillis = start,
                endMillis = end(start, grain, zone),
                min = values.min(),
                avg = values.sum() / values.size,
                max = values.max(),
                source = g.mapNotNull { it.source }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key,
            )
        }
    }

    fun start(millis: Long, grain: HealthGrain, zone: ZoneId): Long {
        val at = Instant.ofEpochMilli(millis).atZone(zone)
        return when (grain) {
            HealthGrain.HOUR -> at.toLocalDate().atTime(at.hour, 0).atZone(zone).toInstant().toEpochMilli()
            else -> at.toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        }
    }

    fun end(startMillis: Long, grain: HealthGrain, zone: ZoneId): Long {
        val at = Instant.ofEpochMilli(startMillis).atZone(zone)
        return (if (grain == HealthGrain.HOUR) at.plusHours(1) else at.plusDays(1)).toInstant().toEpochMilli()
    }
}
