package app.conduit.android.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hermes versions against the 0.21.6 that keeps change monitors (iOS `cronVersionAtLeast`). */
class CronVersionTest {

    @Test
    fun `a release or a later one counts`() {
        assertTrue(CronVersion.atLeast("0.21.6", "0.21.6"))
        assertTrue(CronVersion.atLeast("0.21.7", "0.21.6"))
        assertTrue(CronVersion.atLeast("0.22.0", "0.21.6"))
        assertTrue(CronVersion.atLeast("1.0.0", "0.21.6"))
        assertTrue(CronVersion.atLeast("0.22", "0.21.6"))
    }

    @Test
    fun `an older one does not`() {
        assertFalse(CronVersion.atLeast("0.21.5", "0.21.6"))
        assertFalse(CronVersion.atLeast("0.20.99", "0.21.6"))
        assertFalse(CronVersion.atLeast("0.21", "0.21.6"))
        assertFalse(CronVersion.atLeast("0.9.9", "0.21.6"))
    }

    @Test
    fun `a canary suffix counts as its release`() {
        assertTrue(CronVersion.atLeast("0.21.6-rc1", "0.21.6"))
        assertTrue(CronVersion.atLeast("0.21.6+build7", "0.21.6"))
    }

    @Test
    fun `an unreadable version is never enough`() {
        assertFalse(CronVersion.atLeast(null, "0.21.6"))
        assertFalse(CronVersion.atLeast("", "0.21.6"))
        assertFalse(CronVersion.atLeast("café", "0.21.6"))
        assertFalse(CronVersion.atLeast("0.21.x", "0.21.6"))
    }
}
