package app.conduit.android.data

import app.conduit.android.proto.SessionSummary

/**
 * The Chats filters this dashboard supports, in iOS menu order
 * (`Conduit/Views/V2/V2ChatsView.swift:24-35`): All, In progress (not marked
 * done), Done and Scheduled (cron runs). Starred, Unread, Needs approval,
 * Running and Voice sit out: this task's scope, and no live status to list
 * them by.
 */
enum class SessionsFilter(private val labelEn: String) {
    All("All"),
    InProgress("In progress"),
    Done("Done"),
    Scheduled("Scheduled"),
    ;
    val label: String get() = tr(labelEn)

    /** In progress and Done: whether a chat's work is finished (iOS `isProgress`). */
    val isProgress: Boolean get() = this == InProgress || this == Done
}

/**
 * Pure list maths behind [app.conduit.android.ui.SessionsViewModel]: the
 * Pinned section in the user's order and the Recent rows under it, the Done
 * marks, and filters. Copied from iOS `PinnedChatOrder.arrange`
 * (`Conduit/Models/PinnedChatOrder.swift:104`) and `V2SessionFilter`.
 */
object SessionManagement {

    /** Rows a list shows: not archived here or on the host, not deleted from this screen. */
    fun visible(
        rows: List<SessionSummary>,
        archivedIds: Set<String> = emptySet(),
        deletedIds: Set<String> = emptySet(),
    ): List<SessionSummary> = rows.filter { row ->
        !row.archived && row.id !in archivedIds && row.id !in deletedIds
    }

    /** Whether a row is a scheduled (cron) run: Hermes' `source` is `cron` (iOS `SessionSource.cron`). */
    fun isCron(row: SessionSummary): Boolean = row.source?.trim()?.lowercase() == "cron"

    /**
     * Whether a row is Pulse's home chat (iOS `isPulseHomeChat`,
     * PulseFeed.swift): the feed's home id on a row of the feed's own
     * profile. Pulse's chat shows as the Pulse screen, never as a chat row,
     * in the list or in search. A row with no profile named is the default
     * profile's, as the listing scopes it.
     */
    fun isPulseHome(row: SessionSummary, homeChatId: String?, homeProfile: String?): Boolean {
        val home = homeChatId?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        if (row.id != home) return false
        return profileOf(row.profile).equals(profileOf(homeProfile), ignoreCase = true)
    }

    /** A row's own profile, defaulting as the listing scopes it (iOS `rowProfile`). */
    private fun profileOf(profile: String?): String =
        profile?.trim()?.takeIf { it.isNotEmpty() } ?: "default"

    /**
     * The filter's rows, `rows` being the chats and `cronRows` the scheduled
     * runs (iOS `V2FilterSelection.rows`, `Conduit/Views/V2/V2ChatsView.swift:242-289`):
     * All leaves the runs out but keeps a pinned one, as iOS's list does
     * (`Conduit/Views/SidebarView.swift:3090-3127`); Scheduled lists the runs
     * alone; In progress and Done look through both, woven by recency, and
     * keep the chats by their Done mark. A pinned run joins All at the top.
     */
    fun filter(
        rows: List<SessionSummary>,
        cronRows: List<SessionSummary>,
        doneIds: Set<String>,
        filter: SessionsFilter,
    ): List<SessionSummary> = when (filter) {
        SessionsFilter.All -> (cronRows.filter { it.pinned } + rows).distinctBy { it.id }
        SessionsFilter.Scheduled -> cronRows
        SessionsFilter.InProgress -> mergedByRecency(rows, cronRows).filter { it.id !in doneIds }
        SessionsFilter.Done -> mergedByRecency(rows, cronRows).filter { it.id in doneIds }
    }

    /**
     * Two lists, each newest first, merged so each keeps its own order; a row
     * without a time goes after the other list's timed rows (iOS
     * `V2FilterSelection.mergedByRecency`, `Conduit/Views/V2/V2ChatsView.swift:283-289`).
     */
    fun mergedByRecency(first: List<SessionSummary>, second: List<SessionSummary>): List<SessionSummary> {
        val merged = ArrayList<SessionSummary>(first.size + second.size)
        var i = 0
        var j = 0
        while (i < first.size && j < second.size) {
            val firstTime = first[i].updatedAt ?: Double.NEGATIVE_INFINITY
            val secondTime = second[j].updatedAt ?: Double.NEGATIVE_INFINITY
            if (secondTime > firstTime) {
                merged += second[j]
                j += 1
            } else {
                merged += first[i]
                i += 1
            }
        }
        while (i < first.size) merged += first[i++]
        while (j < second.size) merged += second[j++]
        return merged
    }

    /**
     * The Pinned section, top first, in [order] (the user's order): a chat
     * the order doesn't name isn't pinned. iOS `PinnedChatOrder.arrange`
     * (`Conduit/Models/PinnedChatOrder.swift:104`) settles extra unranked
     * pins the same way, ahead of the ranked ones.
     */
    fun pinned(rows: List<SessionSummary>, order: List<String>): List<SessionSummary> {
        val byId = rows.associateBy { it.id }
        return order.mapNotNull { byId[it] }
    }

    /** Rows outside the Pinned section, in the list's own order. */
    fun recent(rows: List<SessionSummary>, pinnedIds: List<String>): List<SessionSummary> {
        val pinnedSet = pinnedIds.toSet()
        return rows.filter { it.id !in pinnedSet }
    }

    /**
     * Pins after a listing: a row the host reports pinned that this phone
     * doesn't list yet joins the top (it was just pinned), and the order the
     * person set is kept for every chat still pinned.
     */
    fun reconcilingPins(rows: List<SessionSummary>, order: List<String>): List<String> {
        val listed = rows.filter { it.pinned }.map { it.id }
        val added = listed.filter { it !in order }
        return added + order
    }

    /**
     * [order] after a chat is pinned or unpinned. A pin goes on top, as iOS's
     * ordering footer says ("A chat you pin next goes on top."); an unpin
     * leaves the order, so pinning it again also puts it on top.
     */
    fun withPin(order: List<String>, id: String, pinned: Boolean): List<String> =
        if (pinned) listOf(id) + order.filterNot { it == id } else order.filterNot { it == id }

    /** [order] after a row was dragged from [from] to [to]. */
    fun moved(order: List<String>, from: Int, to: Int): List<String> {
        if (from !in order.indices || to !in order.indices || from == to) return order
        val next = order.toMutableList()
        val item = next.removeAt(from)
        next.add(to.coerceIn(0, next.size), item)
        return next
    }

    /**
     * A rename's title: trimmed, non-empty, and different from the current
     * one; null means there is nothing to save (iOS
     * `SessionRenameOperation.normalizedTitle`, `Conduit/Services/SessionRenameOperation.swift:37`).
     */
    fun normalizedTitle(title: String, currentTitle: String?): String? {
        val normalized = title.trim()
        if (normalized.isEmpty()) return null
        if (currentTitle != null && normalized == currentTitle) return null
        return normalized
    }
}
