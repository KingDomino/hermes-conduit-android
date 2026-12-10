package app.conduit.android.proto

/**
 * Hermes' silence markers (iOS `SilenceMarkers.swift`, the same rule as
 * Hermes' `gateway/response_filters.py`): a reply that is only `[SILENT]`
 * (or `NO_REPLY`, 静默， 沉默…) is the model saying it has nothing to tell
 * the user. Case and inner spaces don't matter, stray punctuation at the
 * edges (`*[SILENT]*`, `.NO_REPLY`) doesn't either, and a marker on its own
 * last line after a real reply is dropped from it. A marker inside a
 * sentence is prose.
 */
object SilenceMarkers {

    private val markers = setOf("[SILENT]", "SILENT", "NO_REPLY", "NO REPLY", "[静默]", "静默", "[沉默]", "沉默")

    /** Longer than any marker could be, even with stray punctuation. */
    private const val LENGTH_CAP = 64

    /** Whether [text] is exactly a silence marker. */
    fun isMarker(text: String): Boolean = candidates(text).any { it in markers }

    /** [text] without a marker that closes a real reply on its own line; a bare marker stands (see [isMarker]). */
    fun strippingTrailingMarker(text: String): String {
        val (head, tail) = splitTrailingLine(text)
        return if (trimmed(head).isNotEmpty() && isMarker(tail)) head else text
    }

    /** What a finished reply shows: nothing for a bare marker, else the reply without a closing one. */
    fun shown(text: String): String = if (isMarker(text)) "" else strippingTrailingMarker(text)

    private fun candidates(text: String): List<String> {
        val stripped = trimmed(text)
        if (stripped.isEmpty() || stripped.length > LENGTH_CAP) return emptyList()
        val depunctuated = trimmed(stripEdgePunctuation(stripped))
        val forms = if (depunctuated == stripped) listOf(stripped) else listOf(stripped, depunctuated)
        return forms.map(::canonical)
    }

    private fun canonical(text: String): String =
        text.uppercase().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

    // Square brackets stay, so a malformed `[SILENT` can't become `SILENT`.
    // Unicode punctuation (iOS `CharacterSet.punctuationCharacters`) only.
    private fun isEdgePunctuation(c: Char): Boolean =
        c != '[' && c != ']' && Character.getType(c) in 20..26

    private fun stripEdgePunctuation(text: String): String {
        var start = 0
        var end = text.length
        while (start < end && isEdgePunctuation(text[start])) start++
        while (end > start && isEdgePunctuation(text[end - 1])) end--
        return text.substring(start, end)
    }

    private fun trimmed(text: String): String = text.trim()

    private fun trimmingTrailing(text: String): String = text.trimEnd()

    /** `(head, last line)` with trailing blank space ignored; head is "" for one line. Head is always a prefix of [text]. */
    private fun splitTrailingLine(text: String): Pair<String, String> {
        val trimmedText = trimmingTrailing(text)
        val newline = trimmedText.lastIndexOf('\n')
        if (newline < 0) return "" to trimmedText
        val head = trimmingTrailing(trimmedText.substring(0, newline))
        val tail = trimmedText.substring(newline + 1)
        return head to tail
    }
}
