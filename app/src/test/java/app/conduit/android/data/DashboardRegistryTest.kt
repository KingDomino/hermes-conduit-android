package app.conduit.android.data

import app.conduit.android.net.AuthMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardRegistryTest {
    private fun registry(storage: RegistryStorage = InMemoryRegistryStorage()): DashboardRegistry {
        var n = 0
        return DashboardRegistry(storage) { "id${++n}" }
    }

    private val home = Credentials("https://home.ts.net:9443", AuthMode.Password("nick", "pw"))
    private val work = Credentials("https://work.example.com", AuthMode.Token("tok"), requireBiometric = true)

    @Test
    fun aSignInAddsTheDashboardAndMakesItActive() {
        val r = registry()
        r.upsert(home)
        assertEquals(1, r.dashboards().size)
        assertEquals("id1", r.activeId())
        assertEquals("nick", r.active()?.username)
        assertEquals(home, r.active()?.credentials())
    }

    @Test
    fun theSameAddressUpdatesInsteadOfDuplicating() {
        val r = registry()
        r.upsert(home)
        r.upsert(home.copy(baseUrl = "https://HOME.ts.net:9443/", mode = AuthMode.Password("nick", "new")))
        assertEquals(1, r.dashboards().size)
        assertEquals("new", (r.active()?.credentials()?.mode as AuthMode.Password).pass)
    }

    @Test
    fun twoDashboardsKeepTheirOwnSignInsAndSwitchingOnlyMovesActive() {
        val r = registry()
        r.upsert(home)
        r.upsert(work)
        assertEquals(2, r.dashboards().size)
        assertEquals("id2", r.activeId())
        r.setActive("id1")
        assertEquals(home, r.entry("id1")?.credentials())
        assertEquals(work, r.entry("id2")?.credentials())
        assertTrue(r.entry("id2")!!.requireBiometric)
    }

    @Test
    fun signOutKeepsTheEntryWithoutItsSecrets() {
        val r = registry()
        r.upsert(home)
        r.signOutActive()
        val e = r.entry("id1")!!
        assertFalse(e.signedIn)
        assertNull(e.credentials())
        assertEquals("nick", e.username)
        assertEquals("", e.password)
    }

    @Test
    fun aTokenSignInKeepsTheUsernameLastTypedHere() {
        val r = registry()
        r.upsert(home)
        r.upsert(home.copy(mode = AuthMode.Token("t")))
        assertEquals("nick", r.active()?.username)
    }

    @Test
    fun removeDropsTheEntryAndClearsActiveOnlyWhenItWasActive() {
        val r = registry()
        r.upsert(home)
        r.upsert(work)
        r.remove("id1")
        assertEquals("id2", r.activeId())
        r.removeActive()
        assertNull(r.activeId())
        assertTrue(r.dashboards().isEmpty())
    }

    @Test
    fun renameKeepsAcrossSignInsAndBlankGoesBackToTheHost() {
        val r = registry()
        r.upsert(home)
        r.rename("id1", "  Home  ")
        assertEquals("Home", r.entry("id1")?.displayName)
        r.upsert(home)
        assertEquals("Home", r.entry("id1")?.displayName)
        r.rename("id1", "")
        assertEquals("home.ts.net:9443", r.entry("id1")?.displayName)
    }

    @Test
    fun setActiveIgnoresUnknownIds() {
        val r = registry()
        r.upsert(home)
        r.setActive("nope")
        assertEquals("id1", r.activeId())
        r.setActive(null)
        assertNull(r.activeId())
    }

    @Test
    fun persistsThroughItsStorageAndSurvivesGarbage() {
        val storage = InMemoryRegistryStorage()
        registry(storage).upsert(work)
        val again = registry(storage)
        assertEquals(work, again.active()?.credentials())
        storage.write("not json")
        assertTrue(registry(storage).dashboards().isEmpty())
    }

    @Test
    fun wrapperMirrorsSaveSignOutAndRemove() {
        val r = registry()
        val store = RegistryCredentialStore(InMemoryCredentialStore(), r)
        store.save(home)
        store.save(work)
        assertEquals(2, r.dashboards().size)
        store.clear()
        assertNull(store.load())
        assertFalse(r.entry("id2")!!.signedIn)
        assertTrue(r.entry("id1")!!.signedIn)
        r.setActive("id1")
        store.forgetDashboard()
        assertEquals(listOf("id2"), r.dashboards().map { it.id })
    }
}
