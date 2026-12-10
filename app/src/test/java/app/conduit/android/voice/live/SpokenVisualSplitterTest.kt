package app.conduit.android.voice.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The splitter and its file-tag filter, ported from iOS
 * `ConduitTests/HermesVoiceGatewayTimeoutTests+LocalLive.swift`
 * (`testSpokenVisualSplitterGivesTheSameResultHoweverTheReplyIsSplit` and
 * `testSpokenVisualSplitterLeavesFileTagsUnsaid`).
 */
class SpokenVisualSplitterTest {
    @Test
    fun givesTheSameResultHoweverTheReplyIsSplit() {
        val reply = "Here's the plan, or https://example.com/plan.\n" +
            "https://example.com/raw\n" +
            "```swift\n" +
            "let x = 1\n" +
            "```\n" +
            "Inline ![chart](https://example.com/c.png) and [a link](https://example.com/l)!\n" +
            "~~~\n" +
            "open fence"

        fun split(size: Int): Pair<String, String> {
            val splitter = SpokenVisualSplitter()
            val said = StringBuilder()
            var index = 0
            while (index < reply.length) {
                val end = minOf(index + size, reply.length)
                said.append(splitter.feed(reply.substring(index, end)))
                index = end
            }
            said.append(splitter.finish())
            return said.toString() to splitter.visualMarkdown
        }

        val whole = split(reply.length)
        assertEquals("Here's the plan, or .\nInline  and a link!\n", whole.first)
        assertEquals(
            listOf(
                "- https://example.com/plan",
                "- https://example.com/raw",
                "",
                "```swift",
                "let x = 1",
                "```",
                "",
                "- ![chart](https://example.com/c.png)",
                "- [a link](https://example.com/l)",
                "",
                "~~~",
                "open fence",
                "~~~",
            ).joinToString("\n"),
            whole.second,
        )

        // A word ending in "h" or "ht" is said whole, at once.
        val words = SpokenVisualSplitter()
        assertEquals("Go with", words.feed("Go with"))
        assertEquals(" light ", words.feed(" light h"))
        assertEquals(" ok", words.feed("ttps://a.b ok"))
        assertEquals("- https://a.b", words.visualMarkdown)
        // So is a word ending in "!".
        val exclaimed = SpokenVisualSplitter()
        assertEquals("Hello!", exclaimed.feed("Hello!"))
        assertEquals(" See ", exclaimed.feed(" See !"))
        // A fence opened with a language inside a block is content, not its end.
        val nested = SpokenVisualSplitter()
        assertEquals("ls is still inside the block", "", nested.feed("```markdown\n```bash\nls\n"))
        assertEquals("After.\n", nested.feed("```\nAfter.\n"))
        assertEquals("```markdown\n```bash\nls\n```", nested.visualMarkdown)

        for (size in 1..9) {
            val parts = split(size)
            assertEquals("split every $size (said)", whole.first, parts.first)
            assertEquals("split every $size (visual)", whole.second, parts.second)
        }
    }

    @Test
    fun leavesFileTagsUnsaid() {
        // Ernest's Local voice call on the farm: his reply was a text_to_speech file tag, which the
        // speech server read out.
        val reply = "Here's your briefing.\n" +
            "MEDIA:/opt/data/cache/audio/tts_20261028_111922_603221.mp3\n" +
            "Social media: fine, and MEDIA:/tmp/b.pdf too [[audio_as_voice]]"

        fun split(size: Int): String {
            val splitter = SpokenVisualSplitter()
            val said = StringBuilder()
            var index = 0
            while (index < reply.length) {
                val end = minOf(index + size, reply.length)
                said.append(splitter.feed(reply.substring(index, end)))
                index = end
            }
            said.append(splitter.finish())
            return said.toString()
        }

        val whole = split(reply.length)
        assertFalse(whole, whole.contains("MEDIA"))
        assertFalse(whole, whole.contains("/opt/"))
        assertFalse(whole, whole.contains("[["))
        assertTrue(whole, whole.startsWith("Here's your briefing.\nSocial media: fine, and"))
        for (size in 1..9) {
            assertEquals("split every $size", whole, split(size))
        }

        assertEquals("only a tag: nothing said", "", SpokenMediaTagFilter.filter("MEDIA:/opt/data/cache/audio/tts_1.mp3"))
        assertEquals("Call me Medina, not media.", SpokenMediaTagFilter.filter("Call me Medina, not media."))

        // The files go on the call's screen, as the chat shows them.
        val splitter = SpokenVisualSplitter()
        splitter.feed(reply) + splitter.finish()
        assertEquals(
            "MEDIA:/opt/data/cache/audio/tts_20261028_111922_603221.mp3\nMEDIA:/tmp/b.pdf",
            splitter.visualMarkdown,
        )

        // A tag written as a link is said by its label, and its file goes on the screen as a file.
        splitter.reset()
        assertEquals("See the report now.\n", splitter.feed("See [the report](MEDIA:/r.pdf) now.\n") + splitter.finish())
        assertEquals("MEDIA:/r.pdf", splitter.visualMarkdown)
        splitter.reset()
        assertEquals("See the report now.\n", splitter.feed("See [the report](media:/r.pdf) now.\n") + splitter.finish())
        assertEquals("MEDIA:/r.pdf", splitter.visualMarkdown)

        // A reply the call cuts off for its own line keeps its files.
        splitter.reset()
        splitter.feed("Here you go.\nMEDIA:/r.pdf\nAnd then")
        splitter.dropSpeech()
        assertEquals("MEDIA:/r.pdf", splitter.fileMarkdown)
        assertEquals("MEDIA:/r.pdf", splitter.visualMarkdown)

        // An image of Hermes' own on its line is a file as well.
        splitter.reset()
        splitter.feed("![chart](MEDIA:/tmp/a.png)\nDone.") + splitter.finish()
        assertEquals("MEDIA:/tmp/a.png", splitter.fileMarkdown)
        // One with words after it is said, and its file shown.
        splitter.reset()
        assertEquals("chart Here it is.\n", splitter.feed("![chart](MEDIA:/tmp/a.png) Here it is.\n") + splitter.finish())
        assertEquals("MEDIA:/tmp/a.png", splitter.fileMarkdown)

        // Windows line ends read as lines, however they arrive.
        val crlf = "Here you go.\r\nMEDIA:/r.pdf\r\nDone."
        for (size in listOf(1, 2, crlf.length)) {
            splitter.reset()
            val said = StringBuilder()
            var start = 0
            while (start < crlf.length) {
                val end = minOf(start + size, crlf.length)
                said.append(splitter.feed(crlf.substring(start, end)))
                start = end
            }
            assertEquals("split every $size", "Here you go.\nDone.", said.toString() + splitter.finish())
            assertEquals("split every $size", "MEDIA:/r.pdf", splitter.fileMarkdown)
        }
    }
}
