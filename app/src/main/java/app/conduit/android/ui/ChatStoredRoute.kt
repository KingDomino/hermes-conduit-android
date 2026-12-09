package app.conduit.android.ui

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * The nav route of an existing chat: `chat/{stored}` plus the profile that
 * chat lives in, when it isn't the dashboard's. A bot's chat lives in the bot
 * profile's state.db, so resuming it on the dashboard's profile finds nothing
 * (iOS `HermesClient.resumeSessionObject(_:omitMessages:profile:)`); the
 * route carries it, and [ChatViewModel] hands it to the resume and the chat's
 * per-session calls.
 */
object ChatStoredRoute {
    /** The route pattern the NavHost registers. */
    const val PATTERN = "chat/{stored}?profile={profile}"

    const val ARG_STORED = "stored"

    const val ARG_PROFILE = "profile"

    /** The one profile that needs no argument: resuming without one lands on it. */
    const val DEFAULT_PROFILE = "default"

    /**
     * `chat/<stored>` with the profile URL-encoded when one is given. Null,
     * blank or the default profile leaves the query off, as the gateway's
     * default is what a resume without a profile opens.
     */
    fun build(stored: String, profile: String? = null): String {
        val name = profile?.trim()?.takeIf { it.isNotEmpty() && it != DEFAULT_PROFILE }
            ?: return "chat/$stored"
        val encoded = URLEncoder.encode(name, StandardCharsets.UTF_8.name()).replace("+", "%20")
        return "chat/$stored?$ARG_PROFILE=$encoded"
    }

    /**
     * The chat's own profile from the route's profile argument (the nav host
     * has already decoded it); null when the route names none or the default.
     */
    fun profile(argument: String?): String? =
        argument?.trim()?.takeIf { it.isNotEmpty() && it != DEFAULT_PROFILE }
}
