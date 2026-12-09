package app.conduit.android.ui

import app.conduit.android.proto.BotProfile
import org.junit.Assert.assertEquals
import org.junit.Test

class ComposerPlaceholderTest {

    // --- the placeholder names the chat's bot (iOS composerPlaceholder) ---

    @Test
    fun `a bot in the roster names the composer`() {
        val roster = listOf(
            BotProfile(name = "curie", displayName = "curie", botTitle = "Curie Lab"),
            BotProfile(name = "atlas"),
        )
        assertEquals("Curie Lab", ComposerPlaceholder.agentName("curie", roster))
        assertEquals("Atlas", ComposerPlaceholder.agentName("atlas", roster))
    }

    @Test
    fun `a profile not in the roster shows its name capitalized`() {
        val roster = listOf(BotProfile(name = "curie", botTitle = "Curie Lab"))
        assertEquals("Mira", ComposerPlaceholder.agentName("mira", roster))
    }

    @Test
    fun `the default profile stays Hermes`() {
        assertEquals("Hermes", ComposerPlaceholder.agentName("default", emptyList()))
        assertEquals("Hermes", ComposerPlaceholder.agentName(null, emptyList()))
        assertEquals("Hermes", ComposerPlaceholder.agentName("  ", emptyList()))
    }
}
