package app.conduit.android.data

import app.conduit.android.net.AuthMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CredentialStoreTest {

    @Test
    fun `in memory store saves loads and clears`() {
        val store: CredentialStore = InMemoryCredentialStore()
        assertNull(store.load())

        val token = Credentials(baseUrl = "http://127.0.0.1:9119", mode = AuthMode.Token("abc"), profile = "default")
        store.save(token)
        assertEquals(token, store.load())

        val loopback = Credentials(baseUrl = "http://127.0.0.1:9119", mode = null, profile = "work")
        store.save(loopback)
        assertEquals(loopback, store.load())

        val password = Credentials(
            baseUrl = "https://e.com/hermes",
            mode = AuthMode.Password("u", "p"),
            profile = "default",
        )
        store.save(password)
        assertEquals(password, store.load())

        store.clear()
        assertNull(store.load())
    }

    @Test
    fun `clear ends the sign-in but keeps the address and username, forget removes them`() {
        val store = InMemoryCredentialStore()
        store.save(Credentials("https://e.com/hermes", AuthMode.Password("alice", "p"), profile = "work"))

        store.clear()

        assertNull(store.load())
        assertEquals(RememberedDashboard("https://e.com/hermes", "alice"), store.rememberedDashboard())

        store.forgetDashboard()
        assertNull(store.rememberedDashboard())
        assertNull(store.load())
    }

    @Test
    fun `profile defaults to default`() {
        val c = Credentials(baseUrl = "http://127.0.0.1:9119", mode = null)
        assertEquals("default", c.profile)
    }
}
