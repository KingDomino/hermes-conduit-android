package app.conduit.android.ui.render

import java.util.Locale

/**
 * Splits a Markdown document into renderable segments: plain text, math,
 * Mermaid diagrams, inline HTML pages and ::preview cards.
 *
 * Line-oriented and O(n) so a 2 000-line code block or a 200-row table
 * splits in well under 200 ms. Malformed/unterminated constructs are left
 * as plain text rather than producing a partial segment.
 */
object MarkdownSplitter {
    fun split(input: String): List<MarkdownSegment> {
        return splitMarkdown(input)
    }
}

/** Top-level entry point used by tests and callers. */
fun splitMarkdown(input: String): List<MarkdownSegment> = splitMarkdownSegments(input)

fun splitMarkdownSegments(input: String): List<MarkdownSegment> = splitMarkdownImpl(input)

fun parseMarkdown(input: String): List<MarkdownSegment> = splitMarkdownImpl(input)

private fun splitMarkdownImpl(input: String): List<MarkdownSegment> {
    val text = input.replace("\r\n", "\n").replace("\r", "\n")
    val lines = text.split("\n")
    val out = mutableListOf<MarkdownSegment>()
    val textBuf = StringBuilder()

    fun flushText() {
        if (textBuf.length > 0) {
            out.add(TextSegment(textBuf.toString()))
            textBuf.setLength(0)
        }
    }

    var i = 0
    val n = lines.size
    while (i < n) {
        val line = lines[i]

        // Fenced code block
        val fence = fenceMarker(line)
        if (fence != null) {
            // find closing fence
            var j = i + 1
            var closed = false
            while (j < n) {
                if (fenceMarker(lines[j]) == fence) { closed = true; break }
                j++
            }
            if (!closed) {
                // Malformed: treat the rest as plain text.
                for (k in i until n) {
                    if (textBuf.length > 0) textBuf.append('\n')
                    textBuf.append(lines[k])
                }
                i = n
                continue
            }
            val lang = fenceLanguage(line).lowercase(Locale.US)
            val code = lines.subList(i + 1, j).joinToString("\n")
            if (lang == "mermaid") {
                flushText()
                out.add(MermaidSegment(code))
            } else {
                // keep the whole fenced block as text
                for (k in i..j) {
                    if (textBuf.length > 0) textBuf.append('\n')
                    textBuf.append(lines[k])
                }
            }
            i = j + 1
            continue
        }

        // ::preview directive
        val preview = parsePreview(line.trim())
        if (preview != null) {
            flushText()
            out.add(preview)
            i++
            continue
        }

        // Block math $$ ... $$
        if (line.trim().startsWith("$$")) {
            // single-line $$...$$
            val trimmed = line.trim()
            if (trimmed.length > 4 && trimmed.endsWith("$$") && trimmed.indexOf("$$", 2) > 2) {
                val latex = trimmed.substring(2, trimmed.length - 2).trim()
                flushText()
                out.add(MathSegment(latex, true))
                i++
                continue
            }
            // multi-line
            var j = i + 1
            var closed2 = false
            while (j < n) {
                if (lines[j].trim() == "$$" || lines[j].trim().endsWith("$$")) { closed2 = true; break }
                j++
            }
            if (!closed2) {
                // malformed: treat as plain text (append line and continue)
                if (textBuf.length > 0) textBuf.append('\n')
                textBuf.append(line)
                i++
                continue
            }
            val latex = lines.subList(i + 1, j).joinToString("\n").trim()
            // also handle trailing $$ on closing line
            flushText()
            out.add(MathSegment(latex, true))
            i = j + 1
            continue
        }

        // Block math \[ ... \]
        if (line.trim().startsWith("\\[")) {
            val trimmed = line.trim()
            if (trimmed.endsWith("\\]") && trimmed.length > 4) {
                val latex = trimmed.substring(2, trimmed.length - 2).trim()
                flushText()
                out.add(MathSegment(latex, true))
                i++
                continue
            }
            var j = i + 1
            var closed2 = false
            while (j < n) {
                if (lines[j].trim().endsWith("\\]")) { closed2 = true; break }
                j++
            }
            if (!closed2) {
                if (textBuf.length > 0) textBuf.append('\n')
                textBuf.append(line)
                i++
                continue
            }
            val latex = (listOf(line.trim().removePrefix("\\[")) + lines.subList(i + 1, j)).joinToString("\n")
                .trim().removeSuffix("\\]").trim()
            flushText()
            out.add(MathSegment(latex, true))
            i = j + 1
            continue
        }

        // HTML page start (ReplyHTML-style): line starts with a page tag
        if (startsHtmlPage(line)) {
            flushText()
            // collect until tag balance closes
            val span = collectHtmlPage(lines, i)
            val html = lines.subList(i, span).joinToString("\n").trim()
            out.add(HtmlSegment(html))
            i = span
            continue
        }

        // Inline splitting for math on this line
        val inlineParts = splitInlineMath(line)
        if (inlineParts.size == 1 && inlineParts[0] is TextSegment && inlineParts[0].raw == line) {
            // no math; append line
            if (textBuf.length > 0) textBuf.append('\n')
            textBuf.append(line)
        } else {
            flushText()
            for (p in inlineParts) {
                when (p) {
                    is TextSegment -> {
                        // merge consecutive text? keep separate; but for simplicity append to buf
                        if (textBuf.length > 0 && !textBuf.endsWith("\n")) textBuf.append('\n')
                        textBuf.append(p.text)
                    }
                    else -> {
                        flushText()
                        out.add(p)
                    }
                }
            }
            // After inline math, if textBuf has content, flush to avoid merging with next line oddly.
            // Keep textBuf for following plain lines.
        }
        i++
    }

    flushText()

    // Inline math may have left text in buf; ensure no empty segments
    val result = out.filter { seg ->
        when (seg) {
            is TextSegment -> seg.text.isNotBlank() || out.size == 1
            else -> true
        }
    }
    // If everything filtered out, keep original as text
    return if (result.isEmpty()) listOf(TextSegment(input)) else result
}

private fun fenceMarker(line: String): String? {
    val t = line.trimStart()
    return when {
        t.startsWith("```") -> "```"
        t.startsWith("~~~") -> "~~~"
        else -> null
    }
}

private fun fenceLanguage(line: String): String {
    val t = line.trimStart()
    val marker = if (t.startsWith("```")) "```" else "~~~"
    return t.removePrefix(marker).trim().split(Regex("\\s+")).firstOrNull() ?: ""
}

private fun parsePreview(line: String): PreviewSegment? {
    // ::preview{file="..."} or ::preview{html="..."}; attributes are
    // key="value" or key='value' (iOS TranscriptDirectives.swift:37-39).
    val regex = Regex("""^::preview\{(.*)\}\s*$""")
    val m = regex.find(line) ?: return null
    val attrs = m.groupValues[1]
    var path: String? = null
    var html: String? = null
    Regex("""file\s*=\s*(?:"([^"]*)"|'([^']*)')""").find(attrs)?.let { match ->
        path = (match.groupValues[2].ifEmpty { match.groupValues[1] }).trim()
    }
    Regex("""html\s*=\s*(?:"([^"]*)"|'([^']*)')""").find(attrs)?.let { match ->
        html = (match.groupValues[2].ifEmpty { match.groupValues[1] }).trim()
    }
    if (path == null && html == null) {
        // maybe path=...
        Regex("""path\s*=\s*(?:"([^"]*)"|'([^']*)')""").find(attrs)?.let { match ->
            path = (match.groupValues[2].ifEmpty { match.groupValues[1] }).trim()
        }
    }
    if (path.isNullOrEmpty() && html.isNullOrEmpty()) return null
    return PreviewSegment(path = path, html = html)
}

private val pageTags = setOf(
    "html","head","body","style","script","div","table","svg","canvas","section","article","figure","header","footer","main","nav","aside","form",
    "img","picture","video","audio","iframe","center","h1","h2","h3","h4","h5","h6","p","ul","ol","dl","blockquote","pre","button","input","select","textarea",
    "link","meta","template"
)

private fun startsHtmlPage(line: String): Boolean {
    val t = line.trimStart()
    if (!t.startsWith("<")) return false
    val m = Regex("""^<{1,3}\s*!?([a-zA-Z][a-zA-Z0-9]*)""").find(t) ?: return false
    val name = (m.groupValues.getOrNull(1) ?: "").lowercase()
    // handle doctype
    if (t.lowercase().startsWith("<!doctype")) return true
    return pageTags.contains(name)
}

private fun collectHtmlPage(lines: List<String>, start: Int): Int {
    // collect until tag balance 0 (simple) or blank line followed by non-html
    var depth = 0
    var i = start
    val n = lines.size
    var seenTag = false
    while (i < n) {
        val line = lines[i]
        // count tags
        val opens = Regex("<[a-zA-Z][a-zA-Z0-9]*[^>]*>").findAll(line).count()
        val closes = Regex("</[a-zA-Z][a-zA-Z0-9]*>").findAll(line).count()
        val selfClosing = Regex("<[a-zA-Z][a-zA-Z0-9]*[^>]*/>").findAll(line).count()
        depth += opens - selfClosing - closes
        seenTag = seenTag || opens > 0
        i++
        if (seenTag && depth <= 0 && i > start) {
            // ensure next line not another page tag? break
            break
        }
        if (i - start > 10000) break
    }
    return i
}

private fun splitInlineMath(line: String): List<MarkdownSegment> {
    // Returns list of Text/Math segments for a single line.
    val result = mutableListOf<MarkdownSegment>()
    var buf = StringBuilder()
    var i = 0
    val s = line
    val n = s.length
    while (i < n) {
        // inline code span: copy verbatim
        if (s[i] == '`') {
            var run = i
            while (run < n && s[run] == '`') run++
            val bt = s.substring(i, run)
            // find closing
            var j = s.indexOf(bt, run)
            if (j < 0) j = n
            else j += bt.length
            buf.append(s.substring(i, j))
            i = j
            continue
        }
        // \( ... \)
        if (i + 1 < n && s[i] == '\\' && s[i+1] == '(') {
            val end = s.indexOf("\\)", i + 2)
            if (end >= 0) {
                if (buf.length > 0) { result.add(TextSegment(buf.toString())); buf.setLength(0) }
                result.add(MathSegment(s.substring(i + 2, end), false))
                i = end + 2
                continue
            }
        }
        // \[ ... \] inline
        if (i + 1 < n && s[i] == '\\' && s[i+1] == '[') {
            val end = s.indexOf("\\]", i + 2)
            if (end >= 0) {
                if (buf.length > 0) { result.add(TextSegment(buf.toString())); buf.setLength(0) }
                result.add(MathSegment(s.substring(i + 2, end), true))
                i = end + 2
                continue
            }
        }
        // $ ... $  (not $$)
        if (s[i] == '$' && (i == 0 || s[i-1] != '$') && (i + 1 < n && s[i+1] != '$')) {
            val end = s.indexOf('$', i + 1)
            if (end > i + 1) {
                // ensure not empty and no newline
                val latex = s.substring(i + 1, end)
                if (!latex.contains('\n')) {
                    if (buf.length > 0) { result.add(TextSegment(buf.toString())); buf.setLength(0) }
                    result.add(MathSegment(latex, false))
                    i = end + 1
                    continue
                }
            }
        }
        buf.append(s[i])
        i++
    }
    if (buf.length > 0) result.add(TextSegment(buf.toString()))
    if (result.isEmpty()) result.add(TextSegment(line))
    return result
}