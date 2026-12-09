package app.conduit.android.data

import app.conduit.android.proto.BotProfile

/**
 * The `@query` being typed at the end of a composer draft, and the bots it
 * could complete to (iOS `MentionAutocomplete`). Pure: the chat composer and
 * the room composer share one rule.
 */
object MentionAutocomplete {
    /** [tag] is inserted after `@`; [title] is the bot's name. */
    data class Candidate(val tag: String, val title: String)

    private fun isAsciiAlnum(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'
    private fun isTagChar(c: Char) = isAsciiAlnum(c) || c == '.' || c == '_' || c == ':' || c == '-'

    /**
     * The partial tag after a trailing `@` that starts the draft or follows
     * whitespace, lowercased; null when the draft does not end in one. A bare
     * `@` yields "".
     */
    fun activeQuery(text: String): String? {
        val at = text.lastIndexOf('@')
        if (at < 0) return null
        if (at > 0 && !text[at - 1].isWhitespace()) return null
        val query = text.substring(at + 1)
        // The gateway's mention pattern: ASCII, a leading alphanumeric.
        if (query.isNotEmpty() && !isAsciiAlnum(query[0])) return null
        if (!query.all(::isTagChar)) return null
        return query.lowercase()
    }

    /** Candidates whose tag or title starts with [query] (or has a word that does), in the given order. */
    fun filter(candidates: List<Candidate>, query: String): List<Candidate> {
        if (query.isEmpty()) return candidates
        return candidates.filter { c ->
            c.tag.lowercase().startsWith(query) ||
                c.title.lowercase().split(Regex("\\s+")).any { it.startsWith(query) }
        }
    }

    /** The draft with its trailing `@query` replaced by `@tag `. */
    fun completing(text: String, candidate: Candidate): String {
        if (activeQuery(text) == null) return text
        val at = text.lastIndexOf('@')
        return text.substring(0, at) + "@" + candidate.tag + " "
    }

    /** The draft with `@tag ` added at its end, for a pick from a menu rather than a typed `@`. */
    fun inserting(text: String, candidate: Candidate): String {
        if (activeQuery(text) != null) return completing(text, candidate)
        val separator = if (text.isEmpty() || text.last().isWhitespace()) "" else " "
        return text + separator + "@" + candidate.tag + " "
    }

    /**
     * Roster bots other than the one listening, tagged the way the composer
     * middleware resolves them. A tag two bots can claim is ambiguous there
     * (it resolves for neither), so the picker falls back to the bot's
     * profile handle, or leaves the bot out when that collides too. Hidden
     * bots still claim their forms, so they count as well.
     */
    fun botCandidates(roster: List<BotProfile>, activeProfileName: String?): List<Candidate> {
        val active = activeProfileName?.trim().orEmpty()
        val others = roster.filter { active.isEmpty() || !it.name.trim().equals(active, ignoreCase = true) }
        val claims = HashMap<String, Int>()
        for (bot in others) for (form in BotMentions.resolvableForms(bot)) claims[form] = (claims[form] ?: 0) + 1
        val seen = HashSet<String>()
        return others.mapNotNull { bot ->
            if (bot.isHiddenByMeta) return@mapNotNull null
            val tag = listOf(BotMentions.mentionTag(bot), BotMentions.handle(bot))
                .firstOrNull { (claims[it.lowercase()] ?: 0) == 1 } ?: return@mapNotNull null
            if (!seen.add(tag.lowercase())) return@mapNotNull null
            Candidate(tag, bot.displayLabel)
        }
    }

    /** What the composer offers for [draft]: nothing unless it ends in an `@query`. */
    fun suggestions(draft: String, roster: List<BotProfile>, activeProfileName: String?): List<Candidate> {
        val query = activeQuery(draft) ?: return emptyList()
        return filter(botCandidates(roster, activeProfileName), query)
    }
}
