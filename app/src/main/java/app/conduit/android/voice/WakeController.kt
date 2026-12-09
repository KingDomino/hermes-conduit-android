package app.conduit.android.voice

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Foreground wake phrase listening (iOS `AppleSpeechWakeWordService` and
 * `AppState+WakePhrase`, issue #174): while Conduit is on screen and this
 * profile has a phrase, the phone's recognizer listens and
 * [WakePhraseMatcher] looks for the phrase in what it hears. A match stops
 * the listener (so the voice conversation can take the microphone) and is
 * announced on [detections]; [refresh] after the phrases or the voice
 * conversation change starts it again.
 *
 * Port notes: the recognizer is Android's [SpeechRecognizer] (on the phone when
 * it has an on-device model; iOS insists on that, Android can't always), and
 * its cycle is short, so the loop restarts it as iOS' does every 30 s. Some
 * Android recognizers play a start tone. One language: the phone's; iOS'
 * per-script recognizers (`WakeSpeechLocale`) and the CarPlay and
 * other-audio switches have no counterpart here yet.
 * **Not built or run:** see the PR.
 */
class WakeController(
    private val app: Application,
    private val prefs: VoicePrefs,
    private val profile: () -> String,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val _detections = MutableSharedFlow<Boolean>(extraBufferCapacity = 1)

    /** One value per detection: whether the phrase starts a new conversation. */
    val detections: SharedFlow<Boolean> = _detections.asSharedFlow()

    private var started = 0
    private var held = 0
    private var recognizer: SpeechRecognizer? = null
    private var generation = 0L
    private var failures = 0

    /** Set while a voice conversation (or a dictation) holds the microphone. */
    var microphoneHeld: Boolean
        get() = held > 0
        set(value) { held = if (value) 1 else 0; refresh() }

    init {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) { started++; refresh() }
            override fun onActivityStopped(activity: Activity) { started = (started - 1).coerceAtLeast(0); refresh() }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    private fun phrases(): List<String> = prefs.wakePhrases(profile()).filter(WakePhraseMatcher::isUsable)

    private fun shouldListen(): Boolean =
        started > 0 && held == 0 && phrases().isNotEmpty() &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
            SpeechRecognizer.isRecognitionAvailable(app)

    /** Starts or stops listening to match what should be happening now. */
    fun refresh() {
        handler.post {
            if (shouldListen()) { if (recognizer == null) begin() } else end()
        }
    }

    private fun end() {
        generation++
        handler.removeCallbacksAndMessages(null)
        recognizer?.let { it.setRecognitionListener(null); runCatching { it.cancel() }; it.destroy() }
        recognizer = null
    }

    private fun begin() {
        end()
        val gen = ++generation
        // The same chain dictation uses, best first: the first one this phone can make.
        val r = SpeechRecognizers.makers(app).firstNotNullOfOrNull { maker -> runCatching { maker.make() }.getOrNull() }
            ?: return
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { failures = 0 }
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
            override fun onPartialResults(partialResults: Bundle?) = heard(gen, partialResults)
            override fun onResults(results: Bundle?) {
                heard(gen, results)
                restart(gen, 300)
            }
            override fun onError(error: Int) {
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> restart(gen, 300)
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT -> restart(gen, 1_500)
                    else -> {
                        // Audio or recognizer trouble: a few tries, then give up until the next refresh.
                        if (++failures >= MAXIMUM_FAILURES) end() else restart(gen, 2_000)
                    }
                }
            }
        })
        r.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                // The phone's language: a recognizer can only answer in languages it has.
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.packageName)
                // The phrases are hints, as iOS' contextual strings.
                if (Build.VERSION.SDK_INT >= 33) putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(phrases()))
            },
        )
    }

    private fun restart(gen: Long, delayMillis: Long) {
        handler.postDelayed({ if (gen == generation && shouldListen()) begin() }, delayMillis)
    }

    private fun heard(gen: Long, bundle: Bundle?) {
        if (gen != generation) return
        val candidates = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
        val phrases = phrases()
        for (text in candidates) {
            if (WakePhraseMatcher.match(text, phrases) != null) {
                // Stopped before the announcement, so the microphone is free to be taken.
                end()
                _detections.tryEmit(prefs.wakeStartsFresh)
                return
            }
        }
    }

    private companion object {
        const val MAXIMUM_FAILURES = 5
    }
}
