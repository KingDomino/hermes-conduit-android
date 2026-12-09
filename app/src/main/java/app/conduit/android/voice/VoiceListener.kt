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
import android.util.Log
import app.conduit.android.data.VoiceBackend
import app.conduit.android.data.tr
import java.util.Locale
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

    /** Called with the words so far while Hermes' live transcription hears them (Hermes engine, `stt.streaming`). */
    var onPartial: ((String) -> Unit)? = null

    /** True while a push-to-talk window is open: only [finishManual] or [cancel] ends it. */
    var isManual = false
        private set

    private var recognizer: SpeechRecognizer? = null
    private var recorder: PcmRecorder? = null
    private var job: Job? = null
    private var done: ((Result) -> Unit)? = null
    private var generation = 0L
    private var liveFeed: LiveFeed? = null

    /**
     * [manual] is push to talk: no pause ends the turn, the caller's
     * [finishManual] does, when the button is let go.
     */
    fun listen(engine: DictationEngine, words: List<String>, manual: Boolean = false, onResult: (Result) -> Unit) {
        cancel()
        isListening = true
        isManual = manual
        done = onResult
        val gen = ++generation
        // Hermes when this phone's recognizer was found not to work here.
        val chosen = DictationFallback.engine(engine, backend() != null, SpeechRecognizers.androidUnusable())
        if (chosen == DictationEngine.Hermes) listenHermes(gen, manual) else listenAndroid(gen, words, manual)
    }

    /** Ends a push-to-talk window and transcribes what was said. */
    fun finishManual() {
        if (!isManual || !isListening) return
        turnReleased = true
        val hermes = backend()
        if (recorder != null && hermes != null) endHermes(generation, hermes)
        else recognizer?.stopListening()
    }

    fun cancel() {
        generation++
        job?.cancel(); job = null
        recognizer?.let { it.setRecognitionListener(null); runCatching { it.cancel() }; it.destroy() }
        recognizer = null
        recorder?.cancel(); recorder = null
        liveFeed?.cancel(); liveFeed = null
        handler.removeCallbacksAndMessages(null)
        isListening = false
        isManual = false
        turnReleased = false
        done = null
    }

    private fun finish(gen: Long, result: Result) {
        if (gen != generation) return
        val callback = done
        cancel()
        callback?.invoke(result)
    }

    // --- this phone's recognizer ---

    private var makers: List<RecognizerMaker> = emptyList()
    private var makerIndex = 0

    /** A result came this turn: an error now is the person's, not the recognizer's. */
    private var heardWords = false

    /** A recognizer wanted its own microphone permission: said if nothing can take the turn. */
    private var permissionFailed = false

    /** A push-to-talk window that was let go before its turn ended: recording now would never end. */
    private var turnReleased = false

    /**
     * This phone's recognizers, best first, as dictation tries them: each one's
     * words end the turn, and one that errors before any words gives way to
     * the next. When none is left, Hermes takes the turn.
     */
    private fun listenAndroid(gen: Long, words: List<String>, manual: Boolean) {
        heardWords = false
        permissionFailed = false
        makers = if (SpeechRecognizer.isRecognitionAvailable(appContext)) SpeechRecognizers.makers(appContext) else emptyList()
        makerIndex = 0
        val first = makers.firstOrNull()
        if (first == null) {
            noRecognizerLeft(gen)
            return
        }
        startMaker(gen, first, words, manual)
    }

    private fun startMaker(gen: Long, maker: RecognizerMaker, words: List<String>, manual: Boolean) {
        val r = runCatching { maker.make() }.getOrNull()
        if (r == null) {
            if (!tryNextMaker(gen, words, manual, -1)) noRecognizerLeft(gen)
            return
        }
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) { onLevel?.invoke(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)) }
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
            override fun onPartialResults(partialResults: Bundle?) {
                if (!partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).isNullOrEmpty()) heardWords = true
            }
            override fun onResults(results: Bundle?) {
                heardWords = true
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                finish(gen, if (text.isEmpty()) Result.Silence else Result.Words(text))
            }
            override fun onError(error: Int) {
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> finish(gen, Result.Silence)
                    SpeechRecognizer.ERROR_AUDIO, SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                        finish(gen, Result.Failed(tr("The microphone is not available right now.")))
                    else -> {
                        // A service that wants its own microphone permission is not the end
                        // here: the next may work, and Hermes needs only the app's.
                        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) permissionFailed = true
                        if (!tryNextMaker(gen, words, manual, error)) noRecognizerLeft(gen)
                    }
                }
            }
        })
        runCatching { r.startListening(intent(words, manual)) }
            .onFailure { if (!tryNextMaker(gen, words, manual, -1)) noRecognizerLeft(gen) }
    }

    /** The current recognizer failed before any words: move to this phone's next one. */
    private fun tryNextMaker(gen: Long, words: List<String>, manual: Boolean, error: Int): Boolean {
        if (gen != generation) return true
        Log.w("ConduitDictation", "${makers.getOrNull(makerIndex)?.name} failed with error $error")
        if (!SpeechRecognizers.canTryNext(makerIndex, makers.size, heardWords)) return false
        makerIndex++
        recognizer?.let { it.setRecognitionListener(null); runCatching { it.cancel() }; it.destroy() }
        recognizer = null
        startMaker(gen, makers[makerIndex], words, manual)
        return true
    }

    /**
     * Every recognizer failed before any words: this turn is recorded for
     * Hermes when it is connected, and later turns go there directly. Only
     * when Hermes cannot take it either is the person told (as before).
     */
    private fun noRecognizerLeft(gen: Long) {
        if (gen != generation) return
        SpeechRecognizers.rememberAndroidUnusable()
        if (backend() == null) {
            finish(
                gen,
                Result.Failed(
                    if (permissionFailed) tr("Dictation needs microphone and speech recognition access. You can allow them in Settings.")
                    else tr("Dictation isn't available right now."),
                ),
            )
            return
        }
        Log.w("ConduitDictation", "no recognizer worked: Hermes takes the turn")
        recognizer?.let { it.setRecognitionListener(null); runCatching { it.cancel() }; it.destroy() }
        recognizer = null
        // A hold that was let go ends here: nothing recorded, as its tap produced nothing.
        if (isManual && turnReleased) {
            finish(gen, Result.Silence)
            return
        }
        listenHermes(gen, isManual)
    }

    private fun intent(words: List<String>, manual: Boolean): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            // The phone's language: a recognizer can only answer in languages it has.
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, if (manual) 60_000L else 1_500L)
            if (Build.VERSION.SDK_INT >= 33 && words.isNotEmpty()) {
                putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(words))
            }
        }

    // --- Hermes' speech to text ---

    /**
     * The recording's slices on their way to Hermes' live transcription
     * socket. The socket opens while the person is already speaking, so
     * slices are held until it is up and then sent in order.
     */
    private inner class LiveFeed(private val gen: Long, hermes: VoiceBackend) {
        private val held = mutableListOf<ByteArray>()
        private var live: HermesLiveTranscription? = null
        private var cancelled = false
        private val opening: Job = scope.launch {
            val opened = try {
                hermes.openLiveTranscription(PcmRecorder.SAMPLE_RATE) { partial ->
                    handler.post { if (gen == generation) onPartial?.invoke(partial) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            synchronized(this@LiveFeed) {
                if (cancelled) { opened?.cancel(); return@launch }
                live = opened
                held.forEach { opened?.push(it) }
                held.clear()
            }
        }

        fun push(chunk: ByteArray) = synchronized(this) {
            val l = live
            if (l != null) l.push(chunk) else if (!cancelled && opening.isActive) held += chunk
        }

        /** The final live transcript, or null (no live socket, or the upload must be used). */
        suspend fun finish(): String? {
            opening.join()
            return synchronized(this) { live }?.finish()
        }

        fun cancel() {
            synchronized(this) { cancelled = true; held.clear(); live?.cancel(); live = null }
            opening.cancel()
        }
    }

    private fun listenHermes(gen: Long, manual: Boolean) {
        val hermes = backend()
        if (hermes == null) {
            finish(gen, Result.Failed(tr("Connect to Hermes before dictating with Hermes.")))
            return
        }
        val detector = SpeechDetector()
        var last = System.currentTimeMillis()
        val feed = LiveFeed(gen, hermes)
        liveFeed = feed
        val rec = PcmRecorder(
            onLevel = { level ->
                handler.post {
                    if (gen != generation) return@post
                    onLevel?.invoke(level)
                    val now = System.currentTimeMillis()
                    val millis = (now - last).coerceAtLeast(1)
                    last = now
                    if (manual) return@post
                    when (detector.feed(level, millis)) {
                        SpeechDetector.Event.SpeechEnded -> endHermes(gen, hermes)
                        SpeechDetector.Event.NoSpeech -> finish(gen, Result.Silence)
                        else -> Unit
                    }
                }
            },
            onChunk = { chunk -> feed.push(chunk) },
        )
        recorder = rec
        if (!rec.start(onLimit = { handler.post { endHermes(gen, hermes) } })) {
            finish(gen, Result.Failed(tr("The microphone is not available right now.")))
        }
    }

    private fun endHermes(gen: Long, hermes: VoiceBackend) {
        if (gen != generation) return
        val audio = recorder?.stop() ?: return
        recorder = null
        val feed = liveFeed
        liveFeed = null
        onTranscribing?.invoke()
        val dataUrl = HermesSpeech.wavDataUrl(audio, PcmRecorder.SAMPLE_RATE)
        job = scope.launch {
            try {
                // Words heard live come first; an error, an empty result or no answer
                // sends the whole recording to the upload, as iOS does.
                val live = withContext(Dispatchers.Default) { feed?.finish() }
                val text = live ?: withContext(Dispatchers.Default) { hermes.transcribe(dataUrl) }
                finish(gen, if (text.isEmpty()) Result.Silence else Result.Words(text))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                finish(gen, Result.Failed(e.message ?: tr("Hermes didn't send back what you said. Try again.")))
            }
        }
    }
}
