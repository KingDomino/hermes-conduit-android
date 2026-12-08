package app.conduit.android.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationModelsTest {
    @Test fun customWordsCollapseSpacesDropRepeatsAndCap() {
        assertEquals("Open AI", DictationCustomWords.canonicalized("Open  AI\n"))
        assertEquals(listOf("Acme", "Zed"), DictationCustomWords.canonicalized(listOf(" Acme ", "", "acme", "Zed")))
        assertEquals(60, DictationCustomWords.canonicalized("x".repeat(80)).length)
        val many = (1..150).map { "w$it" }
        assertEquals(100, DictationCustomWords.canonicalized(many).size)
    }

    @Test fun draftGoesAfterThePrefix() {
        assertEquals("hello", ComposerDictation.draft("", " hello "))
        assertEquals("hi there", ComposerDictation.draft("hi", "there"))
        assertEquals("hi there", ComposerDictation.draft("hi ", "there"))
        assertEquals("hi", ComposerDictation.draft("hi", "  "))
    }

    @Test fun tapAndSlotRules() {
        assertEquals(ComposerDictation.Tap.Start, ComposerDictation.tap(false, false, true))
        assertEquals(ComposerDictation.Tap.Stop, ComposerDictation.tap(true, false, true))
        assertEquals(ComposerDictation.Tap.CancelStart, ComposerDictation.tap(false, true, true))
        assertEquals(ComposerDictation.Tap.Nothing, ComposerDictation.tap(false, false, true, isTranscribing = true))
        assertEquals(ComposerDictation.SlotFace.Stop, ComposerDictation.slotFace(true, false, false, false))
        assertEquals(ComposerDictation.SlotFace.Transcribing, ComposerDictation.slotFace(false, false, false, false))
        assertEquals(ComposerDictation.SlotFace.Finishing, ComposerDictation.slotFace(false, false, false, true))
        assertEquals(ComposerDictation.Tap.CancelStart, ComposerDictation.slotTap(ComposerDictation.SlotFace.Finishing))
        assertTrue(ComposerDictation.holdsSendSlot(true, false))
        assertFalse(ComposerDictation.holdsSendSlot(false, false))
    }

    @Test fun transcriptGrowsThenKeepsFinishedUtterances() {
        val t = DictationTranscript()
        t.receive("hello", false)
        t.receive("hello there", true)
        assertEquals("hello there", t.text)
        t.receive("how are", false)
        t.receive("how are you", true)
        assertEquals("hello there how are you", t.text)
    }

    @Test fun transcriptRepeatOfWholeTextDoesNotDuplicate() {
        val t = DictationTranscript()
        t.receive("one two three", true)
        t.receive("four five", false)
        t.receive("one two three four five", true)
        assertEquals("one two three four five", t.text)
    }
}
