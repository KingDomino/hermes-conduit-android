package app.conduit.android.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Pinned replies, kept on this device: one stored session id -> the message
 * ids pinned in that chat. There is no host API for a pinned reply, so the
 * choice lives here in the same `conduit_device` preferences as Settings'
 * device-local flags.
 */
object PinnedReplies {
    private const val PREFS_NAME = "conduit_device"
    private const val KEY_PREFIX = "conduit.chat.pinnedReplies."

    private val _bySession = MutableStateFlow<Map<String, Set<String>>>(emptyMap())

    /** Every chat's pinned message ids, keyed by STORED session id. */
    val bySession: StateFlow<Map<String, Set<String>>> = _bySession.asStateFlow()

    /** Read the saved pins once, when the app starts. */
    fun init(context: Context) {
        val loaded = prefs(context).all.mapNotNull { (key, value) ->
            if (!key.startsWith(KEY_PREFIX)) return@mapNotNull null
            val ids = PinnedRepliesLogic.decode(value as? String)
            if (ids.isEmpty()) null else key.removePrefix(KEY_PREFIX) to ids
        }.toMap()
        _bySession.value = loaded
    }

    /** The replies pinned in [session] (a STORED session id). */
    fun idsFor(session: String): Set<String> = _bySession.value[session].orEmpty()

    fun isPinned(session: String, id: String): Boolean = id in idsFor(session)

    /**
     * Pin or unpin one reply and keep the choice. Returns whether [id] is
     * pinned now.
     */
    fun toggle(context: Context, session: String, id: String): Boolean {
        if (session.isBlank() || id.isBlank()) return false
        val next = PinnedRepliesLogic.toggle(idsFor(session), id)
        _bySession.value = if (next.isEmpty()) {
            _bySession.value - session
        } else {
            _bySession.value + (session to next)
        }
        val prefs = prefs(context)
        val key = KEY_PREFIX + session
        if (next.isEmpty()) {
            prefs.edit().remove(key).apply()
        } else {
            prefs.edit().putString(key, PinnedRepliesLogic.encode(next)).apply()
        }
        return id in next
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}

/**
 * The pin set's pure rules (no Android), so they run on the JVM: a toggle and
 * the one-line-per-id form kept in preferences.
 */
internal object PinnedRepliesLogic {
    fun toggle(current: Set<String>, id: String): Set<String> =
        if (id in current) current - id else current + id

    fun encode(ids: Set<String>): String = ids.sorted().joinToString("\n")

    fun decode(raw: String?): Set<String> =
        raw.orEmpty().split('\n').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
}
