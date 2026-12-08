package app.conduit.android.proto

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plan 2 Task 2.6 slice C: the diff card (iOS `Cards/RichDiffCard.swift`,
 * rules in `RichCardSchema.swift:705-740, 796-801`).
 */
class DiffCardsTest {

    private fun parse(vararg cards: String): List<RichCard> =
        Cards.cards(Json.parseToJsonElement("[${cards.joinToString(",")}]"))

    private fun card(json: String): RichCard = parse(json).single()

    private fun tool(output: String) =
        ToolStep(id = "tool-1", name = "conduit_show", input = null, output = output, done = true)

    private val review =
        """
        {"type":"diff","title":"Review","source":{"name":"Hermes"},
         "diff":{"added":14,"removed":3,"files":[
           {"path":"src/app/Main.kt","status":"modified","added":10,"removed":2,"hunks":[
             {"old_start":3,"new_start":3,"context":"fun main()",
              "lines":[" keep","-old value","+new value","+extra"]},
             {"old_start":12,"new_start":13,"lines":[" next","-gone"]}]},
           {"path":"README.md","status":"added","added":4,"removed":1,"cut":true},
           {"path":"gone.txt","old_path":"was/gone.txt","status":"renamed","added":0,"removed":0,
            "binary":true,"hunks":[{"old_start":1,"new_start":1,"lines":[" x"]}]}]}}
        """.trimIndent()

    // --- the card ---

    @Test
    fun `diff card reads its files hunks and counts`() {
        val card = card(review) as DiffCard
        assertEquals("Review", card.title)
        assertEquals("Hermes", card.source?.name)
        val diff = card.diff
        assertEquals(3, diff.files.size)
        assertEquals(14, diff.added)
        assertEquals(3, diff.removed)
        assertEquals(0, diff.moreFiles)
        assertNull(diff.keptId)
        assertTrue(diff.hasLines)
        assertEquals(3, diff.fileCount)
        assertEquals(6, diff.lineCount)
        assertEquals("Main.kt", diff.files[0].name)
        assertEquals("src/app", diff.files[0].folder)
        assertEquals(CardDiffStatus.Modified, diff.files[0].status)
        assertEquals(10, diff.files[0].added)
        assertEquals(2, diff.files[0].removed)
        assertEquals(CardDiffStatus.Added, diff.files[1].status)
        assertTrue(diff.files[1].cut)
        assertTrue(diff.files[2].binary)
        // A binary file has no lines to show (`RichCardSchema.swift:727-728`).
        assertTrue(diff.files[2].hunks.isEmpty())
        assertEquals("was/gone.txt", diff.files[2].oldPath)
        // Its hunks stop short of all its changes.
        assertEquals(2, diff.files[0].hunks.size)
        assertEquals("fun main()", diff.files[0].hunks[0].context)
        assertNull(diff.files[0].hunks[1].context)
    }

    @Test
    fun `a diff card draws in a board`() {
        val board = Cards.boardFor(tool("""{"ok":true,"cards":[$review]}"""))
        assertNotNull(board)
        assertTrue(board!!.cards.single() is DiffCard)
    }

    // --- numbering and changed words ---

    @Test
    fun `hunk lines are numbered from its starts`() {
        val hunk = (card(review) as DiffCard).diff.files[0].hunks[0]
        val lines = hunk.lines
        assertEquals(CardDiffKind.Context, lines[0].kind)
        assertEquals(3, lines[0].old)
        assertEquals(3, lines[0].new)
        assertEquals(CardDiffKind.Removed, lines[1].kind)
        assertEquals(4, lines[1].old)
        assertNull(lines[1].new)
        assertEquals(CardDiffKind.Added, lines[2].kind)
        assertNull(lines[2].old)
        assertEquals(4, lines[2].new)
        assertEquals(5, lines[3].new)
        // "@@ -oldStart,olds +newStart,news @@ context".
        assertEquals("@@ -3,2 +3,3 @@ fun main()", hunk.header)
        assertEquals(5, hunk.oldEnd)
        // The lines between its hunks that didn't change.
        assertEquals(7, (card(review) as DiffCard).diff.files[0].unchangedAfter(0))
        assertNull((card(review) as DiffCard).diff.files[0].unchangedAfter(1))
    }

    @Test
    fun `a changed line picks out the words it changed`() {
        val hunk = (card(review) as DiffCard).diff.files[0].hunks[0]
        // "old" in "old value" and "new" in "new value".
        assertEquals(0..2, hunk.lines[1].changed)
        assertEquals(0..2, hunk.lines[2].changed)
        // Its pair's text has nothing in common with it: no words picked.
        assertNull(hunk.lines[3].changed)
    }

    @Test
    fun `changed parts past a common start and end`() {
        assertEquals(null to null, CardDiffLine.changedParts("abc def", "abc def"))
        assertEquals(null to null, CardDiffLine.changedParts("hello", "world"))
        // Leading spaces alone in common don't make two lines alike.
        assertEquals(null to null, CardDiffLine.changedParts("  x", "  y"))
        val (before, after) = CardDiffLine.changedParts("abc", "abc123")
        assertNull(before)
        assertEquals(3..5, after)
        // A line that only reached past its end changes nothing.
        val (shorter, longer) = CardDiffLine.changedParts("abcdef", "abc")
        assertEquals(3..5, shorter)
        assertNull(longer)
    }

    @Test
    fun `a run of removed lines pairs with the added ones`() {
        val lines = CardDiffLine.numbered(
            listOf("-a", "-b", "+a2", "+b2", "+c"),
            oldStart = 10,
            newStart = 20,
        )
        assertEquals(listOf(null, null, 20, 21, 22), lines.map { it.new })
        assertEquals(listOf(10, 11, null, null, null), lines.map { it.old })
        // "a" is a prefix of "a2", so only the added side changed.
        assertNull(lines[0].changed)
        assertEquals(1..1, lines[2].changed)
        assertNull(lines[1].changed)
        assertEquals(1..1, lines[3].changed)
        assertNull(lines[4].changed)
        // A removed run with no added ones after it changes no words.
        val unpaired = CardDiffLine.numbered(listOf("-a", "-b", " c"), oldStart = 1, newStart = 1)
        assertTrue(unpaired.all { it.changed == null })
    }

    // --- the patch ---

    @Test
    fun `a file as a patch for copy`() {
        val diff = (card(review) as DiffCard).diff
        assertEquals(
            """
            --- a/src/app/Main.kt
            +++ b/src/app/Main.kt
            @@ -3,2 +3,3 @@ fun main()
             keep
            -old value
            +new value
            +extra
            @@ -12,2 +13,1 @@
             next
            -gone
            """.trimIndent(),
            diff.files[0].patch,
        )
        // A new file starts from nothing; a deleted one ends at nothing.
        assertTrue(diff.files[1].patch.startsWith("--- /dev/null\n+++ b/README.md"))
        val deleted = card(
            """{"type":"diff","diff":{"added":0,"removed":2,"files":[
             {"path":"old.txt","status":"deleted","added":0,"removed":2}]}}""",
        ) as DiffCard
        assertEquals("--- a/old.txt\n+++ /dev/null", deleted.diff.files.single().patch)
    }

    // --- the schema's rules (`RichCardSchema.swift:705-740`) ---

    @Test
    fun `an id names a whole diff on the host only in its own form`() {
        assertTrue(isDiffId("cd-0123456789abcdef"))
        assertFalse(isDiffId("cd-0123456789ABCDEF"))
        assertFalse(isDiffId("0123456789abcdef"))
        assertFalse(isDiffId("cd-0123"))
        val kept = card(
            """{"type":"diff","diff":{"added":1,"removed":1,"id":"cd-0123456789abcdef",
             "more_files":3,"files":[{"path":"a.txt","status":"modified","added":1,"removed":1}]}}""",
        ) as DiffCard
        assertEquals("cd-0123456789abcdef", kept.diff.keptId)
        assertEquals(3, kept.diff.moreFiles)
        assertEquals(4, kept.diff.fileCount)
        // No lines of its own, but the whole diff on the host opens.
        assertFalse(kept.diff.hasLines)
        assertTrue(kept.diff.opensWhole)
        val stray = card(
            """{"type":"diff","diff":{"added":1,"removed":1,"id":"d-1",
             "files":[{"path":"a.txt","status":"modified","added":1,"removed":1}]}}""",
        ) as DiffCard
        assertNull(stray.diff.keptId)
        assertFalse(stray.diff.opensWhole)
    }

    @Test
    fun `a diff needs files with a path and a status`() {
        assertNull(Cards.boardFor(tool("""{"ok":true,"cards":[{"type":"diff","diff":{"added":1,"removed":0}}]}""")))
        assertNull(Cards.boardFor(tool("""{"ok":true,"cards":[{"type":"diff","diff":{"added":1,"removed":0,"files":[]}}]}""")))
        // A file with no path, or a status not in the schema's enum, is dropped.
        assertNull(
            Cards.boardFor(
                tool(
                    """{"ok":true,"cards":[{"type":"diff","diff":{"added":1,"removed":0,"files":[
                     {"status":"modified","added":1,"removed":0}]}}]}""",
                ),
            ),
        )
        assertNull(
            Cards.boardFor(
                tool(
                    """{"ok":true,"cards":[{"type":"diff","diff":{"added":1,"removed":0,"files":[
                     {"path":"a.txt","status":"copied","added":1,"removed":0}]}}]}""",
                ),
            ),
        )
        // Its counts are the schema's own, and are required.
        assertNull(
            Cards.boardFor(
                tool(
                    """{"ok":true,"cards":[{"type":"diff","diff":{"added":1,"files":[
                     {"path":"a.txt","status":"modified","added":1,"removed":0}]}}]}""",
                ),
            ),
        )
        // A status matches without regard to case and comes out as the schema writes it.
        val upper = card(
            """{"type":"diff","diff":{"added":1,"removed":0,"files":[
             {"path":"a.txt","status":"ADDED","added":1,"removed":0}]}}""",
        ) as DiffCard
        assertEquals(CardDiffStatus.Added, upper.diff.files.single().status)
        // A file left out doesn't use up the schema's list, nor a place.
        val skipped = card(
            """{"type":"diff","diff":{"added":1,"removed":0,"files":[
             {"path":"","status":"modified","added":1,"removed":0},
             {"path":"a.txt","status":"modified","added":1,"removed":0}]}}""",
        ) as DiffCard
        assertEquals(0, skipped.diff.files.single().id)
    }

    @Test
    fun `a hunk keeps the lines a patch can hold`() {
        val kept = card(
            """{"type":"diff","diff":{"added":2,"removed":1,"files":[
             {"path":"a.txt","status":"modified","added":2,"removed":1,"hunks":[
               {"old_start":1,"new_start":1,"lines":["no sign","-gone","+one"," two"]},
               {"old_start":9,"new_start":9,"lines":["nothing"]},
               {"lines":[" one"]}]}]}}""",
        ) as DiffCard
        val file = kept.diff.files.single()
        // The hunk with no line a patch can hold goes; the one with no starts does too.
        assertEquals(1, file.hunks.size)
        assertEquals(listOf("-gone", "+one", " two"), file.hunks.single().lines.map { it.patchLine })
    }

    @Test
    fun `a diff line keeps its spaces`() {
        val kept = card(
            """{"type":"diff","diff":{"added":1,"removed":0,"files":[
             {"path":"a.txt","status":"modified","added":1,"removed":0,"hunks":[
               {"old_start":1,"new_start":1,"lines":["   indented\tline"]}]}]}}""",
        ) as DiffCard
        // Never trimmed (the first space is the patch's context marker); a tab
        // is a control character, so it reads as a space.
        assertEquals("  indented line", kept.diff.files.single().hunks.single().lines.single().text)
    }

    @Test
    fun `a diff card never crashes on a card that isn't one`() {
        assertNull(Cards.cards(Json.parseToJsonElement("""[{"type":"diff","diff":"nope"}]""")).firstOrNull())
        assertNull(Cards.cards(Json.parseToJsonElement("""[{"type":"diff"}]""")).firstOrNull())
        assertNull(Cards.cards(Json.parseToJsonElement("""[{"type":"diff","diff":{}}]""")).firstOrNull())
    }
}
