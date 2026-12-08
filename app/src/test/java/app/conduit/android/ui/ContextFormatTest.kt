package app.conduit.android.ui

import app.conduit.android.proto.SessionUsage
import app.conduit.android.proto.WorkspaceEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Plan 2 task 2.7: the Context sheet's and folder picker's small formatters. */
class ContextFormatTest {

    @Test
    fun `prompt cache time left uses hours and minutes`() {
        val now = 1_000_000.0
        assertEquals("<1 min", promptCacheTimeLeft(now + 59, now))
        assertEquals("4 min", promptCacheTimeLeft(now + 4 * 60, now))
        assertEquals("1 hr, 5 min", promptCacheTimeLeft(now + 65 * 60, now))
        assertEquals("2 hr", promptCacheTimeLeft(now + 120 * 60, now))
        assertEquals("<1 min", promptCacheTimeLeft(now - 10, now))
    }

    @Test
    fun `usage cost says what hermes priced`() {
        assertEquals("Not reported by this host", usageCost(SessionUsage()))
        assertEquals(
            "Included in your plan",
            usageCost(SessionUsage(costStatus = SessionUsage.CostStatus.Included)),
        )
        assertEquals(
            "At least $1.50",
            usageCost(SessionUsage(costUSD = 1.5, costStatus = SessionUsage.CostStatus.Partial)),
        )
        assertEquals(
            "Not reported by this host",
            usageCost(SessionUsage(costUSD = null, costStatus = SessionUsage.CostStatus.Actual)),
        )
    }

    @Test
    fun `parent folder walks up the host path`() {
        assertEquals("/src", parentWorkspacePath("/src/app/"))
        assertEquals("/", parentWorkspacePath("/src"))
        assertEquals("~", parentWorkspacePath("app"))
        assertNull(parentWorkspacePath("~"))
        assertNull(parentWorkspacePath(""))
    }

    @Test
    fun `the host home folder takes a real path from its first entry`() {
        val entries = listOf(WorkspaceEntry("app", "/src/app", isDirectory = true))
        assertEquals("/src", listedFolder("~", entries))
        assertEquals("/src/app", listedFolder("/src/app", entries))
        assertEquals("~", listedFolder("~", emptyList()))
    }
}
