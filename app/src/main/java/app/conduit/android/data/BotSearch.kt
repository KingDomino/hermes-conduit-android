package app.conduit.android.data

import app.conduit.android.proto.BotProfile
import java.text.Normalizer

/**
 * Finding a bot by name: Bots Home's search (iOS `BotSearch`). A bot matches
 * when its profile name or the name Conduit shows for it holds what was
 * typed, accents and case aside.
 */
object BotSearch {
    /** Whether any of [names] holds [query]; an empty query matches all. */
    fun matches(names: List<String>, query: String): Boolean {
        val needle = fold(query.trim())
        if (needle.isEmpty()) return true
        return names.any { fold(it).contains(needle) }
    }

    fun matches(bot: BotProfile, query: String): Boolean =
        matches(listOf(bot.name, bot.displayLabel), query)

    /** Bots Home offers its search once there are three bots or more. */
    fun offered(bots: Int): Boolean = bots >= 3

    /** A query that narrows anything. */
    fun isActive(query: String): Boolean = query.isNotBlank()

    private fun fold(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase()
}
