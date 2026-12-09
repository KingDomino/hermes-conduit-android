package app.conduit.android.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class HealthSampleBucketsTest {
    private val tokyo = ZoneId.of("Asia/Tokyo")
    private fun at(h: Int, m: Int = 0, day: Int = 9) = ZonedDateTime.of(2026, 12, day, h, m, 0, 0, tokyo).toInstant().toEpochMilli()

    @Test fun `hourly buckets take min avg max and leave empty hours out`() {
        val samples = listOf(HealthSample(at(8, 5), 60.0, "a"), HealthSample(at(8, 50), 80.0, "a"), HealthSample(at(10, 1), 70.0, "b"))
        val out = HealthSampleBuckets.stats(samples, HealthGrain.HOUR, at(0), at(23), tokyo)
        assertEquals(2, out.size)
        assertEquals(at(8), out[0].startMillis); assertEquals(at(9), out[0].endMillis)
        assertEquals(60.0, out[0].min!!, 0.0); assertEquals(70.0, out[0].avg!!, 0.0); assertEquals(80.0, out[0].max!!, 0.0)
        assertEquals("a", out[0].source)
        assertNull(out[0].sum)
    }

    @Test fun `daily buckets follow the local day and the range is half open`() {
        val samples = listOf(HealthSample(at(0, 0), 1.0), HealthSample(at(23, 59), 3.0), HealthSample(at(0, 0, day = 10), 100.0))
        val out = HealthSampleBuckets.stats(samples, HealthGrain.DAY, at(0), at(0, 0, day = 10), tokyo)
        assertEquals(1, out.size)
        assertEquals(2.0, out[0].avg!!, 0.0)
        assertEquals(at(0, 0, day = 10), out[0].endMillis)
    }
}
