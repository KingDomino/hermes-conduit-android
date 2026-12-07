package app.conduit.android.data

import app.conduit.android.proto.SessionSummary

/**
 * The Chats filters this dashboard supports, in iOS menu order
 * (`Conduit/Views/V2/V2ChatsView.swift:24-35`): All, In progress (not marked
 * done) and Done. Starred, Unread, Needs approval, Running, Voice and
 * Scheduled sit out: this task's scope, and no live status to list them by.
 */
enum class SessionsFilter(val label: String) {
    All("All"),
    InProgress("In progress"),
    Done("Done"),
    ;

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

    /** The filter's rows: In progress leaves the done ones out, Done keeps only them. */
    fun filter(
        rows: List<SessionSummary>,
        doneIds: Set<String>,
        filter: SessionsFilter,
    ): List<SessionSummary> = when (filter) {
        SessionsFilter.All -> rows
        SessionsFilter.InProgress -> rows.filter { it.id !in doneIds }
        SessionsFilter.Done -> rows.filter { it.id in doneIds }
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
