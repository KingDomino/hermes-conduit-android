package app.conduit.android.proto

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * The diff card: changes Hermes showed line by line, for a review, a commit,
 * a config or two versions of a text (iOS `Cards/RichDiffCard.swift`). The
 * plugin reads the patch on the host into files, hunks and lines, so the app
 * never parses a patch: it numbers the lines from each hunk's starts and picks
 * out the words a changed line changed.
 *
 * A short diff travels whole on its card; a longer one lists its files and
 * names the whole diff the host keeps (`id`), read from the plugin's
 * GET /boards/diffs when the user opens it. That read is not part of this
 * slice: a card that only lists its files has no lines to draw.
 *
 * The schema's rules are `RichCardSchema.swift:705-740` (an id only the
 * host's, a hunk only the lines a patch can hold, a binary file no lines) and
 * the field limits in card-schema.json: 300 files, 5000 hunks each, 20000
 * lines a hunk, a line's 1001 code points and a path's 300.
 */

// MARK: - The card (`RichDiffCard.swift:18-51`)

/** A diff (`RichCard.swift:88`, `RichCard.swift:155`). */
data class DiffCard(
    override val id: Int,
    override val title: String?,
    override val live: String?,
    override val source: CardSource?,
    val diff: CardDiff,
) : RichCard {
    override fun withLive(live: String?) = copy(live = live)
}

data class CardDiff(
    val files: List<CardDiffFile>,
    /** Over every file, those not listed too. */
    val added: Int,
    val removed: Int,
    /** Files changed past those listed. */
    val moreFiles: Int,
    /** The whole diff on the host, when the card carries only its files. */
    val keptId: String?,
) {
    /** Whether the card carries the lines, not only the files. */
    val hasLines: Boolean get() = files.any { it.hunks.isNotEmpty() }

    /** Every file changed, listed or not. */
    val fileCount: Int get() = files.size + moreFiles

    /** The lines the card's hunks hold. */
    val lineCount: Int get() = files.sumOf { it.lineCount }

    /** Whether the user can see more than the card shows. */
    val opensWhole: Boolean get() = keptId != null || hasLines
}

// MARK: - A file (`RichDiffCard.swift:53-112`)

data class CardDiffFile(
    /** Its place in the diff. */
    val id: Int,
    val path: String,
    val oldPath: String?,
    val status: CardDiffStatus,
    val binary: Boolean,
    val added: Int,
    val removed: Int,
    /** Its hunks stop short of all its changes. */
    val cut: Boolean,
    val hunks: List<CardDiffHunk>,
) {
    /** The file's name, its folder beside it. */
    val name: String get() = path.substringAfterLast('/')

    val folder: String?
        get() = path.substringBeforeLast('/', "").ifEmpty { null }

    val lineCount: Int get() = hunks.sumOf { it.lines.size }

    /**
     * The lines between two hunks that didn't change, after each hunk but
     * the last (nil where the patch says nothing).
     */
    fun unchangedAfter(index: Int): Int? {
        if (index !in hunks.indices) return null
        val next = hunks.getOrNull(index + 1) ?: return null
        val gap = next.oldStart - hunks[index].oldEnd
        return if (gap > 0) gap else null
    }

    /** The file as a patch, for Copy. */
    val patch: String
        get() {
            val lines = mutableListOf(
                if (status == CardDiffStatus.Added) "--- /dev/null" else "--- a/${oldPath ?: path}",
                if (status == CardDiffStatus.Deleted) "+++ /dev/null" else "+++ b/$path",
            )
            for (hunk in hunks) {
                lines += hunk.header
                hunk.lines.forEach { lines += it.patchLine }
            }
            return lines.joinToString("\n")
        }
}

enum class CardDiffStatus(val wire: String) {
    Modified("modified"),
    Added("added"),
    Deleted("deleted"),
    Renamed("renamed"),
}

// MARK: - A hunk (`RichDiffCard.swift:114-141`)

data class CardDiffHunk(
    val oldStart: Int,
    val newStart: Int,
    /** What the patch names after @@, like the function. */
    val context: String?,
    val lines: List<CardDiffLine>,
) {
    /** The first old line past this hunk. */
    val oldEnd: Int get() = oldStart + lines.count { it.kind != CardDiffKind.Added }

    val header: String
        get() {
            val olds = lines.count { it.kind != CardDiffKind.Added }
            val news = lines.count { it.kind != CardDiffKind.Removed }
            val head = "@@ -$oldStart,$olds +$newStart,$news @@"
            return context?.let { "$head $it" } ?: head
        }
}

// MARK: - A line (`RichDiffCard.swift:143-229`)

data class CardDiffLine(
    val kind: CardDiffKind,
    val text: String,
    /** Its number in the old file and the new one; an added line has no old one and a removed line no new one. */
    val old: Int?,
    val new: Int?,
    /**
     * The part a changed line changed, in code points, when it's paired with
     * its other side and they have something in common.
     */
    val changed: IntRange?,
) {
    val patchLine: String
        get() = when (kind) {
            CardDiffKind.Added -> "+$text"
            CardDiffKind.Removed -> "-$text"
            CardDiffKind.Context -> " $text"
        }

    companion object {
        /**
         * A hunk's lines numbered from its starts, each run of removed lines
         * followed by added ones paired line by line, so the words a line
         * changed can be picked out (`RichDiffCard.swift:166-209`).
         */
        fun numbered(raw: List<String>, oldStart: Int, newStart: Int): List<CardDiffLine> {
            var old = oldStart
            var new = newStart
            val parsed = mutableListOf<Parsed>()
            for (line in raw) {
                val text = line.drop(1)
                when (line.first()) {
                    '+' -> {
                        parsed += Parsed(CardDiffKind.Added, text, null, new)
                        new += 1
                    }
                    '-' -> {
                        parsed += Parsed(CardDiffKind.Removed, text, old, null)
                        old += 1
                    }
                    else -> {
                        parsed += Parsed(CardDiffKind.Context, text, old, new)
                        old += 1
                        new += 1
                    }
                }
            }
            val changed = arrayOfNulls<IntRange>(parsed.size)
            var index = 0
            while (index < parsed.size) {
                if (parsed[index].kind != CardDiffKind.Removed) {
                    index += 1
                    continue
                }
                val removedStart = index
                while (index < parsed.size && parsed[index].kind == CardDiffKind.Removed) index += 1
                val addedStart = index
                while (index < parsed.size && parsed[index].kind == CardDiffKind.Added) index += 1
                val pairs = minOf(addedStart - removedStart, index - addedStart)
                for (pair in 0 until pairs) {
                    val (before, after) = changedParts(
                        parsed[removedStart + pair].text,
                        parsed[addedStart + pair].text,
                    )
                    changed[removedStart + pair] = before
                    changed[addedStart + pair] = after
                }
            }
            return parsed.mapIndexed { offset, line ->
                CardDiffLine(line.kind, line.text, line.old, line.new, changed[offset])
            }
        }

        /**
         * The middles two lines don't share, past their common start and end;
         * nil for both when they share nothing (the whole line changed) or
         * nothing changed (`RichDiffCard.swift:211-228`).
         */
        fun changedParts(before: String, after: String): Pair<IntRange?, IntRange?> {
            val left = before.codePoints().toArray()
            val right = after.codePoints().toArray()
            var prefix = 0
            while (prefix < left.size && prefix < right.size && left[prefix] == right[prefix]) prefix += 1
            var suffix = 0
            while (suffix < left.size - prefix && suffix < right.size - prefix &&
                left[left.size - 1 - suffix] == right[right.size - 1 - suffix]
            ) {
                suffix += 1
            }
            // Leading spaces alone in common don't make two lines alike.
            val shared = left.take(prefix).count { !Character.isWhitespace(it) } + suffix
            if (shared <= 0 || prefix + suffix >= maxOf(left.size, right.size)) return null to null
            val beforeRange = if (prefix < left.size - suffix) prefix..(left.size - suffix - 1) else null
            val afterRange = if (prefix < right.size - suffix) prefix..(right.size - suffix - 1) else null
            return beforeRange to afterRange
        }

        private data class Parsed(val kind: CardDiffKind, val text: String, val old: Int?, val new: Int?)
    }
}

enum class CardDiffKind {
    Added,
    Removed,
    Context,
}

// MARK: - Parsing

private const val MaxDiffFiles = 300
private const val MaxFileHunks = 5_000
private const val MaxHunkLines = 20_000
private const val MaxLineLength = 1_001
private const val MaxCount = 100_000_000

internal fun diffCard(
    obj: JsonObject,
    id: Int,
    title: String?,
    live: String?,
    source: CardSource?,
): DiffCard? {
    val raw = obj.obj("diff") ?: return null
    // `added` and `removed` are the diff's own required counts.
    val added = raw.count("added") ?: return null
    val removed = raw.count("removed") ?: return null
    val list = raw["files"] as? JsonArray ?: return null
    // A file that isn't one doesn't use up the schema's list
    // (`RichCardSchema.swift:233-242`); its place numbers the files kept.
    val files = mutableListOf<CardDiffFile>()
    for (element in list) {
        if (files.size == MaxDiffFiles) break
        val file = (element as? JsonObject)?.let { diffFile(it, files.size) } ?: continue
        files += file
    }
    if (files.isEmpty()) return null
    return DiffCard(
        id = id,
        title = title,
        live = live,
        source = source,
        diff = CardDiff(
            files = files,
            added = added,
            removed = removed,
            moreFiles = raw.count("more_files") ?: 0,
            keptId = raw.text("id", 40)?.takeIf(::isDiffId),
        ),
    )
}

private fun diffFile(obj: JsonObject, index: Int): CardDiffFile? {
    val path = obj.text("path", 300) ?: return null
    val status = obj.text("status")?.lowercase()?.let { wire ->
        CardDiffStatus.entries.firstOrNull { it.wire == wire }
    } ?: return null
    val added = obj.count("added") ?: return null
    val removed = obj.count("removed") ?: return null
    val binary = obj.boolean("binary") ?: false
    // A binary file has no lines to show (`RichCardSchema.swift:727-728`).
    val hunks = if (binary) {
        emptyList()
    } else {
        val list = obj["hunks"] as? JsonArray
        val kept = mutableListOf<CardDiffHunk>()
        if (list != null) {
            for (element in list) {
                if (kept.size == MaxFileHunks) break
                val hunk = (element as? JsonObject)?.let(::diffHunk) ?: continue
                kept += hunk
            }
        }
        kept
    }
    return CardDiffFile(
        id = index,
        path = path,
        oldPath = obj.text("old_path", 300),
        status = status,
        binary = binary,
        added = added,
        removed = removed,
        cut = obj.boolean("cut") ?: false,
        hunks = hunks,
    )
}

private fun diffHunk(obj: JsonObject): CardDiffHunk? {
    val oldStart = obj.count("old_start") ?: return null
    val newStart = obj.count("new_start") ?: return null
    val list = obj["lines"] as? JsonArray ?: return null
    // A line the schema can't read doesn't use up the schema's list.
    val read = mutableListOf<String>()
    for (element in list) {
        if (read.size == MaxHunkLines) break
        val line = diffLine(element) ?: continue
        read += line
    }
    // A hunk keeps the lines a patch can hold (+, - or a space first) and
    // goes when none is left (`RichCardSchema.swift:729-735`).
    val lines = read.filter(::isDiffLine)
    if (lines.isEmpty()) return null
    return CardDiffHunk(
        oldStart = oldStart,
        newStart = newStart,
        context = obj.text("context", 200),
        lines = CardDiffLine.numbered(lines, oldStart = oldStart, newStart = newStart),
    )
}

/** A line as the schema reads it: never trimmed, cut to its length (`RichCardSchema.swift:246-252`). */
private fun diffLine(value: JsonElement?): String? {
    val text = ((value as? JsonPrimitive)?.takeIf { it.isString })?.content ?: return null
    val line = cleanLine(text)
    if (line.isEmpty()) return null
    if (line.codePointCount(0, line.length) <= MaxLineLength) return line
    return line.substring(0, line.offsetByCodePoints(0, MaxLineLength))
}

/** A count the schema bounds to 0 or more. */
private fun JsonObject.count(key: String): Int? = integer(key)?.takeIf { it in 0..MaxCount }

private val diffId = Regex("^cd-[0-9a-f]{16}$")

/** Whether an id names a diff the host keeps (`RichCardSchema.swift:707-712`). */
internal fun isDiffId(text: String): Boolean = diffId.matches(text)

/** A line a patch can hold: + added, - removed, a space unchanged (`RichCardSchema.swift:714-718`). */
internal fun isDiffLine(line: String): Boolean = when (line.firstOrNull()) {
    '+', '-', ' ' -> true
    else -> false
}
