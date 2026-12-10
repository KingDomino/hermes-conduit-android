package app.conduit.android.ui

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * The nav route of an existing chat: `chat/{stored}` plus the profile that
 * chat lives in, when the caller names one. A bot's chat lives in the bot
 * profile's state.db, so resuming it on the dashboard's profile finds nothing
 * (iOS `HermesClient.resumeSessionObject(_:omitMessages:profile:)`); the
 * route carries it, and [ChatViewModel] hands it to the resume and the chat's
 * per-session calls. An explicit `default` carries too: when the dashboard's
 * own sign-in profile is another profile (saved as conduit-chan), dropping
 * it would resume a default-profile chat (Pulse's home chat) in the wrong
 * store and miss (`not_found`). No profile named keeps the argument off,
 * and the chat takes the dashboard's.
 */
object ChatStoredRoute {
    /** The route pattern the NavHost registers. */
    const val PATTERN = "chat/{stored}?profile={profile}"

    const val ARG_STORED = "stored"

    const val ARG_PROFILE = "profile"

    /** The profile that needs no naming when the dashboard runs as it. */
    const val DEFAULT_PROFILE = "default"

    /**
     * `chat/<stored>` with the profile URL-encoded when one is given. Null
     * or blank leaves the query off, as a resume without a profile lands on
     * the dashboard's own — which an explicit profile (default included)
     * must not silently become when the dashboard runs as another.
     */
    fun build(stored: String, profile: String? = null): String {
        val name = profile?.trim()?.takeIf { it.isNotEmpty() }
            ?: return "chat/$stored"
        val encoded = URLEncoder.encode(name, StandardCharsets.UTF_8.name()).replace("+", "%20")
        return "chat/$stored?$ARG_PROFILE=$encoded"
    }

    /**
     * The chat's own profile from the route's profile argument (the nav host
     * has already decoded it); null when the route names none.
     */
    fun profile(argument: String?): String? =
        argument?.trim()?.takeIf { it.isNotEmpty() }
}
