package app.conduit.android.data

import app.conduit.android.net.AuthMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.security.GeneralSecurityException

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

/** The unreadable-store retry, without Android: opening is a lambda. */
class OpenOrResetTest {

    @Test
    fun `opens on the first try without resetting`() {
        var opens = 0
        var resets = 0

        val value = openOrReset(open = { opens++; "prefs" }, reset = { resets++ })

        assertEquals("prefs", value)
        assertEquals(1, opens)
        assertEquals(0, resets)
    }

    @Test
    fun `a transient failure is retried without resetting`() {
        var opens = 0
        var resets = 0

        val value = openOrReset(
            open = {
                opens++
                if (opens == 1) throw SecurityException("not readable yet")
                "prefs"
            },
            reset = { resets++ },
        )

        assertEquals("prefs", value)
        assertEquals(2, opens)
        assertEquals(0, resets)
    }

    @Test
    fun `a persistent failure resets and opens once more`() {
        var opens = 0
        var resets = 0

        val value = openOrReset(
            open = {
                opens++
                if (opens <= 2) throw IOException("corrupt keyset")
                "empty prefs"
            },
            reset = { resets++ },
        )

        assertEquals("empty prefs", value)
        assertEquals(3, opens)
        assertEquals(1, resets)
    }

    @Test
    fun `a failure after the reset propagates`() {
        var opens = 0
        var resets = 0

        val thrown = assertThrows(GeneralSecurityException::class.java) {
            openOrReset(
                open = {
                    opens++
                    throw GeneralSecurityException("keystore unusable")
                },
                reset = { resets++ },
            )
        }

        assertEquals("keystore unusable", thrown.message)
        assertEquals(3, opens)
        assertEquals(1, resets)
    }
}
