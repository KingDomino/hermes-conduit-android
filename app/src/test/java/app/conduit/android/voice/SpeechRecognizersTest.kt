package app.conduit.android.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechRecognizersTest {
    @Test fun theNextRecognizerIsTriedOnlyBeforeAnyWords() {
        assertTrue(SpeechRecognizers.canTryNext(makerIndex = 0, makerCount = 3, heardWords = false))
        // The chain is done (or there was only one).
        assertFalse(SpeechRecognizers.canTryNext(makerIndex = 2, makerCount = 3, heardWords = false))
        assertFalse(SpeechRecognizers.canTryNext(makerIndex = 0, makerCount = 1, heardWords = false))
        // Words already came: the error is the person's, not the recognizer's.
        assertFalse(SpeechRecognizers.canTryNext(makerIndex = 0, makerCount = 3, heardWords = true))
    }
}
