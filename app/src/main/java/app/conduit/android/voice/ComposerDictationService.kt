package app.conduit.android.voice

import app.conduit.android.data.VoiceBackend
import app.conduit.android.data.tr
import app.conduit.android.data.trf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** A message for the person when dictation can't start or stops. */
class DictationException(message: String) : Exception(message)

/**
 * The composer's dictate button (iOS `ComposerDictationService`, issues #290,
 * #335). A speech recognizer turns what is said into text in the draft;
 * nothing is sent. Port notes:
 *
 * - iOS' engines are Apple, Apple's new model and Hermes' own speech to text.
 *   Android has one built in: [SpeechRecognizer], on the device when the phone
 *   has an on-device model (API 33+), otherwise the system's recognition
 *   service. The Hermes engine (upload of the recording to Hermes) is not
 *   ported yet, so `isTranscribing` never holds words back.
 * - Android's recognizer ends a session after a pause. iOS keeps listening
 *   through pauses, so each final result here is committed to a
 *   [DictationTranscript] and listening starts again until the person stops.
 *
 * Everything runs on the main thread, as [SpeechRecognizer] requires.
 * **Not built or run:** written without an Android SDK; see the PR.
 */
class ComposerDictationService(
    context: Context,
    /** Hermes' speech to text, for the Hermes engine; null when there is no sign-in. */
    private val backend: () -> VoiceBackend? = { null },
) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var hermesRecorder: PcmRecorder? = null
    private var hermesJob: Job? = null

    var isDictating by mutableStateOf(false)
        private set

    /** Permission or the recognizer is still coming up. */
    var isStarting by mutableStateOf(false)
        private set

    /** The microphone is open (listening, not yet stopped). */
    var isCapturing by mutableStateOf(false)
        private set

    /** Words are still on their way after the stop (always false on-device; kept for the Stop button's faces). */
    var isTranscribing by mutableStateOf(false)
        private set

    /** Stopped, and its usual settle has passed: Done may end it. */
    var settleCanEnd by mutableStateOf(false)
        private set

    /** The whole transcript of this dictation so far, each time it changes. */
    var onTranscript: ((String) -> Unit)? = null

    /** Called once the dictation is over, with whether it produced text, then cleared. */
    var onFinish: ((Boolean) -> Unit)? = null

    /** Called when the recognizer gave up mid-dictation, just before [onFinish]. */
    var onFailure: ((String) -> Unit)? = null

    private var recognizer: SpeechRecognizer? = null
    private var intent: Intent? = null
    private var transcript = DictationTranscript()
    private var generation = 0L
    private var startToken = 0L
    private var producedText = false
    private var stopped = false
    private var silentRestarts = 0

    val slotFace: ComposerDictation.SlotFace
        get() = ComposerDictation.slotFace(isCapturing, isStarting, isTranscribing, settleCanEnd)

    /**
     * Reserves a start, synchronously, so a [cancel] that lands before
     * [start] runs still stops it. Null while one is starting or capturing.
     * A dictation still settling its last words ends here.
     */
    fun reserveStart(): Long? {
        if (isStarting || isCapturing || isTranscribing) return null
        if (isDictating) finish()
        startToken++
        isStarting = true
        return startToken
    }

    /** Starts listening for the start [reserveStart] returned. Throws a [DictationException] for the person. */
    fun start(token: Long, words: List<String>, engine: DictationEngine = DictationEngine.Android) {
        if (startToken != token || isDictating) return
        try {
            // Hermes when this phone's recognizer was found not to work here.
            val chosen = DictationFallback.engine(engine, backend() != null, SpeechRecognizers.androidUnusable())
            if (chosen == DictationEngine.Hermes) {
                startHermes()
                return
            }
            makers = SpeechRecognizers.makers(appContext)
            if (makers.isEmpty()) {
                if (!takeOverWithHermes()) throw DictationException(tr("Dictation isn't available right now."))
                return
            }
            makerIndex = 0
            val made = makers[0].make()
            val gen = ++generation
            made.setRecognitionListener(Listener(gen))
            recognizer = made
            intent = recognizerIntent(words)
            transcript = DictationTranscript()
            producedText = false
            permissionFailed = false
            stopped = false
            silentRestarts = 0
            isCapturing = true
            isDictating = true
            made.startListening(intent)
            handler.postDelayed({ if (generation == gen && !stopped) stop() }, MAXIMUM_MILLIS)
        } catch (e: DictationException) {
            teardown()
            clearCallbacks()
            throw e
        } catch (e: Exception) {
            teardown()
            clearCallbacks()
            throw DictationException(tr("The microphone is not available right now."))
        } finally {
            if (startToken == token) isStarting = false
        }
    }

    /**
     * Hermes' own speech to text (iOS `HermesDictationRecognizer`): the
     * microphone is recorded as 16 kHz mono WAV, and on Stop the clip goes to
     * Hermes' `/api/audio/transcribe`. iOS can also show words as Hermes
     * streams them over `transcribe-stream`; this port has no socket yet, so
     * the words arrive once the clip is transcribed ("Transcribing" shows).
     */
    private fun startHermes() {
        if (backend() == null) throw DictationException(tr("Connect to Hermes before dictating with Hermes."))
        val recorder = PcmRecorder()
        if (!recorder.start(onLimit = { handler.post { stop() } })) {
            throw DictationException(tr("The microphone is not available right now."))
        }
        hermesRecorder = recorder
        val gen = ++generation
        transcript = DictationTranscript()
        producedText = false
        stopped = false
        isCapturing = true
        isDictating = true
        handler.postDelayed({ if (generation == gen && !stopped) stop() }, MAXIMUM_MILLIS)
    }

    /**
     * Hermes records the rest when this phone's recognizer cannot hear it, and
     * the next dictations start there. False when Hermes cannot take it (no
     * sign-in, or the microphone cannot be opened).
     */
    private fun takeOverWithHermes(): Boolean {
        SpeechRecognizers.rememberAndroidUnusable()
        return try {
            startHermes()
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun stopHermes(recorder: PcmRecorder) {
        stopped = true
        isCapturing = false
        hermesRecorder = null
        val gen = generation
        val audio = recorder.stop()
        val hermes = backend()
        // Under a third of a second is a mis-tap, not speech.
        if (hermes == null || audio.size < MINIMUM_CLIP_BYTES) {
            finish()
            return
        }
        isTranscribing = true
        val dataUrl = HermesSpeech.wavDataUrl(audio, PcmRecorder.SAMPLE_RATE)
        hermesJob = scope.launch {
            try {
                val text = withContext(Dispatchers.Default) { hermes.transcribe(dataUrl) }
                if (generation != gen) return@launch
                if (text.isNotEmpty()) {
                    transcript.receive(text, endsUtterance = true)
                    producedText = true
                    onTranscript?.invoke(transcript.text)
                }
                finish()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != gen) return@launch
                onFailure?.invoke(trf("Hermes couldn't transcribe that: %s", e.message ?: ""))
                finish()
            }
        }
    }

    private var makers: List<RecognizerMaker> = emptyList()
    private var makerIndex = 0
    /** A recognizer wanted its own microphone permission: said if nothing can take the dictation. */
    private var permissionFailed = false

    /**
     * A recognizer that errored before any words: switches to the phone's next
     * one and listens again. False when there is none left, or words already came.
     */
    private fun tryNextRecognizer(gen: Long, error: Int): Boolean {
        Log.w("ConduitDictation", "${makers.getOrNull(makerIndex)?.name} failed with error $error")
        if (!SpeechRecognizers.canTryNext(makerIndex, makers.size, producedText)) return false
        makerIndex++
        recognizer?.let { it.setRecognitionListener(null); runCatching { it.cancel() }; it.destroy() }
        recognizer = null
        return try {
            val next = makers[makerIndex].make()
            next.setRecognitionListener(Listener(gen))
            recognizer = next
            handler.post {
                if (generation == gen && !stopped) {
                    runCatching { next.startListening(intent) }
                        .onFailure { if (!tryNextRecognizer(gen, -1)) noRecognizerLeft(gen) }
                }
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Every recognizer failed before any words: the rest of this dictation is
     * recorded for Hermes instead, and the next ones start there. Only when
     * Hermes cannot take it either is the person told (as before).
     */
    private fun noRecognizerLeft(gen: Long) {
        if (gen != generation || !isDictating) return
        // Words already came: this is the end of the dictation, not the language's fault.
        if (producedText) {
            fail(gen, tr("Dictation isn't available right now."))
            return
        }
        Log.w("ConduitDictation", "no recognizer worked: Hermes takes the dictation")
        teardown()
        if (takeOverWithHermes()) return
        fail(
            gen,
            if (permissionFailed) tr("Dictation needs microphone and speech recognition access. You can allow them in Settings.")
            else tr("Dictation isn't available right now."),
        )
    }

    private fun recognizerIntent(words: List<String>): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            // The phone's language: a recognizer can only answer in languages it has.
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            // A hint only: many recognizers cut at their own pause length.
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3_000L)
            // The person's own words, as iOS' contextual strings.
            if (Build.VERSION.SDK_INT >= 33 && words.isNotEmpty()) {
                putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(words))
            }
        }

    /** The person tapped Stop: the words so far stay, and its last ones settle in. */
    fun stop() {
        if (!isDictating || stopped) return
        hermesRecorder?.let { stopHermes(it); return }
        stopped = true
        isCapturing = false
        val gen = generation
        recognizer?.stopListening()
        settleCanEnd = false
        // Only the recognizer's final result, or this, ends it (iOS: Apple's settle is 1.5 s).
        handler.postDelayed({ if (generation == gen) finish() }, SETTLE_MILLIS)
    }

    /** The person typed or replaced the draft: a dictation ends there, keeping its words. */
    fun yieldToTyping() {
        if (isTranscribing) return
        if (isDictating || isStarting) cancel()
    }

    /** Ends it now (the composer went away or was disabled), including a start still waiting. */
    fun cancel() {
        startToken++
        isStarting = false
        if (isDictating) finish() else clearCallbacks()
    }

    /** A tap on Send's Stop, or Return in its place. */
    fun tapSlot() {
        when (ComposerDictation.slotTap(slotFace)) {
            ComposerDictation.Tap.Stop -> stop()
            ComposerDictation.Tap.CancelStart -> cancel()
            else -> Unit
        }
    }

    private fun finish() {
        generation++
        handler.removeCallbacksAndMessages(null)
        hermesRecorder?.cancel()
        hermesRecorder = null
        hermesJob?.cancel()
        hermesJob = null
        teardown()
        isCapturing = false
        isTranscribing = false
        settleCanEnd = false
        isDictating = false
        val done = onFinish
        val produced = producedText
        clearCallbacks()
        done?.invoke(produced)
    }

    private fun teardown() {
        recognizer?.let {
            it.setRecognitionListener(null)
            it.cancel()
            it.destroy()
        }
        recognizer = null
        intent = null
    }

    private fun clearCallbacks() {
        onTranscript = null
        onFinish = null
        onFailure = null
    }

    private fun receive(gen: Long, results: Bundle?, isFinal: Boolean) {
        if (gen != generation || !isDictating) return
        val text = results
            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()
            .orEmpty()
        if (text.isNotEmpty()) {
            silentRestarts = 0
            transcript.receive(text, endsUtterance = isFinal)
            producedText = true
            onTranscript?.invoke(transcript.text)
        }
        if (!isFinal) return
        if (stopped) {
            finish()
        } else {
            listenAgain(gen)
        }
    }

    /** The recognizer ended its session at a pause; the person has not stopped, so carry on. */
    private fun listenAgain(gen: Long) {
        val r = recognizer ?: return
        // Some recognizers hand back an error right away; give up rather than spin.
        if (++silentRestarts > MAXIMUM_SILENT_RESTARTS) {
            finish()
            return
        }
        handler.post {
            if (generation == gen && !stopped) runCatching { r.startListening(intent) }
                .onFailure { if (!tryNextRecognizer(gen, -1)) noRecognizerLeft(gen) }
        }
    }

    private fun fail(gen: Long, message: String) {
        if (gen != generation || !isDictating) return
        onFailure?.invoke(message)
        finish()
    }

    private inner class Listener(private val gen: Long) : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
        override fun onPartialResults(partialResults: Bundle?) = receive(gen, partialResults, isFinal = false)
        override fun onResults(results: Bundle?) = receive(gen, results, isFinal = true)

        override fun onError(error: Int) {
            if (gen != generation || !isDictating) return
            Log.w("ConduitDictation", "recognizer error $error")
            when (error) {
                // Silence or nothing understood: not a failure while listening.
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                    if (stopped) finish() else listenAgain(gen)
                SpeechRecognizer.ERROR_AUDIO, SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                    fail(gen, tr("The microphone is not available right now."))
                else -> {
                    // A service that wants its own microphone permission is not the end
                    // here: the next may work, and Hermes needs only the app's.
                    if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) permissionFailed = true
                    if (!tryNextRecognizer(gen, error)) noRecognizerLeft(gen)
                }
            }
        }
    }

    private companion object {
        /** As iOS' `VoiceMessageRecorder.maximumDuration`: 15 minutes. */
        const val MAXIMUM_MILLIS = 15 * 60 * 1000L
        /** Apple's settle after a stop (`settleTimeout`). */
        const val SETTLE_MILLIS = 1_500L
        const val MAXIMUM_SILENT_RESTARTS = 20
        /** 0.3 s of 16 kHz 16-bit mono. */
        const val MINIMUM_CLIP_BYTES = 16_000 * 2 * 3 / 10
    }
}
