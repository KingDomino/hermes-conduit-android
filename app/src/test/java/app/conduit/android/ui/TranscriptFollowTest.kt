package app.conduit.android.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The transcript's following/browsing rule, ported from iOS
 * `TranscriptScroller` (Conduit/Services/TranscriptScroller.swift:133-160,
 * 442-535, 560-607). It decides when the chat keeps its newest row in view
 * and when the reader's own place is left alone.
 */
class TranscriptFollowTest {

    // --- opening a chat (TranscriptScroller.swift:654-709) ---

    @Test
    fun `a chat opens following its newest row`() {
        val opened = TranscriptFollow()
        assertTrue(opened.followsNewest)
        assertTrue(opened.pinToNewest())
    }

    @Test
    fun `the first layout finding the transcript at its top doesn't leave following`() {
        // The list is scrolled at the top for a moment while it loads, which
        // is nowhere near the end: that is not the reader leaving
        // (TranscriptScroller.swift:145-148). This is the open-at-the-top
        // bug: seeding following from the first layout's near-bottom read.
        val opened = TranscriptFollow().restedAtEnd(atEnd = false)
        assertTrue(opened.followsNewest)
        assertTrue(opened.pinToNewest())
    }

    // --- the reader's own moves (:560-607) ---

    @Test
    fun `a finger on the transcript leaves following`() {
        val dragging = TranscriptFollow().dragBegan()
        assertFalse(dragging.followsNewest)
        assertFalse(dragging.pinToNewest())
    }

    @Test
    fun `letting go at the end follows again`() {
        val released = TranscriptFollow().dragBegan().dragEnded(atEnd = true)
        assertTrue(released.followsNewest)
        assertTrue(released.pinToNewest())
    }

    @Test
    fun `letting go above the end leaves the reader browsing`() {
        val released = TranscriptFollow().dragBegan().dragEnded(atEnd = false)
        assertFalse(released.followsNewest)
        assertFalse(released.pinToNewest())
    }

    @Test
    fun `letting go without having dragged is ignored`() {
        // The screen's drag watcher runs once at composition with no finger
        // down; that must not turn following off (:560, :577).
        assertTrue(TranscriptFollow().dragEnded(atEnd = false).followsNewest)
    }

    // --- momentum (:490-515) ---

    @Test
    fun `a fling carrying the list above the end leaves following`() {
        val flung = TranscriptFollow().flingingUp(atEnd = false)
        assertFalse(flung.followsNewest)
        assertFalse(flung.pinToNewest())
    }

    @Test
    fun `a fling that stops within the end keeps following`() {
        val flung = TranscriptFollow().flingingUp(atEnd = true)
        assertTrue(flung.followsNewest)
    }

    @Test
    fun `a finger down wins over momentum`() {
        val dragging = TranscriptFollow().dragBegan()
        assertFalse(dragging.flingingUp(atEnd = false).followsNewest)
    }

    // --- rows growing after loading (:442-478) ---

    @Test
    fun `rows growing while following pin to the very end again`() {
        // A picture or a web preview loads after the transcript did: another
        // layout pass, and following puts the newest row back at the end.
        val afterGrowth = TranscriptFollow().restedAtEnd(atEnd = false)
        assertTrue(afterGrowth.pinToNewest())
    }

    @Test
    fun `rows growing while browsing never pull the reader back`() {
        val browsing = TranscriptFollow().dragBegan().dragEnded(atEnd = false)
        val afterGrowth = browsing.restedAtEnd(atEnd = false)
        assertFalse(afterGrowth.followsNewest)
        assertFalse(afterGrowth.pinToNewest())
    }

    // --- coming back down (:503-509) ---

    @Test
    fun `the reader landing at the end follows again`() {
        val browsing = TranscriptFollow().dragBegan().dragEnded(atEnd = false)
        assertTrue(browsing.restedAtEnd(atEnd = true).followsNewest)
    }

    @Test
    fun `following is never dropped by a pass that finds the list above the end`() {
        // Only a finger or its momentum leaves following; a pass never does
        // (:145-148, :455-460).
        assertTrue(TranscriptFollow().restedAtEnd(atEnd = false).followsNewest)
    }
}
