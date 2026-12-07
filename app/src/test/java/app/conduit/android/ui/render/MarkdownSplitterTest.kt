package app.conduit.android.ui.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.system.measureTimeMillis

class MarkdownSplitterTest {
    @Test
    fun inlineMath() {
        val segs = splitMarkdown("a \$x\$ b")
        assertTrue(segs.any { it is MathSegment })
    }

    @Test
    fun blockMath() {
        val segs = splitMarkdown("$$\nx^2\n$$")
        assertEquals(1, segs.size)
        assertTrue(segs[0] is MathSegment)
        assertEquals(true, (segs[0] as MathSegment).display)
    }

    @Test
    fun mermaid() {
        val segs = splitMarkdown("```mermaid\ngraph TD; A-->B;\n```")
        assertTrue(segs.any { it is MermaidSegment })
    }

    @Test
    fun preview() {
        val segs = splitMarkdown("::preview{file=\"x.html\"}")
        assertTrue(segs.any { it is PreviewSegment })
        assertEquals("x.html", (segs.first { it is PreviewSegment } as PreviewSegment).path)
    }

    @Test
    fun previewSingleQuotes() {
        val segs = splitMarkdown("::preview{file='x.html'}")
        assertEquals("x.html", (segs.first { it is PreviewSegment } as PreviewSegment).path)
    }

    @Test
    fun previewWithoutAFileStaysText() {
        val segs = splitMarkdown("::preview{}")
        assertTrue(segs.none { it is PreviewSegment })
    }

    @Test
    fun malformedUnclosedDollar() {
        val input = "hello $$\nno close"
        val segs = splitMarkdown(input)
        assertTrue(segs.none { it is MathSegment })
    }

    @Test
    fun malformedUnclosedMermaid() {
        val input = "```mermaid\ngraph TD\nno close"
        val segs = splitMarkdown(input)
        assertTrue(segs.none { it is MermaidSegment })
    }

    @Test
    fun hugeCodeBlockFast() {
        val code = "```\n" + "line\n".repeat(2000) + "```"
        val ms = measureTimeMillis { splitMarkdown(code) }
        assertTrue("took ${ms}ms", ms < 200)
    }

    @Test
    fun hugeTableFast() {
        val table = (1..200).joinToString("\n") { "| a | b |\n|---|---|\n| 1 | 2 |" }
        val ms = measureTimeMillis { splitMarkdown(table) }
        assertTrue("took ${ms}ms", ms < 200)
    }
}