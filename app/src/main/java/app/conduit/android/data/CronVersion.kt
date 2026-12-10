package app.conduit.android.data

/**
 * A Hermes version against a minimum, ported from iOS
 * `AppState.cronVersionAtLeast` (`AppState+ScheduledJobs.swift:31-51`): a
 * `-` or `+` suffix is ignored, so a canary build of a release counts as
 * that release.
 */
object CronVersion {
    /** Change monitors and continuity ("self" in `context_from`) arrived in this release. */
    const val ADVANCED_RUN_MINIMUM = "0.21.6"

    /** Whether [version] is at least [minimum]; an unreadable version is never. */
    fun atLeast(version: String?, minimum: String): Boolean {
        val have = parts(version) ?: return false
        val need = parts(minimum) ?: return false
        val size = maxOf(have.size, need.size)
        for (index in 0 until size) {
            val mine = have.getOrElse(index) { 0 }
            val theirs = need.getOrElse(index) { 0 }
            if (mine != theirs) return mine > theirs
        }
        return true
    }

    /** "0.21.6" as [0, 21, 6], a suffix dropped; null when a part isn't a number. */
    private fun parts(text: String?): List<Int>? {
        val core = text?.split('-', '+')?.firstOrNull() ?: return null
        return core.split('.').map { it.toIntOrNull() ?: return null }
    }
}
