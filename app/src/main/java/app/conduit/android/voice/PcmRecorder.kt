package app.conduit.android.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.ByteArrayOutputStream

/**
 * Records the microphone as 16 kHz mono 16-bit PCM, the format iOS records
 * for Hermes (`DictationRecognizers.swift`, "16 kHz mono PCM16"), until
 * [stop]. The caller holds RECORD_AUDIO. A thread reads into memory; the
 * clip is capped at [MAXIMUM_SECONDS] (iOS `VoiceMessageRecorder.maximumDuration`).
 * **Not built or run:** written without an Android SDK.
 */
class PcmRecorder(
    private val onLevel: (Float) -> Unit = {},
    /** Each slice as it is read (for Hermes' live transcription socket). */
    private val onChunk: (ByteArray) -> Unit = {},
) {
    private var record: AudioRecord? = null
    private var thread: Thread? = null
    private val out = ByteArrayOutputStream()
    @Volatile private var running = false

    /** Opens the microphone and starts reading; false when it can't be opened. */
    @SuppressLint("MissingPermission")
    fun start(onLimit: () -> Unit = {}): Boolean {
        val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minimum <= 0) return false
        val r = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minimum, SAMPLE_RATE / 2),
            )
        } catch (e: Exception) {
            return false
        }
        if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); return false }
        record = r
        running = true
        try {
            r.startRecording()
        } catch (e: Exception) {
            running = false
            r.release(); record = null
            return false
        }
        thread = Thread({
            val buffer = ByteArray(SAMPLE_RATE / 5)
            val limit = SAMPLE_RATE * 2 * MAXIMUM_SECONDS
            while (running) {
                val n = r.read(buffer, 0, buffer.size)
                if (n <= 0) break
                synchronized(out) { out.write(buffer, 0, n) }
                onLevel(level(buffer, n))
                onChunk(buffer.copyOf(n))
                if (synchronized(out) { out.size() } >= limit) { running = false; onLimit(); break }
            }
        }, "conduit-pcm-recorder").also { it.start() }
        return true
    }

    /** Ends the recording and returns everything captured. */
    fun stop(): ByteArray {
        running = false
        thread?.join(500)
        thread = null
        record?.let { runCatching { it.stop() }; it.release() }
        record = null
        return synchronized(out) { out.toByteArray() }
    }

    /** Drops the recording. */
    fun cancel() {
        stop()
    }

    private fun level(buffer: ByteArray, n: Int): Float {
        var peak = 0
        var i = 0
        while (i + 1 < n) {
            val s = (buffer[i].toInt() and 0xFF) or (buffer[i + 1].toInt() shl 8)
            peak = maxOf(peak, Math.abs(s.toShort().toInt()))
            i += 2
        }
        return peak / 32768f
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        /** As iOS' `VoiceMessageRecorder.maximumDuration`: 15 minutes. */
        const val MAXIMUM_SECONDS = 15 * 60
    }
}
