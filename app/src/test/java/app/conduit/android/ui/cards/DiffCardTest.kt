package app.conduit.android.ui.cards

import app.conduit.android.proto.CardDiffFile
import app.conduit.android.proto.CardDiffHunk
import app.conduit.android.proto.CardDiffKind
import app.conduit.android.proto.CardDiffLine
import app.conduit.android.proto.CardDiffStatus
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Plan 2 Task 2.6 slice C: the diff card's rows and bar (iOS
 * `RichDiffCardViews.swift:258-303, 131-152`).
 */
class DiffCardTest {

    private fun line(kind: CardDiffKind, old: Int?, new: Int?, text: String = "x") =
        CardDiffLine(kind = kind, text = text, old = old, new = new, changed = null)

    private fun file(hunks: List<CardDiffHunk>) = CardDiffFile(
        id = 0,
        path = "a.txt",
        oldPath = null,
        status = CardDiffStatus.Modified,
        binary = false,
        added = 1,
        removed = 1,
        cut = false,
        hunks = hunks,
    )

    // --- the bar (`RichDiffSummary.blocks`, RichDiffCardViews.swift:131-152) ---

    @Test
    fun `the bar gives five blocks in the share added then removed`() {
        assertEquals(0 to 0, diffBlocks(0, 0))
        assertEquals(5 to 0, diffBlocks(9, 0))
        assertEquals(0 to 5, diffBlocks(0, 9))
        assertEquals(4 to 1, diffBlocks(4, 1))
        assertEquals(3 to 2, diffBlocks(3, 2))
        // A small change doesn't fill the bar.
        assertEquals(2 to 0, diffBlocks(2, 0))
        assertEquals(1 to 0, diffBlocks(1, 0))
        assertEquals(1 to 1, diffBlocks(1, 1))
        assertEquals(2 to 2, diffBlocks(2, 2))
    }

    // --- rows (`RichDiffRow.rows`, RichDiffCardViews.swift:283-295) ---

    @Test
    fun `rows hold a hunk bar its lines and the unchanged lines after it`() {
        val first = CardDiffHunk(
            oldStart = 1,
            newStart = 1,
            context = null,
            lines = listOf(
                line(CardDiffKind.Context, 1, 1, "one"),
                line(CardDiffKind.Removed, 2, null, "two"),
                line(CardDiffKind.Added, null, 2, "TWO"),
            ),
        )
        val second = CardDiffHunk(
            oldStart = 10,
            newStart = 10,
            context = null,
            lines = listOf(line(CardDiffKind.Context, 10, 10, "ten")),
        )
        val rows = diffRows(file(listOf(first, second)))
        assertEquals(7, rows.size)
        assertEquals(DiffRow.Hunk(first), rows[0])
        assertEquals(DiffRow.Line(first.lines[0]), rows[1])
        assertEquals(DiffRow.Line(first.lines[2]), rows[3])
        // The unchanged lines between the hunks: 10 - (1 + 2).
        assertEquals(DiffRow.Unchanged(7), rows[4])
        assertEquals(DiffRow.Hunk(second), rows[5])
        assertEquals(DiffRow.Line(second.lines[0]), rows[6])
    }

    @Test
    fun `a preview stops at its last line`() {
        val hunk = CardDiffHunk(
            oldStart = 1,
            newStart = 1,
            context = null,
            lines = listOf(
                line(CardDiffKind.Context, 1, 1, "one"),
                line(CardDiffKind.Context, 2, 2, "two"),
                line(CardDiffKind.Context, 3, 3, "three"),
            ),
        )
        val rows = diffRows(file(listOf(hunk)), limit = 2)
        assertEquals(3, rows.size)
        assertEquals(DiffRow.Hunk(hunk), rows[0])
        assertEquals(DiffRow.Line(hunk.lines[1]), rows[2])
    }

    // --- digits (`RichDiffRow.digits`, RichDiffCardViews.swift:299-302) ---

    @Test
    fun `line numbers line up on the largest one`() {
        val small = file(
            listOf(
                CardDiffHunk(
                    oldStart = 1,
                    newStart = 1,
                    context = null,
                    lines = listOf(line(CardDiffKind.Context, 1, 9)),
                ),
            ),
        )
        assertEquals(2, diffDigits(small))
        val wide = file(
            listOf(
                CardDiffHunk(
                    oldStart = 100,
                    newStart = 120,
                    context = null,
                    lines = listOf(line(CardDiffKind.Context, 100, 120)),
                ),
            ),
        )
        assertEquals(3, diffDigits(wide))
    }
}
