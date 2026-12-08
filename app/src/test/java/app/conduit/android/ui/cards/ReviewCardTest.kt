package app.conduit.android.ui.cards

import app.conduit.android.proto.CardReviewMarkKind
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Plan 2 Task 2.6 slice E: the review card's words and widths (iOS
 * `RichReviewMarkBadge.word`, `RichReviewHeader` and `RichReviewWidth`,
 * `RichReviewCardViews.swift:324-511`).
 */
class ReviewCardTest {

    // --- a mark's word (`RichReviewMarkBadge.word`, RichReviewCardViews.swift:403-409) ---

    @Test
    fun `a mark reads as its word`() {
        assertEquals("Approve", reviewMarkWord(CardReviewMarkKind.Approve))
        assertEquals("Change", reviewMarkWord(CardReviewMarkKind.Change))
        assertEquals("Skip", reviewMarkWord(CardReviewMarkKind.Skip))
    }

    // --- the header (`RichReviewHeader`, RichReviewCardViews.swift:324-352) ---

    @Test
    fun `a quick pick says pick one and a review names its round`() {
        assertEquals("Pick one", reviewHeaderText(quickPick = true, round = 2))
        assertEquals("Review · Round 1", reviewHeaderText(quickPick = false, round = 1))
        assertEquals("Review · Round 3", reviewHeaderText(quickPick = false, round = 3))
    }

    @Test
    fun `a workstream reads as for its ref`() {
        assertEquals("For W3", reviewForText("W3"))
    }

    // --- the widths a page draws at (`RichReviewWidth`, RichReviewCardViews.swift:482-511) ---

    @Test
    fun `each width lays its page out as the device it is for`() {
        assertEquals(390f, reviewWidthCss(ReviewWidth.Phone))
        assertEquals(820f, reviewWidthCss(ReviewWidth.Tablet))
        assertEquals(1280f, reviewWidthCss(ReviewWidth.Desktop))
        assertEquals("Phone", reviewWidthTitle(ReviewWidth.Phone))
        assertEquals("Tablet", reviewWidthTitle(ReviewWidth.Tablet))
        assertEquals("Desktop", reviewWidthTitle(ReviewWidth.Desktop))
    }

    // --- the review sheet's title (`RichReviewSheet`, RichReviewCardViews.swift:675) ---

    @Test
    fun `a review without a title is titled review`() {
        assertEquals("Recipe app home", reviewTitle("Recipe app home"))
        assertEquals("Review", reviewTitle(null))
        assertEquals("Review", reviewTitle(""))
    }

    // --- the settled lines (`RichReviewSettledLines`, RichReviewCardViews.swift:355-376) ---

    @Test
    fun `a settled decision reads as what was marked`() {
        assertEquals("Approved earlier", settledWord(approved = true))
        assertEquals("Skipped earlier", settledWord(approved = false))
        assertEquals("Icons: Outline", settledText("Icons", "Outline"))
        assertEquals("Icons", settledText("Icons", null))
    }
}
