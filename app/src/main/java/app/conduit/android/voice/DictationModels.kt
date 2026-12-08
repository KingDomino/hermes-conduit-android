package app.conduit.android.voice

import android.content.Context

/**
 * The pure rules behind the composer's dictate button, ported from iOS
 * (`Conduit/Voice/DictationEngine.swift`, `ComposerDictationService.swift`).
 * No Android types here except the preference store, so they unit-test on the JVM.
 */

/**
 * Words dictation should expect: names, companies, product names
 * (iOS `DictationCustomWords`, DictationEngine.swift:110-144). The recognizer
 * takes them as biasing strings.
 */
object DictationCustomWords {
    /** Apple suggests about a hundred; iOS keeps this limit, so does the port. */
    const val MAXIMUM_COUNT = 100
    const val MAXIMUM_LENGTH = 60

    /** One entry as it is kept: spaces collapsed, ends trimmed, capitals left alone. */
    fun canonicalized(word: String): String =
        word.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ").take(MAXIMUM_LENGTH)

    /** Entries in order, empty ones dropped, a repeat (ignoring case) keeping the first spelling. */
    fun canonicalized(words: List<String>): List<String> {
        val seen = HashSet<String>()
        val result = ArrayList<String>()
        for (raw in words) {
            val word = canonicalized(raw)
            if (word.isEmpty() || !seen.add(word.lowercase())) continue
            result.add(word)
            if (result.size == MAXIMUM_COUNT) break
        }
        return result
    }

    private const val PREFS = "conduit_dictation"
    private const val KEY = "customWords"
    // Words may hold any character, so the list is kept as one JSON-free string
    // with a separator no entry can contain (newlines collapse to spaces above).
    private const val SEPARATOR = "\n"

    fun load(context: Context): List<String> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return emptyList()
        return canonicalized(raw.split(SEPARATOR))
    }

    fun save(context: Context, words: List<String>) {
        val kept = canonicalized(words)
        val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (kept.isEmpty()) edit.remove(KEY) else edit.putString(KEY, kept.joinToString(SEPARATOR))
        edit.apply()
    }
}

/**
 * Where dictated text goes in the draft, and what the button and Send's Stop
 * do (iOS `ComposerDictation`, ComposerDictationService.swift:480-585).
 */
object ComposerDictation {
    /** What a tap on the composer's dictate button does. */
    enum class Tap { Start, Stop, CancelStart, Nothing }

    fun tap(isCapturing: Boolean, isStarting: Boolean, canDictate: Boolean, isTranscribing: Boolean = false): Tap = when {
        isCapturing -> Tap.Stop
        isStarting -> Tap.CancelStart
        isTranscribing -> Tap.Nothing
        canDictate -> Tap.Start
        else -> Tap.Nothing
    }

    /**
     * While a dictation runs, from the tap that starts it until its last words
     * are in, Send's slot holds a Stop (#1309): the words are looked over
     * before anything goes.
     */
    fun holdsSendSlot(isDictating: Boolean, isStarting: Boolean): Boolean = isDictating || isStarting

    /** What that Stop shows. */
    enum class SlotFace { Stop, CancelStart, Finishing, Transcribing }

    fun slotFace(isCapturing: Boolean, isStarting: Boolean, isTranscribing: Boolean, settleCanEnd: Boolean): SlotFace = when {
        isCapturing -> SlotFace.Stop
        isStarting -> SlotFace.CancelStart
        isTranscribing || !settleCanEnd -> SlotFace.Transcribing
        else -> SlotFace.Finishing
    }

    /** What a tap on that Stop does: it never starts a dictation. */
    fun slotTap(face: SlotFace): Tap = when (face) {
        SlotFace.Stop -> Tap.Stop
        SlotFace.CancelStart, SlotFace.Finishing -> Tap.CancelStart
        SlotFace.Transcribing -> Tap.Nothing
    }

    /** Whether a change to the draft counts as typing: any change but what dictation last wrote. */
    fun isTyping(text: String, dictationWrote: String?): Boolean = text != dictationWrote

    /** Whether the draft is still what dictation last wrote, or what it began from. */
    fun draftIsAsDictationLeftIt(text: String, prefix: String, lastWrite: String?): Boolean =
        text == (lastWrite ?: prefix)

    fun draft(before: String, dictated: String): String {
        val words = dictated.trim()
        if (words.isEmpty()) return before
        val last = before.lastOrNull() ?: return words
        return if (last.isWhitespace()) before + words else "$before $words"
    }
}

/**
 * The whole of one dictation. After a pause the recognizer can start its next
 * utterance from empty, so each result is either the current utterance growing
 * or a new one; the finished ones are kept (iOS `DictationTranscript`, #333).
 */
class DictationTranscript {
    /** Utterances the recognizer has moved past. */
    var committed = ""
        private set

    /** The utterance still being recognized. */
    var current = ""
        private set

    private var atBoundary = false

    val text: String get() = join(committed, current)

    fun receive(result: String, endsUtterance: Boolean) {
        try {
            // A result that repeats the kept utterances, rather than growing the
            // current one, is the whole text again (some final results are).
            val words = words(result)
            if (committed.isNotEmpty() && !words.startsWith(words(current)) && words.startsWith(words(committed))) {
                committed = ""
                current = result
                return
            }
            if (startsOver(current, result, atBoundary)) committed = join(committed, current)
            current = result
        } finally {
            atBoundary = endsUtterance
        }
    }

    companion object {
        /**
         * Whether [next] begins a new utterance rather than revising [previous].
         * A continuation repeats more than half of what came before.
         */
        fun startsOver(previous: String, next: String, afterBoundary: Boolean): Boolean {
            val before = words(previous)
            if (before.isEmpty()) return false
            val after = words(next)
            val shared = before.zip(after).takeWhile { it.first == it.second }.size
            if (shared == before.size) return false
            if (afterBoundary) return after.size < before.size || shared * 2 <= before.size
            if (before.size < 3 || after.size * 2 > before.size) return false
            return shared == 0
        }

        private fun words(text: String): List<String> =
            text.lowercase().split(Regex("[^\\p{L}\\p{N}']+")).filter { it.isNotEmpty() }

        private fun List<String>.startsWith(prefix: List<String>): Boolean =
            size >= prefix.size && take(prefix.size) == prefix

        fun join(first: String, second: String): String {
            val a = first.trim()
            val b = second.trim()
            return when {
                a.isEmpty() -> b
                b.isEmpty() -> a
                else -> "$a $b"
            }
        }
    }
}
