package app.conduit.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The device's own installation id for the plugin's `present/exchange`: made
 * once, kept, and in the shape the store accepts
 * (`present_store.py:162`, `^[A-Za-z0-9_-]{8,64}$`). iOS makes its own with
 * `UUID().uuidString` and keeps it in UserDefaults
 * (`AgentSettings.swift:268-273`).
 */
class InstallationIdTest {

    private val shape = Regex("^[A-Za-z0-9_-]{8,64}$")

    @Test
    fun `an id already kept is reused`() {
        var saved: String? = null

        assertEquals("install-1", InstallationId.keep("install-1") { saved = it })

        assertNull(saved)
    }

    @Test
    fun `a missing or unusable id is made and saved`() {
        for (stored in listOf(null, "", "short", "has space", "punctuation!", "x".repeat(65))) {
            var saved: String? = null

            val id = InstallationId.keep(stored) { saved = it }

            assertEquals("saved $stored", saved, id)
            assertTrue("shape of $id", shape.matches(id))
        }
    }

    @Test
    fun `a made id is a fresh one each time`() {
        val first = InstallationId.make()
        val second = InstallationId.make()

        assertTrue(shape.matches(first))
        assertTrue(first != second)
    }
}
