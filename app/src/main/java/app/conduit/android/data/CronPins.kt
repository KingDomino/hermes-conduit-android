package app.conduit.android.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Pinned scheduled jobs, kept on this phone: iOS stores them in
 * `@AppStorage("conduit.v2.pinnedCronJobs")` as "profile\tjob id" lines,
 * because Hermes has no pin for a job (`V2TasksView.swift:205-236`). The
 * same `conduit_device` preferences as [PinnedReplies] and the other
 * device-only choices.
 */
object CronPins {
    private const val PREFS_NAME = "conduit_device"
    private const val KEY = "conduit.v2.pinnedCronJobs"

    private val _keys = MutableStateFlow<List<String>>(emptyList())

    /** "profile\tjob id" lines, in the order they were pinned. */
    val keys: StateFlow<List<String>> = _keys.asStateFlow()

    /** Read the saved pins once, when the app starts. */
    fun init(context: Context) {
        _keys.value = CronPinLogic.decode(prefs(context).getString(KEY, null))
    }

    fun isPinned(profile: String, jobId: String): Boolean =
        CronPinLogic.pinKey(profile, jobId) in _keys.value

    /** Pin or unpin one job and keep the choice. Returns whether it is pinned now. */
    fun toggle(context: Context, profile: String, jobId: String): Boolean {
        if (jobId.isBlank()) return false
        val key = CronPinLogic.pinKey(profile, jobId)
        val next = CronPinLogic.toggle(_keys.value, key)
        save(context, next)
        return key in next
    }

    /** A deleted job's pin goes with it. */
    fun forget(context: Context, profile: String, jobId: String) {
        if (jobId.isBlank()) return
        val key = CronPinLogic.pinKey(profile, jobId)
        if (key in _keys.value) save(context, _keys.value - key)
    }

    private fun save(context: Context, keys: List<String>) {
        _keys.value = keys
        prefs(context).edit().putString(KEY, CronPinLogic.encode(keys)).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}

/**
 * The pins' pure rules (no Android), so they run on the JVM: the key's shape,
 * the one-line-per-key form kept in preferences, a toggle, and the list's
 * order (pinned first, in pin order).
 */
internal object CronPinLogic {
    /** One job's key: the profile and the job id, as iOS writes them. */
    fun pinKey(profile: String, jobId: String): String = "$profile\t$jobId"

    fun decode(raw: String?): List<String> =
        raw.orEmpty().split('\n').map { it.trimEnd('\r') }.filter { it.isNotEmpty() }

    fun encode(keys: List<String>): String = keys.joinToString("\n")

    fun toggle(keys: List<String>, key: String): List<String> =
        if (key in keys) keys - key else keys + key

    /**
     * The list as the Scheduled page draws it: pinned jobs in the order they
     * were pinned, then every other job in the list's own order.
     */
    fun split(jobs: List<CronJob>, keys: List<String>, profile: String): Pair<List<CronJob>, List<CronJob>> {
        val pinned = keys.distinct().mapNotNull { key -> jobs.firstOrNull { pinKey(profile, it.id) == key } }
        val pinnedIds = pinned.mapTo(HashSet()) { it.id }
        return pinned to jobs.filterNot { it.id in pinnedIds }
    }
}
