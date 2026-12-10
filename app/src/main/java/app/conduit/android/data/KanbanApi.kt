package app.conduit.android.data

import app.conduit.android.data.tr
import app.conduit.android.data.trf
import app.conduit.android.net.DashboardHttp
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.IOException

/** A Kanban write the plugin accepted only in part (iOS `KanbanServiceError.taskCreatedButMoveFailed`). */
class KanbanCreateMoveException(val taskId: String?, val targetStatus: String, reason: String) :
    IOException(
        "The task was created${taskId?.let { " (task $it)" } ?: ""}, but Hermes could not move it to " +
            "$targetStatus. It was not duplicated; close this form and refresh the board. $reason",
    )

/**
 * The dashboard's Kanban plugin (`/api/plugins/kanban`), ported from iOS
 * `Conduit/Services/KanbanService.swift`. The board is always named in a
 * `board` query and never switched server-side; no profile is sent, because
 * Hermes' Kanban is one board shared by every profile.
 */
class KanbanApi(private val http: DashboardHttp) {

    suspend fun boards(): KanbanBoards = KanbanParse.boards(http.json("GET", "$NAMESPACE/boards"))

    /** `GET /projects`: the roster a board's project scope picks from (iOS `KanbanService.fetchProjects`). */
    suspend fun projects(): List<KanbanProject> =
        KanbanParse.projects(http.json("GET", "$NAMESPACE/projects"))

    /** `GET /profiles`: the roster the task composer's Assignment section picks from (iOS `KanbanService.fetchProfiles`). */
    suspend fun profiles(): List<KanbanProfile> =
        KanbanParse.profiles(http.json("GET", "$NAMESPACE/profiles"))

    /**
     * `POST /boards` (iOS `KanbanStore.createBoard`). The upstream contract is
     * idempotent on a slug collision and validates the slug. `switch` is
     * always false, so the server's current-board pointer never moves; the
     * caller selects the returned slug itself.
     */
    suspend fun createBoard(slug: String, draft: KanbanBoardEditorDraft): KanbanBoardInfo {
        require(KanbanBoardSlugPolicy.isValid(slug)) { KanbanBoardAdminMessages.INVALID_SLUG }
        val response = http.json(
            "POST",
            "$NAMESPACE/boards",
            body = KanbanBoardPatchPolicy.createRequest(
                slug = slug,
                name = draft.name.trim(),
                description = draft.description,
                projectId = draft.projectId,
                workspace = draft.workspace,
            ),
        )
        return boardInfo(response) ?: throw unreadableBoard()
    }

    /**
     * `PATCH /boards/{slug}` (iOS `KanbanStore.updateBoard`): the tri-state
     * patch built from the baseline and the draft, against the concrete slug
     * the editor was opened for. The slug itself is immutable.
     */
    suspend fun updateBoard(
        slug: String,
        baseline: KanbanBoardInfo,
        draft: KanbanBoardEditorDraft,
        projects: List<KanbanProject>,
    ): KanbanBoardInfo {
        val patch = KanbanBoardPatchPolicy.patch(baseline, draft, projects)
        require(patch.isNotEmpty()) { KanbanBoardAdminMessages.NO_CHANGES }
        val response = http.json("PATCH", "$NAMESPACE/boards/${pathId(slug)}", body = patch)
        return boardInfo(response) ?: throw unreadableBoard()
    }

    private fun boardInfo(response: JsonObject): KanbanBoardInfo? =
        KanbanParse.boardInfo(response["board"])

    private fun unreadableBoard(): IOException =
        IOException(tr("Hermes sent a Kanban reply Conduit didn't understand. Updating Hermes and Conduit usually fixes this."))

    suspend fun board(slug: String?): KanbanBoard =
        KanbanParse.board(http.json("GET", "$NAMESPACE/board", boardQuery(slug)))

    suspend fun task(id: String, board: String?): KanbanTaskDetail =
        KanbanParse.taskDetail(http.json("GET", "$NAMESPACE/tasks/${pathId(id)}", boardQuery(board)))
            ?: throw IOException(tr("Hermes sent a Kanban reply Conduit didn't understand. Updating Hermes and Conduit usually fixes this."))

    /** The orchestration's resolved default assignee, or null when it can't be read. */
    suspend fun defaultAssignee(): String? = try {
        (http.json("GET", "$NAMESPACE/orchestration")["resolved_default_assignee"] as? JsonPrimitive)?.contentOrNull
    } catch (e: IOException) {
        null
    }

    /**
     * Creates a task in [lane]: Triage through the `triage` flag, To Do as
     * the plugin lands it, any other lane by a follow-up status move (iOS
     * `KanbanStore.createTask`).
     */
    suspend fun createTask(
        board: String?,
        title: String,
        body: String?,
        priority: Int,
        lane: String,
        assigneeSelection: KanbanAssigneeSelection = KanbanAssigneeSelection.InheritDefault,
        workspaceKind: KanbanWorkspaceKind = KanbanWorkspaceKind.Scratch,
        workspacePath: String? = null,
    ): KanbanTask? {
        require(KanbanStatusPresentation.canCreateTask(lane)) { trf("Hermes does not allow %s as a manual Kanban destination.", lane) }
        // Only the inherit-default choice reads the orchestration roster; a
        // pinned profile or a parked task never waits on it.
        val resolvedDefault = if (assigneeSelection == KanbanAssigneeSelection.InheritDefault) {
            resolvedAssignee(defaultAssignee())
        } else {
            ""
        }
        val assignee = assigneeSelection.requestValue(resolvedDefault)
        val response = http.json(
            "POST", "$NAMESPACE/tasks", boardQuery(board),
            KanbanRequests.createTask(
                title, body, priority,
                triage = lane == "triage",
                assignee = assignee,
                workspaceKind = workspaceKind.rawValue,
                workspacePath = workspacePath,
            ),
        )
        var task = KanbanParse.task(response["task"])
        if (lane != "todo" && lane != "triage" && task?.status != lane) {
            val id = task?.id
                ?: throw KanbanCreateMoveException(null, lane, tr("Hermes did not return the created task ID."))
            try {
                task = move(id, board, lane) ?: task
            } catch (e: IOException) {
                throw KanbanCreateMoveException(id, lane, e.message ?: "")
            }
        }
        nudge(board)
        return task
    }

    /** A manual status move; only the lanes people may choose (iOS `invalidManualStatus`). */
    suspend fun move(id: String, board: String?, status: String): KanbanTask? {
        require(KanbanStatusPresentation.canSelectManually(status)) {
            if (status == "running") {
                tr("Hermes controls Running; use the dispatcher/claim path instead of setting it manually.")
            } else {
                trf("Hermes does not allow %s as a manual Kanban destination.", status)
            }
        }
        val response = http.json("PATCH", "$NAMESPACE/tasks/${pathId(id)}", boardQuery(board), KanbanRequests.move(status))
        nudge(board)
        return KanbanParse.task(response["task"])
    }

    /**
     * `PATCH /tasks/{id}` with a diff-only patch (iOS `KanbanService.updateTask`):
     * the caller sends only the fields the edit form changed, never a whole task.
     */
    suspend fun updateTask(id: String, board: String?, patch: JsonObject): KanbanTask? {
        val response = http.json("PATCH", "$NAMESPACE/tasks/${pathId(id)}", boardQuery(board), patch)
        nudge(board)
        return KanbanParse.task(response["task"])
    }

    /**
     * `POST /tasks/{id}/reassign` (iOS `KanbanService.reassignTask`): the
     * dedicated endpoint, never an assignee patch. A null [profile] unassigns.
     */
    suspend fun reassignTask(id: String, board: String?, profile: String?) {
        http.json("POST", "$NAMESPACE/tasks/${pathId(id)}/reassign", boardQuery(board), KanbanRequests.reassign(profile))
        nudge(board)
    }

    suspend fun deleteTask(id: String, board: String?) {
        http.json("DELETE", "$NAMESPACE/tasks/${pathId(id)}", boardQuery(board))
    }

    suspend fun addComment(taskId: String, board: String?, body: String, author: String = AUTHOR) {
        if (body.isBlank()) return
        http.json("POST", "$NAMESPACE/tasks/${pathId(taskId)}/comments", boardQuery(board), KanbanRequests.comment(body, author))
    }

    /** iOS `scheduleDispatcherNudge`: an acceleration hint, never a dependency of a write, so a failure is dropped. */
    private suspend fun nudge(board: String?) {
        try {
            http.json("POST", "$NAMESPACE/dispatch", boardQuery(board), JsonObject(emptyMap()))
        } catch (e: IOException) {
            // The periodic backend tick remains the fallback.
        }
    }

    private fun boardQuery(slug: String?): List<Pair<String, String>> =
        if (slug.isNullOrBlank()) emptyList() else listOf("board" to slug)

    /** Exact dot segments would navigate up a URL directory (iOS `pathComponent`). */
    private fun pathId(id: String): String {
        require(id.isNotEmpty() && id != "." && id != ".." && '/' !in id) { "Could not build a safe Hermes Kanban request (invalid id). The operation was cancelled before any data changed." }
        // DashboardUrl.endpoint percent-encodes each segment itself.
        return id
    }

    companion object {
        const val NAMESPACE = "/api/plugins/kanban"
        const val AUTHOR = "conduit"
    }
}
