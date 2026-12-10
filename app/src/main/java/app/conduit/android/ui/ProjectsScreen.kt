package app.conduit.android.ui

import app.conduit.android.data.tr
import app.conduit.android.data.trf
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import app.conduit.android.data.ProjectSort
import app.conduit.android.proto.ProjectSessionLane
import app.conduit.android.proto.SessionSummary
import app.conduit.android.proto.ProjectSummary
import app.conduit.android.net.runCatchingDashboard
import app.conduit.android.ui.theme.ConduitBackdrop
import app.conduit.android.ui.theme.ConduitColors
import kotlinx.coroutines.launch

/**
 * Projects: the list behind the Chats header's folder-grid button, with its
 * heading, unread dots and New Project (iOS `V2ChatsView.projectsList`,
 * V2ChatsView.swift:2820-2890 and 3760-3900), and a project's page
 * (V2ProjectPage.swift:13-671). Plan 2 task 2.7 slice B.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectsScreen(
    viewModel: ProjectsViewModel,
    onBack: () -> Unit,
    onOpenChat: (storedId: String, profile: String?) -> Unit,
    /** New conversation in a project's folder, in a profile (iOS `createNewSession(cwd:inProfile:)`). */
    onNewChatIn: (cwd: String, profile: String?) -> Unit = { _, _ -> },
    /** New conversation on Home's page, which has no folder (iOS `startNewChat(inProfile:)`). */
    onNewChat: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var opened by remember { mutableStateOf<ProjectSummary?>(null) }
    var page by remember { mutableStateOf<ProjectPageState?>(null) }
    var pageLoading by remember { mutableStateOf(false) }
    var createOpen by remember { mutableStateOf(false) }
    var renameProject by remember { mutableStateOf<ProjectSummary?>(null) }
    var deleteProject by remember { mutableStateOf<ProjectSummary?>(null) }
    var renameSession by remember { mutableStateOf<SessionSummary?>(null) }
    var deleteSession by remember { mutableStateOf<SessionSummary?>(null) }

    fun loadPage(project: ProjectSummary) {
        opened = project
        pageLoading = true
        scope.launch {
            // A failed read lands on the page's unavailable state (with Try
            // Again), never a page stuck loading or blank (iOS V2ProjectPage).
            val result = runCatchingDashboard { viewModel.loadPage(project) }
            if (opened?.id == project.id) {
                page = result.getOrElse { ProjectPageState(project = project, failed = true) }
                pageLoading = false
            }
        }
    }

    fun openProject(project: ProjectSummary) = loadPage(project)

    fun closePage() {
        opened = null
        page = null
    }

    BackHandler(enabled = opened != null) { closePage() }

    val shown = opened
    if (shown != null) {
        ProjectPageScreen(
            project = shown,
            page = page,
            loading = pageLoading,
            onBack = { closePage() },
            onRetry = { loadPage(shown) },
            onOpenChat = onOpenChat,
            ownerProfile = shown.listedProfile ?: viewModel.currentProfile,
            onNewConversation = { profile ->
                val folder = shown.primaryPath?.trim().orEmpty()
                when {
                    folder.isNotEmpty() -> onNewChatIn(folder, profile)
                    shown.isHome -> onNewChat()
                }
            },
            onRenameSession = { renameSession = it },
            onDeleteSession = { deleteSession = it },
        )
    } else {
        ConduitBackdrop {
            Column(modifier = Modifier.fillMaxSize()) {
                ProjectsHeader(
                    onBack = onBack,
                    onNewProject = { createOpen = true },
                    sort = state.sort,
                    onSort = viewModel::setSort,
                )
                if (state.projects.isNotEmpty()) {
                    ProjectSearchField(query = state.query, onQuery = viewModel::setQuery)
                }
                state.error?.let { message ->
                    Text(
                        text = tr(message),
                        color = ConduitColors.Attention,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.dismissError() }
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
                PullToRefreshBox(
                    isRefreshing = state.loading && state.projects.isNotEmpty(),
                    onRefresh = viewModel::refresh,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    when {
                        state.loading && state.projects.isEmpty() ->
                            EmptyState(tr("Loading projects…"))
                        state.projects.isEmpty() && state.loadFailed -> ProjectsLoadFailure(
                            onRetry = viewModel::refresh,
                        )
                        state.projects.isEmpty() -> NoProjects(onNewProject = { createOpen = true })
                        // iOS "No Matching Projects" / "Try a different search."
                        state.shown.isEmpty() -> NoMatchingProjects()
                        else -> LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 24.dp),
                        ) {
                            items(items = state.shown, key = { it.listId }) { project ->
                                ProjectRow(
                                    project = project,
                                    unread = project.listId in state.unread,
                                    onClick = { openProject(project) },
                                    editable = viewModel.isEditable(project),
                                    busy = state.mutating,
                                    onRename = { renameProject = project },
                                    onDelete = { deleteProject = project },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    renameProject?.let { project ->
        RenameProjectDialog(
            initialName = project.title,
            onDismiss = { renameProject = null },
            onRename = { name ->
                renameProject = null
                scope.launch { viewModel.renameProject(project, name) }
            },
        )
    }
    deleteProject?.let { project ->
        DeleteProjectDialog(
            title = project.title,
            onDismiss = { deleteProject = null },
            onDelete = {
                deleteProject = null
                scope.launch { viewModel.deleteProject(project) }
            },
        )
    }
    renameSession?.let { session ->
        RenameSessionDialog(
            initialTitle = session.title,
            onDismiss = { renameSession = null },
            onRename = { title ->
                renameSession = null
                scope.launch {
                    if (viewModel.renameSession(session, title)) opened?.let { loadPage(it) }
                }
            },
        )
    }
    deleteSession?.let { session ->
        DeleteSessionDialog(
            onDismiss = { deleteSession = null },
            onDelete = {
                deleteSession = null
                scope.launch {
                    if (viewModel.deleteSession(session)) opened?.let { loadPage(it) }
                }
            },
        )
    }

    if (createOpen) {
        ProjectCreateSheet(
            viewModel = viewModel,
            onDismiss = { createOpen = false },
            onCreated = { project ->
                createOpen = false
                openProject(project)
            },
        )
    }
}

@Composable
private fun ProjectsHeader(
    onBack: () -> Unit,
    onNewProject: () -> Unit,
    sort: ProjectSort,
    onSort: (ProjectSort) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassCircleButton(contentDescription = tr("Back"), onClick = onBack) {
            Icon(
                ConduitIcons.ChevronBack,
                contentDescription = null,
                tint = ConduitColors.TextPrimary,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = tr("Projects"),
            color = ConduitColors.TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
        )
        // The sort button (iOS `projectSortMenu`, V2ChatsView.swift:2997-3021): Recent or Name.
        var sortOpen by remember { mutableStateOf(false) }
        Box {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clickable { sortOpen = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.SwapVert,
                    contentDescription = tr("Sort Projects"),
                    tint = ConduitColors.TextSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
            DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                ProjectSort.entries.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                tr(option.title),
                                fontWeight = if (option == sort) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                        onClick = {
                            sortOpen = false
                            onSort(option)
                        },
                    )
                }
            }
        }
        Spacer(Modifier.width(4.dp))
        // Bots Home's glass +, as the heading's New Project has it
        // (V2ChatsView.swift:2894-2904).
        Box(
            modifier = Modifier
                .size(36.dp)
                .background(ConduitColors.Accent.copy(alpha = 0.12f), CircleShape)
                .clickable(onClick = onNewProject),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                ConduitIcons.Add,
                contentDescription = tr("New Project"),
                tint = ConduitColors.Accent,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * One project: its tile, title, Discovered badge, path and conversation
 * count. Touch and hold renames or deletes it when Hermes lets it
 * (iOS `projectActionsMenu`, SidebarView.swift:730-748).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProjectRow(
    project: ProjectSummary,
    unread: Boolean,
    onClick: () -> Unit,
    editable: Boolean,
    busy: Boolean,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = { if (editable) menuOpen = true })
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            ProjectTile(project = project, size = 44.dp)
            if (unread) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 1.dp, end = 1.dp)
                        .size(12.dp)
                        .background(ConduitColors.Accent, CircleShape),
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = tr(project.title),
                    color = ConduitColors.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (project.isAuto) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = tr("Discovered"),
                        color = ConduitColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .border(1.dp, ConduitColors.overlay(0.18f), RoundedCornerShape(50))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
            project.primaryPath?.takeIf { it.isNotBlank() }?.let { path ->
                Text(
                    text = path,
                    color = ConduitColors.TextPrimary.copy(alpha = 0.58f),
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = project.sessionCount.toString(),
            color = ConduitColors.TextPrimary.copy(alpha = 0.45f),
            fontSize = 15.sp,
        )
    }
    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
        DropdownMenuItem(
            text = { Text(tr("Rename…")) },
            leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
            enabled = !busy,
            onClick = { menuOpen = false; onRename() },
        )
        DropdownMenuItem(
            text = { Text(tr("Delete"), color = DestructiveRed) },
            leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = DestructiveRed) },
            enabled = !busy,
            onClick = { menuOpen = false; onDelete() },
        )
    }
    }
}

/** iOS's destructive red. */
private val DestructiveRed = Color(0xFFFF453A)

/** The search above the list (iOS `searchable`, "Search projects"). */
@Composable
private fun ProjectSearchField(query: String, onQuery: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        placeholder = { Text(tr("Search projects")) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

/** A search with no match (iOS "No Matching Projects", "Try a different search."). */
@Composable
private fun NoMatchingProjects() {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Text(
            text = tr("No Matching Projects"),
            color = ConduitColors.TextPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = tr("Try a different search."),
            color = ConduitColors.TextSecondary,
            fontSize = 14.sp,
        )
    }
}

/** iOS `RenameSheet` for a project: "Rename project", placeholder "Project name". */
@Composable
private fun RenameProjectDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
) {
    var draft by remember(initialName) { mutableStateOf(initialName) }
    val focus = remember { FocusRequester() }
    val trimmed = draft.trim()
    val changed = trimmed.isNotEmpty() && trimmed != initialName.trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Rename project")) },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text(tr("Project name")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(enabled = changed, onClick = { onRename(trimmed) }) { Text(tr("Rename")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

/** iOS's "Delete project?" alert (SidebarView.swift:572-583). */
@Composable
private fun DeleteProjectDialog(title: String, onDismiss: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Delete project?")) },
        text = { Text(trf("This removes %s from Hermes. Its folders, files and conversations are kept.", title)) },
        confirmButton = { TextButton(onClick = onDelete) { Text(tr("Delete"), color = DestructiveRed) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

/** A project's colored folder tile; Home gets a house (iOS `V2ProjectTile`). */
@Composable
internal fun ProjectTile(project: ProjectSummary, size: androidx.compose.ui.unit.Dp) {
    val color = projectColor(project)
    val shape = RoundedCornerShape(size * 0.3f)
    Box(
        modifier = Modifier
            .size(size)
            .background(color.copy(alpha = 0.16f), shape)
            .border(1.dp, color.copy(alpha = 0.35f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (project.isHome) ConduitIcons.House else ConduitIcons.Folder,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(size * 0.42f),
        )
    }
}

/** A project's colour: its own hex, else gold for Home and orange for a repo (iOS `V2ProjectTile.color`). */
internal fun projectColor(project: ProjectSummary): Color {
    val hex = project.colorHex?.trim().orEmpty()
    if (hex.isNotEmpty()) parseHexColor(hex)?.let { return it }
    return if (project.isHome) ConduitColors.Accent else Color(0xFFF5A63D)
}

private fun parseHexColor(value: String): Color? {
    val hex = value.removePrefix("#")
    val parsed = hex.toLongOrNull(16) ?: return null
    val argb = when (hex.length) {
        6 -> 0xFF000000L or parsed
        8 -> parsed
        else -> return null
    }
    return Color(argb.toInt())
}

@Composable
private fun ProjectsLoadFailure(onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = tr("Couldn’t Load Projects"),
            color = ConduitColors.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = tr("Hermes didn’t answer. Pull down or try again."),
            color = ConduitColors.TextSecondary,
            fontSize = 15.sp,
        )
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = onRetry) { Text(tr("Try Again")) }
    }
}

@Composable
private fun NoProjects(onNewProject: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = tr("No Projects"),
            color = ConduitColors.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = tr("Projects you make here or in Hermes Desktop show here."),
            color = ConduitColors.TextSecondary,
            fontSize = 15.sp,
        )
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = onNewProject) { Text(tr("New Project")) }
    }
}

/**
 * One project's page: header, the profile filter when two or more profiles
 * have chats here, and each lane as a collapsible folder row with its chats
 * on a thread line (`V2ProjectPage`, V2ProjectPage.swift:168-475).
 */
@Composable
private fun ProjectPageScreen(
    project: ProjectSummary,
    page: ProjectPageState?,
    loading: Boolean,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenChat: (String, String?) -> Unit,
    ownerProfile: String,
    onNewConversation: (profile: String?) -> Unit,
    onRenameSession: (SessionSummary) -> Unit,
    onDeleteSession: (SessionSummary) -> Unit,
) {
    val collapsed = remember(project.id) { mutableStateOf(setOf<String>()) }
    var profileFilter by remember(project.id) { mutableStateOf<String?>(null) }
    val mixed = page?.mixedProfiles.orEmpty()
    val shownFilter = profileFilter?.takeIf { filter -> mixed.any { it.equals(filter, ignoreCase = true) } }
    val lanes = page?.lanes(shownFilter).orEmpty()
    val allSessions = page?.parts.orEmpty().flatMap { it.lanes }.flatMap { it.sessions }
    // New conversation starts in the project's folder; Home has none, so its chat is a plain
    // one, and a folderless project offers none, since the chat wouldn't show in it
    // (iOS `canStartConversation`, V2ProjectPage.swift:72-81).
    val hasFolder = !project.primaryPath.isNullOrBlank()
    val canStartConversation = hasFolder || project.isHome
    // The profiles it can start in: the page's, then each other with this project.
    val newChatProfiles = (listOf(ownerProfile) + page?.parts.orEmpty().map { it.profile })
        .distinctBy { it.lowercase() }
    val newConversationLabel =
        if (!hasFolder && project.isHome) tr("New Chat") else trf("New conversation in %s", project.title)

    ConduitBackdrop {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassCircleButton(contentDescription = tr("Back"), onClick = onBack) {
                    Icon(
                        ConduitIcons.ChevronBack,
                        contentDescription = null,
                        tint = ConduitColors.TextPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = page?.project?.title ?: project.title,
                    color = ConduitColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp, end = 12.dp),
                )
                if (canStartConversation) {
                    NewConversationButton(
                        label = newConversationLabel,
                        profiles = newChatProfiles.takeIf { shownFilter == null && it.size > 1 }.orEmpty(),
                        pageProfile = shownFilter ?: ownerProfile,
                        onStart = onNewConversation,
                        asText = false,
                    )
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            ) {
                item {
                    Row(
                        modifier = Modifier.padding(bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ProjectTile(project = project, size = 56.dp)
                        Spacer(Modifier.width(16.dp))
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = page?.project?.title ?: project.title,
                                color = ConduitColors.TextPrimary,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            project.primaryPath?.takeIf { it.isNotBlank() }?.let { path ->
                                Text(
                                    text = path,
                                    color = ConduitColors.TextPrimary.copy(alpha = 0.58f),
                                    fontSize = 13.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val count = if (page != null) allSessions.size else project.sessionCount
                            Text(
                                text = trf("%s conversations", count),
                                color = ConduitColors.TextSecondary,
                                fontSize = 15.sp,
                            )
                        }
                    }
                }
                if (mixed.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .padding(bottom = 8.dp)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ProfileFilterChip(tr("All"), selected = shownFilter == null) {
                                profileFilter = null
                            }
                            mixed.forEach { profile ->
                                ProfileFilterChip(
                                    label = profileDisplayName(profile),
                                    selected = shownFilter?.equals(profile, ignoreCase = true) == true,
                                ) {
                                    profileFilter = profile
                                }
                            }
                        }
                    }
                }
                when {
                    loading && page == null -> item {
                        Box(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = ConduitColors.TextSecondary,
                                    strokeWidth = 1.5.dp,
                                )
                                Text(tr("Loading conversations…"), color = ConduitColors.TextSecondary)
                            }
                        }
                    }
                    (page == null || page.failed) && lanes.isEmpty() -> item {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = tr("Conversations unavailable"),
                                color = ConduitColors.TextPrimary,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = tr("Couldn't load this project's conversations."),
                                color = ConduitColors.TextSecondary,
                                fontSize = 14.sp,
                            )
                            TextButton(onClick = onRetry) { Text(tr("Try Again")) }
                        }
                    }
                    page != null && lanes.all { it.sessions.isEmpty() } -> item {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = tr("No Conversations"),
                                color = ConduitColors.TextPrimary,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = tr("This project does not have any conversations yet."),
                                color = ConduitColors.TextSecondary,
                                fontSize = 14.sp,
                            )
                            if (canStartConversation) {
                                NewConversationButton(
                                    label = tr("New conversation"),
                                    profiles = newChatProfiles.takeIf { shownFilter == null && it.size > 1 }.orEmpty(),
                                    pageProfile = shownFilter ?: ownerProfile,
                                    onStart = onNewConversation,
                                    asText = true,
                                )
                            }
                        }
                    }
                    else -> lanes.forEach { lane ->
                        val isCollapsed = collapsed.value.contains(lane.id)
                        item(key = "lane-${lane.id}") {
                            LaneHeader(
                                lane = lane,
                                project = project,
                                collapsed = isCollapsed,
                                onClick = {
                                    collapsed.value = if (isCollapsed) {
                                        collapsed.value - lane.id
                                    } else {
                                        collapsed.value + lane.id
                                    }
                                },
                            )
                        }
                        if (!isCollapsed) {
                            items(
                                items = lane.sessions,
                                key = { "row-${lane.id}-${it.id}-${it.updatedAt}" },
                            ) { session ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(IntrinsicSize.Min),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .padding(start = 21.dp)
                                            .fillMaxHeight()
                                            .width(1.5.dp)
                                            .background(ConduitColors.TextPrimary.copy(alpha = 0.16f)),
                                    )
                                    var rowMenu by remember { mutableStateOf(false) }
                                    Box {
                                        SessionRow(
                                            session = session,
                                            done = false,
                                            onClick = { onOpenChat(session.id, session.profile) },
                                            onLongClick = { rowMenu = true },
                                        )
                                        // A chat's touch-and-hold Rename… and Delete on the page
                                        // (iOS `V2ProjectPage` rows, onRename / onDelete).
                                        DropdownMenu(expanded = rowMenu, onDismissRequest = { rowMenu = false }) {
                                            DropdownMenuItem(
                                                text = { Text(tr("Rename…")) },
                                                leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                                                onClick = { rowMenu = false; onRenameSession(session) },
                                            )
                                            DropdownMenuItem(
                                                text = { Text(tr("Delete"), color = DestructiveRed) },
                                                leadingIcon = {
                                                    Icon(Icons.Filled.Delete, contentDescription = null, tint = DestructiveRed)
                                                },
                                                onClick = { rowMenu = false; onDeleteSession(session) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}

/**
 * New conversation (iOS `newConversationButton`, V2ProjectPage.swift:540-570):
 * one tap starts it in the page's profile; with two or more profiles that
 * have this project, a menu asks which. [asText] is the empty page's button.
 */
@Composable
private fun NewConversationButton(
    label: String,
    profiles: List<String>,
    pageProfile: String,
    onStart: (String?) -> Unit,
    asText: Boolean,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val onClick: () -> Unit = {
        if (profiles.size > 1) {
            menuOpen = true
        } else {
            onStart(pageProfile)
        }
    }
    Box {
        if (asText) {
            TextButton(onClick = onClick) { Text(tr("New conversation")) }
        } else {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clickable(onClick = onClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    ConduitIcons.Compose,
                    contentDescription = label,
                    tint = ConduitColors.Accent,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            profiles.forEach { profile ->
                DropdownMenuItem(
                    text = { Text(profileDisplayName(profile)) },
                    onClick = { menuOpen = false; onStart(profile) },
                )
            }
        }
    }
}

@Composable
private fun LaneHeader(
    lane: ProjectSessionLane,
    project: ProjectSummary,
    collapsed: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            ConduitIcons.ChevronRight,
            contentDescription = null,
            tint = ConduitColors.TextSecondary,
            modifier = Modifier
                .size(11.dp)
                .rotate(if (collapsed) 0f else 90f),
        )
        Icon(
            ConduitIcons.Folder,
            contentDescription = null,
            tint = projectColor(project),
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = tr(lane.title),
            color = ConduitColors.TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        lanePath(lane, project)?.let { path ->
            Text(
                text = path,
                color = ConduitColors.TextPrimary.copy(alpha = 0.45f),
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.weight(1f))
        Text(
            text = lane.sessions.size.toString(),
            color = ConduitColors.TextSecondary,
            fontSize = 13.sp,
        )
    }
}

/** The lane's folder relative to the project's when it sits inside it (iOS `lanePath`). */
private fun lanePath(lane: ProjectSessionLane, project: ProjectSummary): String? {
    val raw = lane.path?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val root = project.primaryPath?.trim()?.takeIf { it.isNotEmpty() } ?: return raw
    val prefix = if (root.endsWith("/")) root else "$root/"
    return if (raw.startsWith(prefix)) raw.removePrefix(prefix) else raw
}

@Composable
private fun ProfileFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .heightIn(min = 32.dp)
            .background(
                if (selected) ConduitColors.Accent.copy(alpha = 0.16f) else Color.Transparent,
                RoundedCornerShape(16.dp),
            )
            .border(
                1.dp,
                if (selected) Color.Transparent else ConduitColors.overlay(0.14f),
                RoundedCornerShape(16.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = tr(label),
            color = if (selected) ConduitColors.TextPrimary else ConduitColors.TextSecondary,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}
