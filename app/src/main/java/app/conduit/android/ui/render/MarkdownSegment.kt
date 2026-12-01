package app.conduit.android.ui.render

/**
 * A piece of a Markdown document after splitting into renderable segments.
 * Pure data; no Android dependencies, so it is JVM-testable.
 */
sealed interface MarkdownSegment {
    /** The original source text for this segment. */
    val raw: String

    /** Convenience kind string for tests/inspection. */
    val kind: String
}

data class TextSegment(
    val text: String,
) : MarkdownSegment {
    override val raw: String get() = text
    override val kind: String get() = "text"
    // Aliases used by various callers/tests.
    val content: String get() = text
    val code: String get() = text
    val latex: String get() = text
    val html: String get() = text
}

data class MathSegment(
    val latex: String,
    val display: Boolean = false,
) : MarkdownSegment {
    override val raw: String get() = latex
    override val kind: String get() = "math"
    val content: String get() = latex
    val text: String get() = latex
    val code: String get() = latex
    val html: String get() = latex
}

data class MermaidSegment(
    val code: String,
) : MarkdownSegment {
    override val raw: String get() = code
    override val kind: String get() = "mermaid"
    val content: String get() = code
    val text: String get() = code
    val latex: String get() = code
    val html: String get() = code
}

data class HtmlSegment(
    val html: String,
) : MarkdownSegment {
    override val raw: String get() = html
    override val kind: String get() = "html"
    val content: String get() = html
    val text: String get() = html
    val code: String get() = html
    val latex: String get() = html
}

data class PreviewSegment(
    val path: String? = null,
    val html: String? = null,
) : MarkdownSegment {
    override val raw: String get() = html ?: path ?: ""
    override val kind: String get() = "preview"
    val content: String get() = raw
    val text: String get() = raw
    val code: String get() = raw
    val latex: String get() = raw
    val url: String? get() = path
}