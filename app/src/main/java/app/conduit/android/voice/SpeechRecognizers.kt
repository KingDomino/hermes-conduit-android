package app.conduit.android.voice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/** One way to make a [SpeechRecognizer], with a name for the log. */
class RecognizerMaker(val name: String, val make: () -> SpeechRecognizer)

/**
 * The speech recognizers this phone can offer, best first: the on-device one
 * (API 33+), the system's default service, then every other installed
 * recognition service. A phone's default can point at a service that always
 * fails (this one's is Google's text-to-speech stub), so dictation tries the
 * next when one errors before any words.
 */
object SpeechRecognizers {
    /**
     * Whether a recognizer that failed should hand over to the next one: only
     * when nothing was heard yet, and only while the phone has another.
     */
    fun canTryNext(makerIndex: Int, makerCount: Int, heardWords: Boolean): Boolean =
        !heardWords && makerIndex + 1 < makerCount

    /** For this process only: reset on the next launch, which may have a new language too. */
    @Volatile
    private var unusable = false

    /** True once every recognizer failed before any words here: the next dictation goes to Hermes. */
    fun androidUnusable(): Boolean = unusable

    fun rememberAndroidUnusable() { unusable = true }

    fun makers(context: Context): List<RecognizerMaker> {
        val app = context.applicationContext
        val list = mutableListOf<RecognizerMaker>()
        if (Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(app)) {
            list += RecognizerMaker("on-device") { SpeechRecognizer.createOnDeviceSpeechRecognizer(app) }
        }
        list += RecognizerMaker("system default") { SpeechRecognizer.createSpeechRecognizer(app) }
        val others = app.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
            .mapNotNull { it.serviceInfo }
            // Google's text-to-speech stub last: it is where a broken default points.
            .sortedBy { if (it.packageName == "com.google.android.tts") 1 else 0 }
        for (info in others) {
            val component = ComponentName(info.packageName, info.name)
            list += RecognizerMaker(component.flattenToShortString()) { SpeechRecognizer.createSpeechRecognizer(app, component) }
        }
        return list
    }
}
