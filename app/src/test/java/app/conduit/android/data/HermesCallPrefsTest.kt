package app.conduit.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HermesCallPrefsTest {

    private fun prefs() = HermesCallPrefs(MemoryCallPrefStore())

    @Test
    fun `a bot is its profile's address`() {
        assertEquals("hermes+default@hermesconduit.app", HermesCallPrefs.botKey("default"))
        assertEquals("hermes+default@hermesconduit.app", HermesCallPrefs.botKey(null))
        assertEquals("hermes+default@hermesconduit.app", HermesCallPrefs.botKey("  "))
        assertEquals("hermes+nova@hermesconduit.app", HermesCallPrefs.botKey("Nova"))
        assertEquals("hermes+ab@hermesconduit.app", HermesCallPrefs.botKey("a b/ü"))
        assertEquals("hermes@hermesconduit.app", HermesCallPrefs.botKey("///"))
        assertEquals(64, HermesCallPrefs.botKey("x".repeat(100)).substringAfter("+").substringBefore("@").length)
    }

    @Test
    fun `ringing is on and the speaker off until chosen`() {
        val p = prefs()
        assertTrue(p.ringsLikeCall)
        assertFalse(p.startsOnSpeaker)
        p.ringsLikeCall = false
        p.startsOnSpeaker = true
        assertFalse(p.ringsLikeCall)
        assertTrue(p.startsOnSpeaker)
        p.ringsLikeCall = true
        assertTrue(p.ringsLikeCall)
    }

    @Test
    fun `answer automatically is kept per bot and off until picked`() {
        val p = prefs()
        assertEquals(HermesAutoAnswer.Off, p.autoAnswer("nova"))
        p.setAutoAnswer("nova", HermesAutoAnswer.After5)
        p.setAutoAnswer(null, HermesAutoAnswer.After10)
        assertEquals(HermesAutoAnswer.After5, p.autoAnswer("NOVA"))
        assertEquals(HermesAutoAnswer.After10, p.autoAnswer("default"))
        assertEquals(5_000L, p.autoAnswer("nova").delayMillis)
        p.setAutoAnswer("nova", HermesAutoAnswer.Off)
        assertEquals(HermesAutoAnswer.Off, p.autoAnswer("nova"))
        assertNull(HermesAutoAnswer.Off.delayMillis)
        assertEquals(HermesAutoAnswer.Off, HermesAutoAnswer.of(7))
    }

    @Test
    fun `a bot's own ringtone wins over every bot's`() {
        val p = prefs()
        assertNull(p.ringtoneFor("nova"))
        p.ringtoneForAll = "content://media/internal/audio/media/1"
        assertEquals("content://media/internal/audio/media/1", p.ringtoneFor("nova"))
        p.setOwnRingtone("nova", "content://media/internal/audio/media/2?x=a=b")
        assertEquals("content://media/internal/audio/media/2?x=a=b", p.ringtoneFor("nova"))
        assertEquals("content://media/internal/audio/media/1", p.ringtoneFor("curie"))
        p.setOwnRingtone("nova", null)
        assertEquals("content://media/internal/audio/media/1", p.ringtoneFor("nova"))
        p.ringtoneForAll = null
        assertNull(p.ringtoneFor("nova"))
    }
}
