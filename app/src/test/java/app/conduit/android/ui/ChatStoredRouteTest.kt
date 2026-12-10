package app.conduit.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

class ChatStoredRouteTest {

    private val stored = "20261201_102828_12a6b6"

    @Test
    fun `a chat with no profile named needs no profile argument`() {
        assertEquals("chat/$stored", ChatStoredRoute.build(stored))
        assertEquals("chat/$stored", ChatStoredRoute.build(stored, null))
        assertEquals("chat/$stored", ChatStoredRoute.build(stored, ""))
        assertEquals("chat/$stored", ChatStoredRoute.build(stored, "  "))
    }

    @Test
    fun `an explicit default profile carries too`() {
        // When the dashboard's sign-in profile is another one (saved as
        // conduit-chan), dropping an explicit default would resume a
        // default-profile chat (Pulse's home chat) in the wrong store.
        assertEquals("chat/$stored?profile=default", ChatStoredRoute.build(stored, "default"))
        assertEquals("default", ChatStoredRoute.profile("default"))
    }

    @Test
    fun `a chat in another profile carries it in the route`() {
        assertEquals("chat/$stored?profile=mira", ChatStoredRoute.build(stored, "mira"))
    }

    @Test
    fun `an odd profile name survives the route encoded`() {
        val name = "mira bot/&?=#"
        val route = ChatStoredRoute.build(stored, name)
        assertTrue(route.startsWith("chat/$stored?profile="))
        val raw = route.substringAfter("profile=")
        assertFalse(raw.contains(' '))
        // The nav host decodes the argument before the chat reads it.
        val decoded = URLDecoder.decode(raw, StandardCharsets.UTF_8.name())
        assertEquals(name, decoded)
        assertEquals(name, ChatStoredRoute.profile(decoded))
    }

    @Test
    fun `the route's profile argument reads back as the chat's own profile`() {
        assertEquals("mira", ChatStoredRoute.profile("mira"))
        assertEquals("mira", ChatStoredRoute.profile(" mira "))
        assertNull(ChatStoredRoute.profile(null))
        assertNull(ChatStoredRoute.profile(""))
    }

    @Test
    fun `the pattern registers the stored id and the optional profile`() {
        assertEquals("chat/{stored}?profile={profile}", ChatStoredRoute.PATTERN)
        assertEquals("stored", ChatStoredRoute.ARG_STORED)
        assertEquals("profile", ChatStoredRoute.ARG_PROFILE)
    }
}
