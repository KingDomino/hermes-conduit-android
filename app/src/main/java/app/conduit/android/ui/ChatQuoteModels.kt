package app.conduit.android.ui

/**
 * Quoting chat text into the composer, copied from iOS
 * `Conduit/Views/Components/ChatQuote.swift`. Two ways in:
 * - selected text (or Quote on your own message) becomes a Markdown
 *   blockquote in the draft (ChatQuote.blockquote + inserting);
 * - Quote under a reply attaches the whole reply: the composer shows a
 *   removable "Replying to…" chip and the reply travels with the next
 *   message (ReplyQuoteEnvelope).
 */
object ChatQuote {
    /** `text` as a Markdown blockquote: every line `> `, blank lines `>`. */
    fun blockquote(text: String): String {
        val lines = text
            .replace("\r\n", "\n")
            .split("\n")
            .map { it.trimEnd() }
        val first = lines.indexOfFirst { it.isNotEmpty() }
        val last = lines.indexOfLast { it.isNotEmpty() }
        if (first < 0 || last < first) return ""
        return lines.subList(first, last + 1)
            .map { if (it.isEmpty()) ">" else "> $it" }
            .joinToString("\n")
    }

    /** The draft with `quote` added after whatever is already typed, then an empty line. */
    fun inserting(quote: String, into: String): String {
        if (quote.isEmpty()) return into
        val kept = into.trimEnd()
        return if (kept.isEmpty()) "$quote\n\n" else "$kept\n\n$quote\n\n"
    }

    /** `text` without its Markdown quote lines: what the sender wrote themselves. */
    fun removingQuotedLines(text: String): String =
        text.replace("\r\n", "\n")
            .split("\n")
            .filterNot { it.trimStart(' ', '\t').startsWith(">") }
            .joinToString("\n")

    /**
     * A one-line plain-text preview of a Markdown reply for the chip, copied
     * from iOS `ChatQuote.excerpt` (ChatQuote.swift:57): fences, heading and
     * list markers and emphasis are dropped, "## Plan" previews as "Plan".
     */
    fun excerpt(markdown: String, limit: Int = 200): String {
        val words = mutableListOf<String>()
        var length = 0
        for (rawLine in markdown.replace("\r\n", "\n").split("\n")) {
            if (length > limit) break
            var line = rawLine.trim()
            if (line.startsWith("```") || line.startsWith("~~~")) continue
            line = QUOTE_AND_MARKERS.replace(line, "")
            line = EMPHASIS.replace(line, "")
            if (line.isNotEmpty()) {
                words += line
                length += line.length + 1
            }
        }
        val joined = words.joinToString(" ").replace(Regex("\\s+"), " ")
        return if (joined.length <= limit) joined else joined.take(limit).trim() + "…"
    }

    private val QUOTE_AND_MARKERS =
        Regex("^(?:>\\s*)*(?:#{1,6}\\s+|[-*+]\\s+(?:\\[[ xX]\\]\\s+)?|\\d+[.)]\\s+)?")
    private val EMPHASIS = Regex("\\*\\*|__|`")
}

/**
 * The whole-reply quote as it travels to Hermes, copied from iOS
 * `ReplyQuoteEnvelope` (ChatQuote.swift:106). The reply rides ahead of the
 * user's words behind a fixed marker, as a Markdown quote:
 *
 *     [Replying to your earlier message]
 *     > the earlier reply
 *
 *     the user's message
 *
 * Hermes stores the text as sent, so the optimistic bubble and the saved row
 * match, and [parse] turns either back into a compact "Replying to" card.
 */
object ReplyQuoteEnvelope {
    /** Protocol text, deliberately not localized (ChatQuote.swift:109). */
    const val MARKER = "[Replying to your earlier message]"

    fun outboundText(reply: String, message: String): String {
        val quote = ChatQuote.blockquote(reply)
        if (quote.isEmpty()) return message
        return "$MARKER\n$quote\n\n$message"
    }

    /** Splits a sent message back into the quoted reply and the user's own words. */
    fun parse(content: String): QuotedMessage? {
        if (!content.startsWith("$MARKER\n")) return null
        val lines = content.substring(MARKER.length + 1).split("\n").toMutableList()
        val quoted = mutableListOf<String>()
        while (lines.isNotEmpty() && lines.first().startsWith(">")) {
            val line = lines.removeAt(0).substring(1)
            quoted += if (line.startsWith(" ")) line.substring(1) else line
        }
        if (quoted.isEmpty()) return null
        if (lines.isNotEmpty()) {
            if (lines.first().isNotEmpty()) return null
            lines.removeAt(0)
        }
        return QuotedMessage(quote = quoted.joinToString("\n"), message = lines.joinToString("\n"))
    }
}

/** A sent message split back into the reply it quoted and its own words. */
data class QuotedMessage(val quote: String, val message: String)

/**
 * A whole earlier reply attached to the next message (the composer's
 * "Replying to…" chip), copied from iOS `ComposerReplyReference`
 * (ChatQuote.swift:140).
 */
class ComposerReplyReference(
    val authorName: String,
    val text: String,
    val threadID: String? = null,
) {
    /** Worked out once: the chip re-renders with every composer update. */
    val excerpt: String = ChatQuote.excerpt(markdown = text)

    /** The text to submit for [draft]; a slash command keeps the reply attached. */
    fun outboundText(draft: String, hasAttachments: Boolean = false): String =
        if (appliesToDraft(draft, hasAttachments)) {
            ReplyQuoteEnvelope.outboundText(reply = text, message = draft)
        } else {
            draft
        }

    companion object {
        /** False only for a slash command with no attachments (ChatQuote.swift:170). */
        fun appliesToDraft(draft: String, hasAttachments: Boolean): Boolean {
            if (hasAttachments) return true
            val trimmed = draft.trimStart()
            if (!trimmed.startsWith("/")) return true
            return trimmed.dropWhile { it == '/' }.all { it.isWhitespace() }
        }
    }
}
