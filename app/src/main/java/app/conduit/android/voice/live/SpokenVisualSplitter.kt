package app.conduit.android.voice.live

/**
 * A Local Live reply that writes something better seen than heard (a table, code, an image, links)
 * without showing it with `conduit_show`: those parts are kept out of what the speech server says and
 * collected for the call's screen instead. A link is said by its title and listed on the screen; a
 * bare address isn't said at all. A `MEDIA:` file tag isn't said either ([SpokenMediaTagFilter]): its
 * file goes on the screen, as the chat shows it. The chat keeps the whole reply. Ported from iOS
 * `Conduit/Voice/LocalLive/SpokenVisualSplitter.swift`.
 *
 * Streaming: deltas split anywhere, so a line that may start a block is held until it ends, and a
 * possible link until it closes. Prose is released as it comes.
 *
 * Not ported (they sit in this file's helpers only as far as MEDIA tags, links, tables and code need
 * them): `TranscriptDirectives`' Desktop pieces (`::richui{…}`, `::preview`, `::conduit-board`, page
 * directives) — a reply's directives other than `[[audio_as_voice]]`/`[[as_document]]` are said as
 * written here — and `GatewayMediaTags.namingFiles`/`fileName`, which only a voice model that
 * describes a reply uses.
 */
class SpokenVisualSplitter {
    /** The Markdown collected for the screen so far. */
    private val visualLines = mutableListOf<String>()

    /** The files a reply's tags attached, also in [visual]: they go on the screen even when the
     * model showed its own card. */
    private val fileLines = mutableListOf<String>()

    /** The current line's text not released yet. */
    private var pending = ""

    /** Part of the current line was released as speech: it's prose. */
    private var lineIsProse = false

    /** The fence an open code block ends with. */
    private var fence: String? = null

    /** The kind of block the last collected line belongs to, so blocks of different kinds are kept
     * apart on screen. */
    private var lastBlock: Block? = null

    /** What's said, without file tags, whose files go on the screen. */
    private var mediaTags = SpokenMediaTagFilter()

    private enum class Block { CODE, TABLE, IMAGE, LINK, FILE }

    /** The Markdown collected for the screen so far. */
    val visual: List<String> get() = visualLines.toList()

    /** The files a reply's tags attached. */
    val files: List<String> get() = fileLines.toList()

    /** The collected Markdown. */
    val visualMarkdown: String get() = visualLines.joinToString("\n")

    /** The attached files' Markdown alone. */
    val fileMarkdown: String get() = fileLines.joinToString("\n")

    fun reset() {
        visualLines.clear()
        fileLines.clear()
        pending = ""
        lineIsProse = false
        fence = null
        lastBlock = null
        mediaTags = SpokenMediaTagFilter()
    }

    /**
     * Drops what the reply still had to say, when the call says its own line instead; the files it
     * attached still go on the screen.
     */
    fun dropSpeech() {
        finish()
        val kept = fileLines.toList()
        reset()
        if (kept.isEmpty()) return
        visualLines.addAll(kept)
        fileLines.addAll(kept)
        lastBlock = Block.FILE
    }

    /** Speakable text that can be released now. */
    fun feed(text: String): String {
        pending += text
        val spoken = StringBuilder()
        while (true) {
            val newline = newlineIndex(pending) ?: break
            // A "\r" may be the start of a "\r\n" still to come.
            if (pending[newline] == '\r' && newline == pending.length - 1) break
            val line = pending.substring(0, newline)
            pending = pending.substring(newline + newlineLength(pending, newline))
            spoken.append(take(line, ended = true))
            lineIsProse = false
        }
        spoken.append(releaseProse())
        return withoutTags(mediaTags.feed(spoken.toString()))
    }

    /** Everything still held, at the end of the reply. */
    fun finish(): String {
        var spoken = ""
        if (pending.isNotEmpty()) {
            spoken = take(pending, ended = false)
            pending = ""
        }
        lineIsProse = false
        val open = fence
        if (open != null) {
            // A block the reply never closed still shows as code.
            visualLines.add(open)
            fence = null
        }
        return withoutTags(mediaTags.feed(spoken) + mediaTags.finish())
    }

    /** [spoken], after the files its tags named went on the screen. */
    private fun withoutTags(spoken: String): String {
        val files = mediaTags.takeFiles()
        if (files.isNotEmpty()) {
            if (lastBlock != null && lastBlock != Block.FILE) visualLines.add("")
            lastBlock = Block.FILE
            visualLines.addAll(files)
            fileLines.addAll(files)
        }
        return spoken
    }

    /** The start of the line in progress, released when it can't open a block, up to a possible link. */
    private fun releaseProse(): String {
        if (fence != null || pending.isEmpty()) return ""
        if (!lineIsProse) {
            val start = pending.dropWhile { it == ' ' || it == '\t' }
            // Too short to tell yet, or the start of a block.
            if (start.length < 3 || blockKind(start) != null) return ""
        }
        val cut = heldFrom(pending)
        if (cut <= 0) return ""
        val released = pending.substring(0, cut)
        pending = pending.substring(cut)
        lineIsProse = true
        return speakable(released)
    }

    /** One whole line (or the reply's last): said, or collected. */
    private fun take(line: String, ended: Boolean): String {
        val newline = if (ended) "\n" else ""
        val open = fence
        if (open != null) {
            visualLines.add(line)
            // Only a bare marker closes it; ```bash inside a block is content.
            val trimmed = line.trim()
            if (trimmed.startsWith(open) && trimmed.all { it == open[0] }) fence = null
            return ""
        }
        val trimmed = line.trim()
        val kind = if (lineIsProse) null else blockKind(trimmed)
        // An image of Hermes' own with words after it is said: the tag filter puts its file on the
        // screen.
        if (kind != null && !(kind == Block.IMAGE && soleMediaPath(line) == null && line.contains("MEDIA:", ignoreCase = true))) {
            if (lastBlock != null && (lastBlock != kind || kind == Block.CODE)) visualLines.add("")
            lastBlock = kind
            // A bare address is listed like the links said in a sentence.
            visualLines.add(if (kind == Block.LINK) "- $trimmed" else line)
            // An image of Hermes' own (`![x](MEDIA:…)`) is an attached file too.
            if (kind == Block.IMAGE) {
                val path = soleMediaPath(line)
                if (path != null) fileLines.add(if (path.any { it.isWhitespace() }) "MEDIA:`$path`" else "MEDIA:$path")
            }
            if (kind == Block.CODE) fence = trimmed.takeWhile { it == '`' || it == '~' }
            return ""
        }
        return speakable(line) + newline
    }

    /** What a line starting with [text] is, if it's a block for the screen. */
    private fun blockKind(text: String): Block? {
        if (text.startsWith("```") || text.startsWith("~~~")) return Block.CODE
        if (text.startsWith("|")) return Block.TABLE
        if (text.startsWith("![")) return Block.IMAGE
        if ((text.startsWith("http://") || text.startsWith("https://")) && !text.contains(" ")) return Block.LINK
        return null
    }

    /**
     * Where the held part of a line starts: at an unclosed link or image, a bare address still being
     * written, or what may begin one; the end when there's none.
     */
    private fun heldFrom(text: String): Int {
        // A "\r" waits for the "\n" that may follow it.
        var held = if (text.lastOrNull() == '\r') text.length - 1 else text.length
        val open = text.lastIndexOf('[')
        if (open >= 0 && !text.substring(open).contains(")")) {
            held = if (open > 0 && text[open - 1] == '!') open - 1 else open
        }
        // An address inside a link is the link's to hold.
        val address = text.lastIndexOf("http")
        if (address >= 0 &&
            (address == 0 || text[address - 1] != '(') &&
            !text.substring(address).contains(" ") &&
            address < held
        ) {
            held = address
        }
        // "ht" starting a word may become an address, "!" an image; a "!" ending a word ("Hello!")
        // is the sentence's.
        val scheme = "https://"
        for (length in minOf(scheme.length, text.length) downTo 1) {
            val matches = text.endsWith(scheme.substring(0, length)) || (length == 1 && text.endsWith("!"))
            if (!matches) continue
            val start = text.length - length
            val startsWord = start == 0 || !text[start - 1].isLetter()
            if (startsWord) held = minOf(held, start)
            break
        }
        return held
    }

    /** [text] as it's said: links by their titles and bare addresses left out, each listed for the screen. */
    private fun speakable(text: String): String {
        val (spoken, found) = withoutLinks(text)
        if (found.isEmpty()) return text
        if (lastBlock != null && lastBlock != Block.LINK) visualLines.add("")
        lastBlock = Block.LINK
        found.forEach { visualLines.add("- $it") }
        return spoken
    }

    private fun withoutLinks(text: String): Pair<String, List<String>> {
        if (!text.contains("](") && !text.contains("http")) return text to emptyList()
        var spoken = text
        val found = mutableListOf<String>()
        for (match in LINK.findAll(spoken).toList().asReversed()) {
            val title = match.groups[2]?.value ?: continue
            found.add(0, match.value)
            val isImage = !match.groups[1]?.value.isNullOrEmpty()
            spoken = spoken.substring(0, match.range.first) + (if (isImage) "" else title) + spoken.substring(match.range.last + 1)
        }
        val addresses = mutableListOf<String>()
        for (match in BARE_ADDRESS.findAll(spoken).toList().asReversed()) {
            addresses.add(0, match.value)
            spoken = spoken.substring(0, match.range.first) + spoken.substring(match.range.last + 1)
        }
        found += addresses
        return spoken to found
    }

    private companion object {
        /** A Markdown link or image, but not one whose target is a `MEDIA:` file (the tag filter has it). */
        val LINK = Regex("""(!?)\[([^\]]*)]\((?![^\S\n]*(?i:MEDIA):)([^)\s]+)\)""")

        /** An address's closing full stop or comma is the sentence's. */
        val BARE_ADDRESS = Regex("""https?://[^\s)]*[^\s).,;:!?]""")
    }
}

/**
 * Where a line's newline starts, `\r\n` being one newline as Swift's `Character` reads it; -1 when
 * the text holds none.
 */
private fun newlineIndex(text: String): Int? {
    for (index in text.indices) {
        val c = text[index]
        if (c == '\n' || c == '\r' || c == '\u000B' || c == '\u000C' || c == '\u0085' || c == '\u2028' || c == '\u2029') {
            return index
        }
    }
    return null
}

/** The characters the newline at [index] takes: two for a `\r\n`, else one. */
private fun newlineLength(text: String, index: Int): Int =
    if (text[index] == '\r' && index + 1 < text.length && text[index + 1] == '\n') 2 else 1

/** The path when [line] is exactly one `MEDIA:` tag (or one Markdown image of one) and nothing else. */
internal fun soleMediaPath(line: String): String? = GatewayMediaTags.soleMediaPath(line)

/**
 * Hermes' `MEDIA:<path>` delivery tags, as far as a voice call needs them: the same grammar as iOS
 * `Conduit/Views/Components/GatewayMediaTags.swift` (its `segments`, `soleMediaPath`,
 * `removingTags`, `normalizedPath`, `appendText`, `leftoverMarkers` and inline-code spans), so a tag
 * Hermes would deliver as a file is taken out of what is said and put on the call's screen.
 *
 * Not ported: `namingFiles`, `fileName` and `rewritingTags`' naming form (a voice model describing a
 * reply says a file came; a call doesn't), and the Desktop directives beside the tags
 * (`TranscriptDirectives`).
 */
internal object GatewayMediaTags {
    /** One piece of a line that holds at least one tag. */
    sealed interface Segment {
        data class Text(val text: String) : Segment

        /** A file path, with the label a Markdown image or link gave it. */
        data class Media(val path: String, val alt: String? = null) : Segment
    }

    /**
     * Hermes' `MEDIA_DELIVERY_EXTS` plus the Apple formats Conduit already recognised. A tag is
     * matched mid-sentence only when its path ends in one of these, as on Hermes.
     */
    val knownExtensions: List<String> = listOf(
        "png", "jpg", "jpeg", "gif", "webp", "bmp", "tiff", "tif", "heic", "heif", "svg",
        "mp4", "mov", "m4v", "avi", "mkv", "webm", "3gp",
        "mp3", "m2a", "wav", "ogg", "oga", "opus", "m4a", "aac", "flac", "caf", "aiff", "aif",
        "pdf", "docx", "doc", "odt", "rtf", "txt", "md", "epub",
        "xlsx", "xls", "ods", "csv", "tsv", "json", "xml", "yaml", "yml",
        "kmz", "kml", "geojson", "gpx",
        "pptx", "ppt", "odp", "key", "pages", "numbers",
        "zip", "tar", "gz", "tgz", "bz2", "xz", "7z", "rar", "apk", "ipa",
        "html", "htm",
    )

    /** Message-wide Hermes directives. They only steer delivery on other platforms, so Conduit never shows them. */
    val directives: List<String> = listOf("[[audio_as_voice]]", "[[as_document]]")

    private const val CJK_TERMINATORS = "（）〈〉《》：，。；！？、\u201C\u201D\u2018\u2019【】"

    private val extensionAlternation: String =
        knownExtensions.sortedWith(compareByDescending<String> { it.length }.thenBy { it }).joinToString("|")

    /** The grammar's path alternatives for a quoted path ([quote] is the quote itself). */
    private fun quoted(quote: String): String = quote +
        """(?:(?:~/|/|[A-Za-z]:[/\\])[^""" + quote + """\n]+?|[^""" + quote + """\n]+?\.(?:""" +
        extensionAlternation + "))" + quote

    private val tagExpression: Regex = Regex(
        """[`"'*_]{0,3}MEDIA:[^\S\n]*""" +
            "(" + quoted("`") + "|" + quoted("\"") + "|" + quoted("'") + "|" +
            """(?:~/|/|[A-Za-z]:[/\\])\S+?(?:[^\S\n]+\S+?)*?\.(?:""" + extensionAlternation + "))" +
            """(?=[\s`"'*_,;:)\]}\[""" + CJK_TERMINATORS + """]|MEDIA:|\.(?:\s|\z)|\z)[`"'*_]{0,3}\.?""",
        RegexOption.IGNORE_CASE,
    )

    private val wholeLineExpression: Regex = Regex(
        """\A[`"'*_]{0,3}MEDIA:[^\S\n]*((?:~/|/|[A-Za-z]:[/\\]).*?)[`"'*_]{0,3}\z""",
        RegexOption.IGNORE_CASE,
    )

    private val markdownImageExpression: Regex = Regex(
        """\A!?\[([^\]]*)]\([^\S\n]*MEDIA:[^\S\n]*(.+?)(?:[^\S\n]+(?:"[^"\n]*"|'[^'\n]*'))?[^\S\n]*\)\z""",
        RegexOption.IGNORE_CASE,
    )

    /** The `[label](` or `![label](` just before a mid-line tag. */
    private val linkOpenerExpression: Regex = Regex("""!?\[([^\]]*)]\([^\S\n]*\z""")

    /** The optional quoted title and `)` just after a mid-line tag. */
    private val linkCloserExpression: Regex = Regex("""(?:[^\S\n]+(?:"[^"\n]*"|'[^'\n]*'))?[^\S\n]*\)""")

    private val pathSeparatorFollowedBySpace = Regex("""\)\s""")

    private val extendedName = Regex("""\.[A-Za-z0-9]{1,10}\z""")

    /** Text between tags, dropped when it is only list markers, emphasis or punctuation left behind by the tag. */
    val leftoverMarkers: Set<Char> =
        setOf('-', '+', '*', '_', '~', '`', '\'', '"', '(', ')', '[', ']', '{', '}', '.', ',', ';', ':', '!', '?', '>', '#')

    /**
     * Splits [line] into text and media, or returns null when it holds no tag (and no directive) so
     * the caller says it unchanged. An empty list means the line held only directives.
     */
    fun segments(line: String): List<Segment>? {
        if (!line.contains("MEDIA:", ignoreCase = true) && directives.none { line.contains(it) }) return null
        var source = line
        var removedDirective = false
        for (directive in directives) {
            if (source.contains(directive)) {
                source = source.replace(directive, "")
                removedDirective = true
            }
        }
        val trimmed = source.trim()
        // Hermes masks blockquotes: a quoted tag is an example, not a file.
        if (trimmed.startsWith(">")) {
            if (!removedDirective) return null
            val quoted = trimmed.dropWhile { it == '>' || it.isWhitespace() }
            return if (quoted.isEmpty()) emptyList() else listOf(Segment.Text(trimmed))
        }

        markdownImageExpression.find(trimmed)?.let { image ->
            val path = normalizedPath(image.groupValues[2])
            // Two tags, a tag and a link, or a tag and words in brackets, on the line: each is read
            // on its own below.
            if (path != null &&
                !path.contains("MEDIA:", ignoreCase = true) &&
                !path.contains("](") &&
                !pathSeparatorFollowedBySpace.containsMatchIn(path)
            ) {
                val alt = image.groupValues[1].trim()
                return listOf(Segment.Media(path, alt.ifEmpty { null }))
            }
        }

        val codeSpans = inlineCodeSpans(trimmed)
        val result = mutableListOf<Segment>()
        var cursor = 0
        for (match in tagExpression.findAll(trimmed)) {
            // A link title consumed with an earlier tag can hold another tag; it is part of that
            // link, not a file of its own.
            if (match.range.first < cursor) continue
            val within = trimmed.substring(match.range)
            val keywordOffset = within.indexOf("MEDIA:", ignoreCase = true)
            if (keywordOffset >= 0) {
                val keyword = match.range.first + keywordOffset
                if (codeSpans.any { keyword > it.first && keyword < it.last }) continue
            }
            val path = normalizedPath(match.groupValues[1]) ?: continue
            var before = trimmed.substring(cursor, match.range.first)
            var end = match.range.last + 1
            var alt: String? = null
            // A Markdown link or image around a mid-sentence tag ("see [the report](MEDIA:/r.pdf)
            // here"): its label names the card and its brackets don't stay behind as text.
            val opener = linkOpenerExpression.find(before)
            if (opener != null) {
                val closer = linkCloserExpression.matchAt(trimmed, end)
                if (closer != null) {
                    val label = opener.groupValues[1].trim()
                    alt = label.ifEmpty { null }
                    before = before.substring(0, opener.range.first)
                    end = closer.range.last + 1
                }
            }
            appendText(before, result)
            result.add(Segment.Media(path, alt))
            cursor = end
        }
        if (result.any { it is Segment.Media }) {
            appendText(trimmed.substring(cursor), result)
            return result
        }
        val whole = wholeLinePath(trimmed)
        if (whole != null && codeSpans.none { it.first == 0 }) return listOf(Segment.Media(whole))
        if (removedDirective) return if (trimmed.isEmpty()) emptyList() else listOf(Segment.Text(trimmed))
        return null
    }

    /** The path when [line] is exactly one tag and nothing else. */
    fun soleMediaPath(line: String): String? {
        val segments = segments(line.trim()) ?: return null
        if (segments.size != 1) return null
        val only = segments[0]
        return if (only is Segment.Media) only.path else null
    }

    /** [text] with every tag and directive removed, for places that read a reply rather than render it. */
    fun removingTags(text: String): String {
        if (!text.contains("MEDIA:", ignoreCase = true) && directives.none { text.contains(it) }) return text
        return text.split("\n").mapNotNull { line ->
            val segments = segments(line) ?: return@mapNotNull line
            // A link's label is words the reader wrote; the path is not.
            val kept = segments.mapNotNull { segment ->
                when (segment) {
                    is Segment.Text -> segment.text
                    is Segment.Media -> segment.alt
                }
            }
            if (kept.isEmpty()) null else kept.joinToString(" ")
        }.joinToString("\n")
    }

    private fun wholeLinePath(line: String): String? {
        val raw = wholeLineExpression.find(line)?.groupValues?.get(1) ?: return null
        // A second tag on the line means two files, not one spaced path.
        if (raw.contains("MEDIA:", ignoreCase = true)) return null
        val path = normalizedPath(raw) ?: return null
        // With spaces, only a name ending in an extension reads as a file.
        if (path.any { it.isWhitespace() }) {
            val name = path.split('/', '\\').lastOrNull { it.isNotEmpty() } ?: ""
            if (extendedName.find(name) == null) return null
        }
        return path
    }

    /** Strips quoting and trailing punctuation, as Hermes' `_normalize_media_tag_path` does. */
    fun normalizedPath(raw: String): String? {
        var path = raw.trim()
        if (path.length >= 2 && path.first() == path.last() && "`\"'".contains(path.first())) {
            path = path.substring(1, path.length - 1).trim()
        }
        while (path.isNotEmpty() && "`\"'".contains(path.first())) path = path.drop(1)
        while (path.isNotEmpty() && "`\"',.;:)}]".contains(path.last())) path = path.dropLast(1)
        // A path that is only an anchor ("/", "~/") names no file.
        val name = path.split('/', '\\').lastOrNull { it.isNotEmpty() } ?: ""
        if (name.isEmpty() || name == "~" || (name.length == 2 && name.endsWith(":"))) return null
        return path
    }

    /** Text between tags, dropped when it is only list markers, emphasis or punctuation left behind. */
    private fun appendText(raw: String, result: MutableList<Segment>) {
        val text = raw.trim()
        if (text.none { !it.isWhitespace() && it !in leftoverMarkers }) return
        result.add(Segment.Text(text))
    }

    /** Ranges of single-backtick inline code, so a tag shown as an example stays text. */
    private fun inlineCodeSpans(line: String): List<IntRange> {
        val spans = mutableListOf<IntRange>()
        var open = -1
        for (index in line.indices) {
            if (line[index] != '`') continue
            if (open >= 0) {
                spans += open until index + 1
                open = -1
            } else {
                open = index
            }
        }
        return spans
    }
}

/**
 * Keeps Hermes' `MEDIA:<path>` delivery tags and its `[[audio_as_voice]]` style directives out of what
 * a voice says. Ported from iOS `Conduit/Voice/SpokenMediaTagFilter.swift`, streaming: a tag can
 * arrive split anywhere, so from where one may begin (its `[label](` or emphasis included) to the end
 * of its line is held, then the whole line is read with [GatewayMediaTags]' grammar and what wasn't
 * said yet is said. Text that can't become a tag ("social media: we shipped") is released as it comes.
 *
 * The files taken out of what was said are kept as tags the call's screen shows as files
 * ([takeFiles]). A fenced code block's directives are said as written ([CodeFence]).
 *
 * Not ported: `TranscriptDirectives`' Desktop pieces (`::richui`, `::preview`, `{{page…}}`) — only
 * `[[audio_as_voice]]` and `[[as_document]]` are read — and `PulseAddedDirective`/`DesktopCardDirective`
 * spoken notes.
 */
internal class SpokenMediaTagFilter {
    /** The current line from a possible tag on, not released yet. */
    private var held = ""

    /** The current line's text already released. */
    private var said = ""

    /** The files taken out of what was said, as tags the call's screen shows as files. */
    private val files = mutableListOf<String>()

    /** A fenced code block the reply is in: its directives are said as written. */
    private val fence = CodeFence()

    fun reset() {
        held = ""
        said = ""
        files.clear()
        fence.reset()
    }

    /** Speakable text that can be released now. */
    fun feed(text: String): String {
        var pending = held + text
        held = ""
        val spoken = StringBuilder()
        while (true) {
            val newline = newlineIndex(pending) ?: break
            // A "\r" may be the start of a "\r\n" still to come.
            if (pending[newline] == '\r' && newline == pending.length - 1) break
            spoken.append(clean(pending.substring(0, newline), ended = true))
            pending = pending.substring(newline + newlineLength(pending, newline))
        }
        val cut = heldFrom(pending)
        val released = pending.substring(0, cut)
        said += released
        spoken.append(released)
        held = pending.substring(cut)
        return spoken.toString()
    }

    /** Everything still held, at the end of the reply. */
    fun finish(): String {
        val rest = clean(held, ended = false)
        held = ""
        return rest
    }

    /** The files found since the last call. */
    fun takeFiles(): List<String> {
        val taken = files.toList()
        files.clear()
        return taken
    }

    /** The rest of a line ([part], after what was said of it), as it's said. */
    private fun clean(part: String, ended: Boolean): String {
        val newline = if (ended) "\n" else ""
        val earlier = said
        said = ""
        val line = earlier + part
        // A quoted directive is an example, said as written, as is one in code: the fence is tracked
        // line by line whether or not this line's tags are read.
        fence.isCode(line)
        val segments = GatewayMediaTags.segments(line)
        if (segments == null) return part + newline
        val kept = mutableListOf<String>()
        for (segment in segments) {
            when (segment) {
                is GatewayMediaTags.Segment.Text -> kept.add(segment.text)
                is GatewayMediaTags.Segment.Media -> {
                    // A link's label is words the reply wrote; the path is not.
                    segment.alt?.let { kept.add(it) }
                    files.add(if (segment.path.any { it.isWhitespace() }) "MEDIA:`${segment.path}`" else "MEDIA:${segment.path}")
                }
            }
        }
        // A line that was only a tag says nothing; one whose words were said already keeps its end.
        if (kept.isEmpty()) return if (earlier.isEmpty()) "" else newline
        val spoken = line.takeWhile { it.isWhitespace() } + kept.joinToString(" ")
        if (spoken.startsWith(earlier)) return spoken.substring(earlier.length) + newline
        // Said differently already: the rest, without its tags. TranscriptDirectives.readable isn't
        // ported, so the part is read as it stands.
        val rest = GatewayMediaTags.removingTags(part)
        return (if (part.firstOrNull()?.isWhitespace() == true && rest.firstOrNull()?.isWhitespace() != true) " " else "") + rest + newline
    }

    /** Where the held part of a line starts: at a tag or directive, or at what may still become one. */
    private fun heldFrom(text: String): Int {
        // A "\r" waits for the "\n" that may follow it.
        var held = if (text.lastOrNull() == '\r') text.length - 1 else text.length
        var search = 0
        while (true) {
            val tag = text.indexOf("MEDIA:", search, ignoreCase = true)
            if (tag < 0) break
            if (mayStartPath(text.substring(tag + 6))) {
                held = minOf(held, opening(tag, text))
                break
            }
            search = tag + 6
        }
        // "MEDI" may become a tag, even glued to a word, as the grammar reads it.
        val keyword = "MEDIA"
        for (length in minOf(keyword.length, text.length) downTo 1) {
            val start = text.length - length
            if (text.regionMatches(start, keyword, 0, length, ignoreCase = true)) {
                held = minOf(held, opening(start, text))
                break
            }
        }
        // A Markdown link or image still open may wrap a tag, a "!" not ending a word may open an
        // image ("Hello!" is said), and emphasis or a quote may open a tag.
        openLink.find(text)?.let { held = minOf(held, it.range.first) }
        var markup = text.length
        while (markup > 0 && text.length - markup < 3 && tagOpeners.contains(text[markup - 1])) markup--
        if (markup == text.length && text.lastOrNull() == '!') {
            val bang = text.length - 1
            if (bang == 0 || !(text[bang - 1].isLetter() || text[bang - 1].isDigit())) markup = bang
        }
        held = minOf(held, markup)
        // A directive, written or still being written, goes with its line.
        search = 0
        while (true) {
            val open = text.indexOf("[[", search)
            if (open < 0) break
            val rest = text.substring(open)
            if (GatewayMediaTags.directives.any { it.startsWith(rest) || rest.startsWith(it) }) {
                held = minOf(held, open)
                break
            }
            search = open + 2
        }
        // A Desktop directive, `::` at a word's start or a `:` that may become one, goes with its
        // line too.
        search = 0
        while (true) {
            val colons = text.indexOf("::", search)
            if (colons < 0) break
            if (colons == 0 || text[colons - 1].isWhitespace()) {
                held = minOf(held, colons)
                break
            }
            search = colons + 2
        }
        if (text.lastOrNull() == ':') {
            val colon = text.length - 1
            if (colon == 0 || text[colon - 1].isWhitespace()) held = minOf(held, colon)
        }
        // Spaces go with a tag that may follow them, and a line's opening markers ("- ", "**") with
        // one too; with none, it's said as it came.
        if (held < text.length) {
            while (held > 0 && text[held - 1].isWhitespace()) held--
        }
        if (said.isEmpty() && text.substring(0, held).all { it.isWhitespace() || it in GatewayMediaTags.leftoverMarkers }) {
            return 0
        }
        return held
    }

    /** Where a tag starting at [start] begins with what goes with it: emphasis, quote, and a link's `[label](`. */
    private fun opening(start: Int, text: String): Int {
        var begin = start
        while (begin > 0 && start - begin < 3 && tagOpeners.contains(text[begin - 1])) begin--
        val before = text.substring(0, begin)
        val link = linkBefore.find(before)
        return link?.range?.first ?: begin
    }

    /** Whether what follows `MEDIA:` may still be a path: a quote or backtick, `/`, `~/`, a drive letter, or nothing yet. */
    private fun mayStartPath(rest: String): Boolean {
        val path = rest.dropWhile { it == ' ' || it == '\t' }
        if (path.isEmpty()) return true
        val first = path[0]
        if ("`\"'/".contains(first)) return true
        val next = path.getOrNull(1)
        if (first == '~') return next == null || next == '/'
        if (first.code >= 128 || !first.isLetter()) return false
        val colon = next ?: return true
        if (colon != ':') return false
        val slash = path.getOrNull(2)
        return slash == null || slash == '/' || slash == '\\'
    }

    companion object {
        /** [text] with its tags taken out, as one whole reply (iOS `SpokenMediaTagFilter.filter`). */
        fun filter(text: String): String {
            val filter = SpokenMediaTagFilter()
            return filter.feed(text) + filter.finish()
        }

        /** Emphasis or quotes the grammar takes as part of a tag. */
        private val tagOpeners: Set<Char> = setOf('`', '"', '\'', '*', '_')

        /** `[label`, `[label]` or `[label](` at the end, which a tag may follow. */
        private val openLink = Regex("""!?\[[^\[\]]{0,80}(?:\](?:\([^\S\n]*)?)?\z""")

        /** `[label](` just before a tag, which the tag's file takes. */
        private val linkBefore = Regex("""!?\[[^\[\]]*]\([^\S\n]*\z""")
    }
}

/**
 * Fenced code blocks, line by line: a directive inside one is code, said as written. The closer is
 * the opener's mark, at least as long, with nothing after it. Ported from iOS `CodeFence`
 * (`Conduit/Views/Components/TranscriptDirectives.swift`).
 */
internal class CodeFence {
    private var openMark: Char? = null
    private var openLength = 0

    /** Whether [line] is a fence line or inside a fenced block. Call it for every line, in order. */
    fun isCode(line: String): Boolean {
        val trimmed = line.trim()
        val mark = trimmed.firstOrNull()
        if (mark == '`' || mark == '~') {
            val run = trimmed.takeWhile { it == mark }.length
            val open = openMark
            if (open != null) {
                if (mark == open && run >= openLength && trimmed.drop(run).all { it.isWhitespace() }) {
                    openMark = null
                    openLength = 0
                }
                return true
            }
            if (run >= 3 && !(mark == '`' && trimmed.drop(run).contains('`'))) {
                openMark = mark
                openLength = run
                return true
            }
        }
        return openMark != null
    }

    fun reset() {
        openMark = null
        openLength = 0
    }
}
