package app.conduit.android.voice

import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HermesLiveTranscriptionTest {
    private class FakeSocket : SpeechSocket {
        val texts = mutableListOf<String>()
        val binary = mutableListOf<ByteArray>()
        var closed = false
        var accepts = true
        override fun send(text: String): Boolean { texts += text; return accepts }
        override fun send(bytes: ByteArray): Boolean { binary += bytes; return accepts }
        override fun close() { closed = true }
    }

    private fun live(socket: FakeSocket, partials: MutableList<String> = mutableListOf(), unavailable: () -> Unit = {}, timeout: Long = 2_000) =
        HermesLiveTranscription(socket, 16000, timeout, { partials += it }, unavailable)

    @Test fun announcesTheRateThenFramesThenEndOfStream() = runBlocking {
        val socket = FakeSocket()
        val t = live(socket)
        t.push(byteArrayOf(1, 2))
        t.push(byteArrayOf())
        val result = async { t.finish() }
        while (socket.texts.size < 2) kotlinx.coroutines.delay(5)
        t.onText("""{"type":"final","transcript":"  hello world "}""")
        assertEquals("hello world", result.await())
        assertEquals(listOf("""{"sample_rate":16000}""", """{"eos":true}"""), socket.texts)
        assertEquals(1, socket.binary.size)
        assertTrue(socket.closed)
    }

    @Test fun partialsAreReportedTrimmedAndBlankOnesSkipped() {
        val partials = mutableListOf<String>()
        val t = live(FakeSocket(), partials)
        t.onText("""{"type":"partial","text":" hel "}""")
        t.onText("""{"type":"partial","text":"  "}""")
        t.onText("garbage")
        assertEquals(listOf("hel"), partials)
    }

    @Test fun anEmptyFinalSendsTheRecordingToTheUpload() = runBlocking {
        val t = live(FakeSocket())
        t.onText("""{"type":"final","transcript":"  "}""")
        assertNull(t.finish())
    }

    @Test fun anErrorBeforeAnyPartialMarksLiveUnavailable() = runBlocking {
        var unavailable = 0
        val t = live(FakeSocket(), unavailable = { unavailable++ })
        t.onText("""{"type":"error","detail":"stt.streaming off"}""")
        assertNull(t.finish())
        assertEquals(1, unavailable)
    }

    @Test fun anErrorAfterAPartialOnlyFallsBackThisTime() = runBlocking {
        var unavailable = 0
        val t = live(FakeSocket(), unavailable = { unavailable++ })
        t.onText("""{"type":"partial","text":"hi"}""")
        t.onText("""{"type":"error"}""")
        assertNull(t.finish())
        assertEquals(0, unavailable)
    }

    @Test fun aTransportFailureFallsBackWithoutMarkingUnavailable() = runBlocking {
        var unavailable = 0
        val t = live(FakeSocket(), unavailable = { unavailable++ })
        t.onTransportFailure()
        assertNull(t.finish())
        assertEquals(0, unavailable)
    }

    @Test fun noAnswerWithinTheTimeoutFallsBack() = runBlocking {
        val socket = FakeSocket()
        val t = live(socket, timeout = 50)
        assertNull(t.finish())
        assertTrue(socket.closed)
    }

    @Test fun aSendThatFailsEndsTheSession() = runBlocking {
        val socket = FakeSocket()
        val t = live(socket)
        socket.accepts = false
        t.push(byteArrayOf(1))
        assertNull(t.finish())
    }

    @Test fun lateFramesAfterTheEndAreNotSent() = runBlocking {
        val socket = FakeSocket()
        val t = live(socket, timeout = 50)
        assertNull(t.finish())
        t.push(byteArrayOf(5))
        assertEquals(0, socket.binary.size)
        assertTrue(socket.texts.contains("""{"eos":true}"""))
        // A second finish waits for nothing.
        assertNull(t.finish())
    }
}
