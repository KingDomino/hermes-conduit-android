package app.conduit.android.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import app.conduit.android.data.VoiceBackend
import app.conduit.android.data.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Listens for one spoken turn: from the first words until the person pauses.
 * Used by the voice conversation and the wake phrase. Two engines, as in iOS'
 * `DictationEngine`: this phone's recognizer (words in one piece at the
 * pause) or Hermes (the clip is recorded, cut at the pause by a
 * [SpeechDetector], and sent to `/api/audio/transcribe`).
 * Main thread only. **Not built or run:** see the PR.
 */
class VoiceListener(context: Context, private val backend: () -> VoiceBackend?) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    sealed class Result {
        /** The words of one turn. */
        data class Words(val text: String) : Result()
        /** Nothing was said in time. */
        data object Silence : Result()
        data class Failed(val message: String) : Result()
    }

    /** True from [listen] until its result or [cancel]. */
    var isListening = false
        private set

    /** Called with the microphone level 0…1 while listening. */
    var onLevel: ((Float) -> Unit)? = null

    /** Called when transcription of a recorded clip starts (Hermes engine). */
    var onTranscribing: (() -> Unit)? = null

    private var recognizer: SpeechRecognizer? = null
    private var recorder: PcmRecorder? = null
    private var job: Job? = null
    private var done: ((Result) -> Unit)? = null
    private var generation = 0L

    fun listen(engine: DictationEngine, words: List<String>, onResult: (Result) -> Unit) {
        cancel()
        isListening = true
        done = onResult
        val gen = ++generation
        if (engine == DictationEngine.Hermes) listenHermes(gen) else listenAndroid(gen, words)
    }

    fun cancel() {
        generation++
        job?.cancel(); job = null
        recognizer?.let { it.setRecognitionListener(null); runCatching { it.cancel() }; it.destroy() }
        recognizer = null
        recorder?.cancel(); recorder = null
        handler.removeCallbacksAndMessages(null)
        isListening = false
        done = null
    }

    private fun finish(gen: Long, result: Result) {
        if (gen != generation) return
        val callback = done
        cancel()
        callback?.invoke(result)
    }

    // --- this phone's recognizer ---

    private fun listenAndroid(gen: Long, words: List<String>) {
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            finish(gen, Result.Failed(tr("Dictation isn't available right now.")))
            return
        }
        val r = if (Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
        } else {
            SpeechRecognizer.createSpeechRecognizer(appContext)
        }
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) { onLevel?.invoke(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)) }
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                finish(gen, if (text.isEmpty()) Result.Silence else Result.Words(text))
            }
            override fun onError(error: Int) {
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> finish(gen, Result.Silence)
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                        finish(gen, Result.Failed(tr("Dictation needs microphone and speech recognition access. You can allow them in Settings.")))
                    SpeechRecognizer.ERROR_AUDIO, SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                        finish(gen, Result.Failed(tr("The microphone is not available right now.")))
                    else -> finish(gen, Result.Failed(tr("Dictation isn't available right now.")))
                }
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_500L)
            if (Build.VERSION.SDK_INT >= 33 && words.isNotEmpty()) {
                putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(words))
            }
        }
        r.startListening(intent)
    }

    // --- Hermes' speech to text ---

    private fun listenHermes(gen: Long) {
        val hermes = backend()
        if (hermes == null) {
            finish(gen, Result.Failed(tr("Connect to Hermes before dictating with Hermes.")))
            return
        }
        val detector = SpeechDetector()
        var last = System.currentTimeMillis()
        val rec = PcmRecorder(onLevel = { level ->
            handler.post {
                if (gen != generation) return@post
                onLevel?.invoke(level)
                val now = System.currentTimeMillis()
                val millis = (now - last).coerceAtLeast(1)
                last = now
                when (detector.feed(level, millis)) {
                    SpeechDetector.Event.SpeechEnded -> endHermes(gen, hermes)
                    SpeechDetector.Event.NoSpeech -> finish(gen, Result.Silence)
                    else -> Unit
                }
            }
        })
        recorder = rec
        if (!rec.start(onLimit = { handler.post { endHermes(gen, hermes) } })) {
            finish(gen, Result.Failed(tr("The microphone is not available right now.")))
        }
    }

    private fun endHermes(gen: Long, hermes: VoiceBackend) {
        if (gen != generation) return
        val audio = recorder?.stop() ?: return
        recorder = null
        onTranscribing?.invoke()
        val dataUrl = HermesSpeech.wavDataUrl(audio, PcmRecorder.SAMPLE_RATE)
        job = scope.launch {
            try {
                val text = withContext(Dispatchers.Default) { hermes.transcribe(dataUrl) }
                finish(gen, if (text.isEmpty()) Result.Silence else Result.Words(text))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                finish(gen, Result.Failed(e.message ?: tr("Hermes didn't send back what you said. Try again.")))
            }
        }
    }
}
