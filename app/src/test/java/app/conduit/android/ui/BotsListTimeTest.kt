package app.conduit.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotsListTimeTest {
    private val now = 1_800_000_000_000L

    @Test
    fun `unset or zero is no time`() {
        assertNull(BotsListTime.label(null, now))
        assertNull(BotsListTime.label(0.0, now))
    }

    @Test
    fun `seconds and milliseconds both read`() {
        assertEquals(1_700_000_000_000L, BotsListTime.millis(1_700_000_000.0))
        assertEquals(1_700_000_000_000L, BotsListTime.millis(1_700_000_000_000.0))
    }

    @Test
    fun `recent times read as now, minutes and hours`() {
        assertEquals("now", BotsListTime.label((now - 30_000) / 1000.0, now))
        assertEquals("14m", BotsListTime.label((now - 14 * 60_000) / 1000.0, now))
        assertEquals("3h", BotsListTime.label((now - 3 * 3_600_000L) / 1000.0, now))
    }
}
