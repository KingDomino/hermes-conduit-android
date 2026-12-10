package app.conduit.android.data

import app.conduit.android.proto.SessionSummary
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** iOS `isPulseHomeChat` (PulseFeed.swift): Pulse's own chat never lists as a chat. */
class SessionManagementTest {

    private fun row(id: String = "home1", profile: String? = null) = SessionSummary(
        id = id,
        title = "Pulse",
        preview = null,
        updatedAt = null,
        profile = profile,
        archived = false,
    )

    @Test
    fun theHomeChatMatchesOnItsIdAndProfile() {
        assertTrue(SessionManagement.isPulseHome(row(), "home1", "default"))
        assertTrue(SessionManagement.isPulseHome(row(profile = "conduit-chan"), "home1", "conduit-chan"))
        // iOS profilesMatch trims and compares case-insensitively.
        assertTrue(SessionManagement.isPulseHome(row(profile = " Conduit-Chan "), "home1", "conduit-chan"))
    }

    @Test
    fun anotherChatsRowOrAnotherProfileStaysListed() {
        assertFalse(SessionManagement.isPulseHome(row(id = "other"), "home1", "default"))
        // The same id under a different profile is that profile's own chat.
        assertFalse(SessionManagement.isPulseHome(row(profile = "mira"), "home1", "conduit-chan"))
        assertFalse(SessionManagement.isPulseHome(row(), "home1", "conduit-chan"))
    }

    @Test
    fun noHomeChatKnownHidesNothing() {
        assertFalse(SessionManagement.isPulseHome(row(), null, "default"))
        assertFalse(SessionManagement.isPulseHome(row(), "", "default"))
        assertFalse(SessionManagement.isPulseHome(row(), "  ", null))
    }

    @Test
    fun aBlankHomeProfileIsTheDefaultProfileTheFeedRunsIn() {
        assertTrue(SessionManagement.isPulseHome(row(), "home1", null))
        assertTrue(SessionManagement.isPulseHome(row(), "home1", ""))
        assertTrue(SessionManagement.isPulseHome(row(profile = "default"), "home1", null))
    }
}
