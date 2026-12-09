package app.conduit.android.data

import android.content.Context
import android.content.SharedPreferences

/**
 * This phone's own settings for calls from Hermes: the ringtone (every bot's,
 * and a bot's own), "Answer automatically" per bot, "Start on the speaker" and
 * "Ring like a phone call". Kept here and never sent to the host or the relay,
 * as on iOS (`HermesRingtoneSettings.swift`, `HermesAutoAnswer.swift`).
 *
 * Android differs from iOS in one way: any ringtone or sound the phone has can
 * be picked (iOS shares only its default ringtone with apps, so Conduit ships
 * its own tones there). A tone is the string form of its URI; null is the
 * phone's own default ringtone.
 */

/** How long a call rings before it answers by itself (iOS `HermesAutoAnswer`). */
enum class HermesAutoAnswer(val seconds: Int, private val titleEn: String) {
    Off(0, "Off"),
    After3(3, "After 3 seconds"),
    After5(5, "After 5 seconds"),
    After10(10, "After 10 seconds");
    val title: String get() = tr(titleEn)

    /** How long the call rings before it answers; null when it doesn't. */
    val delayMillis: Long? get() = if (this == Off) null else seconds * 1000L

    companion object {
        /** Off for a wait this build doesn't offer. */
        fun of(seconds: Int?): HermesAutoAnswer = values().firstOrNull { it.seconds == seconds } ?: Off
    }
}

/** A tiny string store, so the rules below run on the JVM without Android. */
interface CallPrefStore {
    fun get(key: String): String?
    fun put(key: String, value: String?)
}

class SharedPreferencesCallPrefStore(private val prefs: SharedPreferences) : CallPrefStore {
    override fun get(key: String): String? = prefs.getString(key, null)
    override fun put(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }
}

class MemoryCallPrefStore : CallPrefStore {
    private val map = HashMap<String, String>()
    override fun get(key: String): String? = map[key]
    override fun put(key: String, value: String?) {
        if (value == null) map.remove(key) else map[key] = value
    }
}

class HermesCallPrefs(private val store: CallPrefStore) {

    constructor(context: Context) : this(
        SharedPreferencesCallPrefStore(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)),
    )

    /** "Ring like a phone call": on by default. Off, a "wants to talk" notification comes instead. */
    var ringsLikeCall: Boolean
        get() = store.get(KEY_RINGS) != "0"
        set(value) = store.put(KEY_RINGS, if (value) null else "0")

    /** "Start on the speaker": an answered call starts on the loudspeaker. Off by default. */
    var startsOnSpeaker: Boolean
        get() = store.get(KEY_SPEAKER) == "1"
        set(value) = store.put(KEY_SPEAKER, if (value) "1" else null)

    /** The ringtone of every bot that has none of its own; null is the phone's default ringtone. */
    var ringtoneForAll: String?
        get() = store.get(KEY_RINGTONE_ALL)
        set(value) = store.put(KEY_RINGTONE_ALL, value)

    /** A bot's own ringtone, if it has one. */
    fun ownRingtone(profile: String?): String? = ownRingtones()[botKey(profile)]

    fun setOwnRingtone(profile: String?, uri: String?) {
        val kept = ownRingtones().toMutableMap()
        if (uri == null) kept.remove(botKey(profile)) else kept[botKey(profile)] = uri
        store.put(KEY_RINGTONE_BOTS, encode(kept))
    }

    /** The tone a call from [profile] rings with: the bot's own, else every bot's, else null (default). */
    fun ringtoneFor(profile: String?): String? = ownRingtone(profile) ?: ringtoneForAll

    fun autoAnswer(profile: String?): HermesAutoAnswer =
        HermesAutoAnswer.of(decode(store.get(KEY_AUTO_ANSWER))[botKey(profile)]?.toIntOrNull())

    fun setAutoAnswer(profile: String?, choice: HermesAutoAnswer) {
        val kept = decode(store.get(KEY_AUTO_ANSWER)).toMutableMap()
        if (choice == HermesAutoAnswer.Off) kept.remove(botKey(profile)) else kept[botKey(profile)] = choice.seconds.toString()
        store.put(KEY_AUTO_ANSWER, encode(kept))
    }

    private fun ownRingtones(): Map<String, String> = decode(store.get(KEY_RINGTONE_BOTS))

    companion object {
        const val FILE = "conduit_hermes_calls"
        private const val KEY_RINGS = "rings"
        private const val KEY_SPEAKER = "speaker"
        private const val KEY_RINGTONE_ALL = "ringtone"
        private const val KEY_RINGTONE_BOTS = "ringtone.bots"
        private const val KEY_AUTO_ANSWER = "autoAnswer.bots"
        private const val ADDRESS_DOMAIN = "hermesconduit.app"
        private val ALLOWED = Regex("[^a-z0-9._-]")

        /**
         * A bot is its profile, as for its contact address on iOS
         * (`HermesCallerName.contactAddress`): the same bot on two dashboards
         * keeps one setting. A call naming no profile (or "default") is the main
         * profile's bot, so Settings and a call read the same key.
         */
        fun botKey(profile: String?): String {
            val id = profile?.trim().orEmpty().ifEmpty { "default" }.lowercase().replace(ALLOWED, "").take(64)
            return if (id.isEmpty()) "hermes@$ADDRESS_DOMAIN" else "hermes+$id@$ADDRESS_DOMAIN"
        }

        /** `key=value` lines. Keys are bot addresses and values are URIs or numbers: neither holds a newline. */
        internal fun encode(map: Map<String, String>): String? =
            if (map.isEmpty()) null else map.entries.joinToString("\n") { "${it.key}=${it.value}" }

        internal fun decode(text: String?): Map<String, String> {
            if (text.isNullOrEmpty()) return emptyMap()
            val out = LinkedHashMap<String, String>()
            for (line in text.lines()) {
                val at = line.indexOf('=')
                if (at > 0) out[line.substring(0, at)] = line.substring(at + 1)
            }
            return out
        }
    }
}
