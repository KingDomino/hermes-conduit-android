package app.conduit.android.ui

import app.conduit.android.data.tr
import app.conduit.android.data.trf
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.conduit.android.data.KanbanApi
import app.conduit.android.data.KanbanBoard
import app.conduit.android.data.KanbanBoardInfo
import app.conduit.android.data.KanbanColumn
import app.conduit.android.data.KanbanDraft
import app.conduit.android.data.KanbanRequests
import app.conduit.android.data.KanbanStatusPresentation
import app.conduit.android.data.KanbanTask
import app.conduit.android.data.KanbanTaskDetail
import app.conduit.android.net.dashboardErrorMessage
import app.conduit.android.ui.theme.ConduitColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val Destructive = Color(0xFFFF453A)

/** What the Tasks board shows: its own reads and writes, one at a time (iOS `KanbanStore`, trimmed to the board). */
private class TasksController(private val api: KanbanApi?) {
    var boards by mutableStateOf<List<KanbanBoardInfo>>(emptyList())
    var boardSlug by mutableStateOf<String?>(null)
    var board by mutableStateOf<KanbanBoard?>(null)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)

    suspend fun load(refreshBoards: Boolean = boards.isEmpty()) {
        val api = api ?: run { error = tr("Kanban is not connected."); return }
        loading = true
        try {
            if (refreshBoards) {
                val all = api.boards()
                boards = all.boards
                if (boardSlug == null || all.boards.none { it.slug == boardSlug }) boardSlug = all.current
            }
            board = api.board(boardSlug)
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = describe(e)
        } finally {
            loading = false
        }
    }

    /** A write, then the board read again; the error stays on screen. */
    suspend fun mutate(block: suspend (KanbanApi, String?) -> Unit): Boolean {
        val api = api ?: run { error = tr("Kanban is not connected."); return false }
        if (busy) {
            error = tr("Another Kanban change is still being saved.")
            return false
        }
        busy = true
        try {
            block(api, boardSlug)
            error = null
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalArgumentException) {
            error = e.message
            return false
        } catch (e: Exception) {
            error = describe(e)
            return false
        } finally {
            busy = false
            load(refreshBoards = false)
        }
    }

    private fun describe(e: Throwable): String = dashboardErrorMessage(e)
}

/**
 * The Tasks tab's Board page, copied from iOS `V2TasksView` / `KanbanView`
 * (columns layout): one column per lane side by side, a card per task, a
 * task's detail with its moves, comments and Delete, New task, and the board
 * actions menu with Board Settings / New Board ([KanbanBoardEditorSheet]).
 * The Scheduled page is [ScheduledJobsScreen]. Bulk actions and the other
 * detail panels are not ported yet (Plan 8).
 */
@Composable
fun TasksScreen(connection: ConduitConnection) {
    val api = remember(connection) { connection.kanbanApi() }
    val controller = remember(api) { TasksController(api) }
    val scope = rememberCoroutineScope()
    var segment by remember { mutableStateOf(0) }
    var openTask by remember { mutableStateOf<KanbanTask?>(null) }
    var newTaskLane by remember { mutableStateOf<String?>(null) }
    var boardEditor by remember { mutableStateOf<KanbanBoardEditorTarget?>(null) }

    LaunchedEffect(controller) { controller.load() }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SegmentChip(tr("Board"), segment == 0) { segment = 0 }
            SegmentChip(tr("Scheduled"), segment == 1) { segment = 1 }
            Spacer(Modifier.weight(1f))
            if (segment == 0) {
                BoardPicker(controller) { slug ->
                    controller.boardSlug = slug
                    scope.launch { controller.load(refreshBoards = false) }
                }
                KanbanBoardActionsMenu(
                    board = controller.boards.firstOrNull { it.slug == controller.boardSlug },
                    enabled = !controller.busy,
                    onBoardSettings = { boardEditor = KanbanBoardEditorTarget.Settings(it) },
                    onNewBoard = { boardEditor = KanbanBoardEditorTarget.New },
                )
                TextButton(onClick = { newTaskLane = KanbanDraft.initialStatus(null) }) { Text(tr("New task")) }
            }
        }
        if (segment == 1) {
            ScheduledJobsScreen(connection)
            return@Column
        }
        controller.error?.let {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    it,
                    color = Destructive,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { scope.launch { controller.load() } }) { Text(tr("Try Again")) }
            }
        }
        val board = controller.board
        when {
            board == null && controller.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            board == null -> EmptyState(tr("No board to show."))
            board.columns.all { it.tasks.isEmpty() } -> EmptyState(tr("No tasks yet. Create one with New task."))
            else -> BoardColumns(board, onOpen = { openTask = it })
        }
    }

    openTask?.let { task ->
        TaskDetailSheet(
            api = api,
            controller = controller,
            task = task,
            onDismiss = { openTask = null },
        )
    }
    newTaskLane?.let { lane ->
        // The chip row is this board's creatable lanes, in workflow order; a
        // board that omits the landing lane still offers it first.
        val boardLanes = controller.board?.let { b ->
            KanbanStatusPresentation.orderedColumns(b.columns)
                .map { KanbanStatusPresentation.forStatus(it.name) }
                .filter { KanbanStatusPresentation.canCreateTask(it.rawValue) }
        }.orEmpty()
        val lanes = if (boardLanes.none { it.rawValue == lane }) {
            listOf(KanbanStatusPresentation.forStatus(lane)) + boardLanes
        } else {
            boardLanes
        }
        val boardInfo = controller.boards.firstOrNull { it.slug == controller.boardSlug }
        TaskComposerSheet(
            api = api,
            editingTask = null,
            initialLane = lane,
            lanes = lanes,
            boardDefaultWorkspaceKind = boardInfo?.defaultWorkspaceKind,
            boardDefaultWorkdir = boardInfo?.defaultWorkdir,
            busy = controller.busy,
            errorText = controller.error,
            onDismiss = { newTaskLane = null },
            onSubmit = { draft ->
                controller.mutate { a, slug ->
                    a.createTask(
                        slug, draft.title, draft.body, draft.priority, draft.lane,
                        assigneeSelection = draft.assignee,
                        workspaceKind = draft.workspaceKind,
                        workspacePath = draft.workspacePath,
                    )
                }
            },
        )
    }
    boardEditor?.let { target ->
        KanbanBoardEditorSheet(
            api = api,
            target = target,
            onDismiss = { boardEditor = null },
            onSaved = { createdSlug ->
                // A new board is opened here (local selection only); board
                // settings stay open and the board list refreshes underneath.
                if (createdSlug != null) {
                    boardEditor = null
                    controller.boardSlug = createdSlug
                }
                scope.launch { controller.load(refreshBoards = true) }
            },
        )
    }
}

@Composable
private fun SegmentChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        tr(label),
        color = if (selected) ConduitColors.TextPrimary else ConduitColors.TextSecondary,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier
            .background(
                if (selected) ConduitColors.SurfaceVariant else Color.Transparent,
                RoundedCornerShape(16.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

@Composable
private fun BoardPicker(controller: TasksController, onPick: (String) -> Unit) {
    if (controller.boards.size < 2) return
    var open by remember { mutableStateOf(false) }
    val current = controller.boards.firstOrNull { it.slug == controller.boardSlug }
    Box {
        TextButton(onClick = { open = true }) { Text(current?.displayName ?: tr("Board")) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            controller.boards.forEach { b ->
                DropdownMenuItem(
                    text = { Text(tr(b.displayName)) },
                    onClick = { open = false; onPick(b.slug) },
                )
            }
        }
    }
}

@Composable
private fun BoardColumns(board: KanbanBoard, onOpen: (KanbanTask) -> Unit) {
    val columns = KanbanStatusPresentation.orderedColumns(board.columns)
    Row(
        modifier = Modifier
            .fillMaxSize()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        columns.forEach { column -> ColumnLane(column, onOpen) }
    }
}

@Composable
private fun ColumnLane(column: KanbanColumn, onOpen: (KanbanTask) -> Unit) {
    val presentation = KanbanStatusPresentation.forStatus(column.name)
    Column(modifier = Modifier.width(280.dp).fillMaxHeight()) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(tr(presentation.displayName), color = ConduitColors.TextPrimary, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.width(8.dp))
            Text("${column.tasks.size}", color = ConduitColors.TextSecondary, style = MaterialTheme.typography.labelMedium)
        }
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(9.dp),
            modifier = Modifier.navigationBarsPadding(),
        ) {
            items(column.tasks, key = { it.id }) { task -> TaskCard(task) { onOpen(task) } }
        }
    }
}

@Composable
private fun TaskCard(task: KanbanTask, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ConduitColors.Surface, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(tr(task.title), color = ConduitColors.TextPrimary, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        task.latestSummary?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = ConduitColors.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val meta = listOfNotNull(
            task.assignee,
            task.progressTotal?.takeIf { it > 0 }?.let { "${task.progressDone ?: 0}/$it" },
            task.commentCount?.takeIf { it > 0 }?.let { if (it == 1) "1 comment" else "$it comments" },
        )
        if (meta.isNotEmpty()) {
            Text(meta.joinToString(" · "), color = ConduitColors.TextTertiary, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskDetailSheet(
    api: KanbanApi?,
    controller: TasksController,
    task: KanbanTask,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var detail by remember(task.id) { mutableStateOf<KanbanTaskDetail?>(null) }
    var comment by remember(task.id) { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    var editOpen by remember { mutableStateOf(false) }
    var moveOpen by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }

    suspend fun reload() {
        try {
            detail = api?.task(task.id, controller.boardSlug)
            failure = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = dashboardErrorMessage(e)
        }
    }
    LaunchedEffect(task.id) { reload() }

    val shown = detail?.task ?: task
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(tr(shown.title), color = ConduitColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    KanbanStatusPresentation.forStatus(shown.status).displayName,
                    color = ConduitColors.Accent,
                    style = MaterialTheme.typography.labelLarge,
                )
                shown.assignee?.let { Text(it, color = ConduitColors.TextSecondary, style = MaterialTheme.typography.labelMedium) }
                Spacer(Modifier.weight(1f))
                Box {
                    TextButton(enabled = !controller.busy, onClick = { moveOpen = true }) { Text("Move to…") }
                    DropdownMenu(expanded = moveOpen, onDismissRequest = { moveOpen = false }) {
                        KanbanStatusPresentation.manuallySelectableStatuses
                            .filter { it.rawValue != shown.status }
                            .forEach { status ->
                                DropdownMenuItem(
                                    text = { Text(trf("Move to %s", status.displayName)) },
                                    onClick = {
                                        moveOpen = false
                                        scope.launch {
                                            controller.mutate { a, slug -> a.move(task.id, slug, status.rawValue) }
                                            reload()
                                        }
                                    },
                                )
                            }
                    }
                }
                TextButton(enabled = !controller.busy, onClick = { editOpen = true }) { Text(tr("Edit task")) }
            }
            shown.body?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = ConduitColors.TextPrimary, style = MaterialTheme.typography.bodyMedium)
            }
            shown.result?.takeIf { it.isNotBlank() }?.let {
                SectionLabel(tr("Result"))
                Text(it, color = ConduitColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
            }
            shown.lastFailureError?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = Destructive, style = MaterialTheme.typography.bodySmall)
            }
            failure?.let {
                Text(it, color = Destructive, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { scope.launch { reload() } }) { Text(tr("Try Again")) }
            }
            detail?.comments?.takeIf { it.isNotEmpty() }?.let { comments ->
                SectionLabel(tr("Comments"))
                comments.forEach { c ->
                    Column {
                        Text(c.author, color = ConduitColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
                        Text(c.body, color = ConduitColors.TextPrimary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = comment,
                    onValueChange = { comment = it },
                    placeholder = { Text("Add a comment") },
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    enabled = comment.isNotBlank() && !controller.busy,
                    onClick = {
                        val text = comment
                        comment = ""
                        scope.launch {
                            controller.mutate { a, slug -> a.addComment(task.id, slug, text) }
                            reload()
                        }
                    },
                ) { Text(tr("Send")) }
            }
            TextButton(enabled = !controller.busy, onClick = { confirmDelete = true }) {
                Text("Delete task", color = Destructive)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    if (editOpen) {
        // The same form as New task, seeded from this task: a lane Hermes sets
        // itself stays listed (unpickable) while the task is in it.
        val lanes = KanbanStatusPresentation.manuallySelectableStatuses.toMutableList().apply {
            if (none { it.rawValue == shown.status }) add(0, KanbanStatusPresentation.forStatus(shown.status))
        }
        TaskComposerSheet(
            api = api,
            editingTask = shown,
            initialLane = shown.status,
            lanes = lanes,
            boardDefaultWorkspaceKind = null,
            boardDefaultWorkdir = null,
            busy = controller.busy,
            errorText = controller.error,
            onDismiss = { editOpen = false },
            onSubmit = { draft ->
                val patch = KanbanRequests.taskPatch(shown, draft.title, draft.body, draft.priority, draft.lane)
                var ok = true
                if (patch.isNotEmpty()) {
                    ok = controller.mutate { a, slug -> a.updateTask(task.id, slug, patch) }
                }
                if (ok) {
                    // Reassignment goes through its dedicated endpoint, never the
                    // patch (iOS parity): in edit the choices are profiles or
                    // unassigned, so Parked reads as no profile either way.
                    val newAssignee = draft.assignee.requestValue("")
                    val oldAssignee = shown.assignee?.trim()?.takeIf { it.isNotEmpty() }
                    if (newAssignee != oldAssignee) {
                        ok = controller.mutate { a, slug -> a.reassignTask(task.id, slug, newAssignee) }
                    }
                }
                if (ok) reload()
                ok
            },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete task?") },
            text = { Text("This permanently deletes “${shown.title}” and cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        if (controller.mutate { a, slug -> a.deleteTask(task.id, slug) }) onDismiss()
                    }
                }) { Text(tr("Delete"), color = Destructive) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(tr("Cancel")) } },
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, color = ConduitColors.TextSecondary, style = MaterialTheme.typography.labelMedium)
}
