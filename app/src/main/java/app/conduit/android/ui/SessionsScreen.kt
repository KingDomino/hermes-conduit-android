package app.conduit.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.conduit.android.data.SessionsFilter
import app.conduit.android.net.SocketState
import app.conduit.android.proto.SessionSummary
import app.conduit.android.ui.theme.ConduitBackdrop
import app.conduit.android.ui.theme.ConduitColors
import java.util.Calendar

// Icon mappings (iOS SF Symbols → Material Symbols, material-icons-extended):
// - magnifyingglass → Icons.Filled.Search
// - bubble.left.and.bubble.right → ConduitIcons.Chat (hand-drawn)
// - gearshape/slider.horizontal.3 → ConduitIcons.Settings
// - square.and.pencil → Icons.Filled.EditNote (New chat button)
// - line.3.horizontal.decrease → Icons.Filled.FilterList (Filter menu)
// - archivebox/trash/pencil/pin/checkmark.circle → SessionActionsMenu's icons

/** Sessions list, laid out like iOS V2ChatsView + V2SessionRow. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionsScreen(
    viewModel: SessionsViewModel,
    onOpenChat: (storedId: String) -> Unit,
    onNewChat: () -> Unit,
    onSignOut: () -> Unit,
    socketState: SocketState = SocketState.Open,
    dashboardUrl: String = "",
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var selectedTab by remember { mutableStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var profileSheetOpen by remember { mutableStateOf(false) }
    val collapsedSections = remember { mutableStateOf(setOf("lastSevenDays", "older")) }
    val profileSheetState = rememberModalBottomSheetState()

    // Chat management (Plan 2, task 2.2)
    var renameTarget by remember { mutableStateOf<SessionSummary?>(null) }
    var deleteTarget by remember { mutableStateOf<SessionSummary?>(null) }
    var reorderOpen by remember { mutableStateOf(false) }

    fun perform(session: SessionSummary, action: SessionAction) {
        when (action) {
            SessionAction.Rename -> renameTarget = session
            SessionAction.Pin, SessionAction.Unpin -> viewModel.togglePin(session)
            SessionAction.ReorderPinned -> reorderOpen = true
            SessionAction.MarkDone -> viewModel.setDone(session, done = true)
            SessionAction.MarkNotDone -> viewModel.setDone(session, done = false)
            SessionAction.Archive -> viewModel.archive(session)
            SessionAction.Delete -> deleteTarget = session
        }
    }

    ConduitBackdrop {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            topBar = {
                if (selectedTab == 0) {
                    TopAppBar(
                        title = {
                            Box {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = ConduitColors.Surface.copy(alpha = 0.9f),
                                    modifier = Modifier.clickable { profileSheetOpen = true },
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Surface(shape = CircleShape, color = ConduitColors.Accent, modifier = Modifier.size(24.dp)) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = state.currentProfile.take(1).uppercase(),
                                                    color = ConduitColors.Background,
                                                    style = MaterialTheme.typography.labelSmall,
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Text(text = state.currentProfile, color = ConduitColors.TextPrimary, style = MaterialTheme.typography.titleSmall)
                                    }
                                }
                            }
                        },
                        actions = {
                            // Top-right toolbar: capsule style with New chat (square.and.pencil → EditNote)
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = ConduitColors.Surface.copy(alpha = 0.9f),
                            ) {
                                IconButton(onClick = onNewChat) {
                                    Icon(Icons.Filled.EditNote, contentDescription = "New chat", tint = ConduitColors.TextPrimary)
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    )
                } else {
                    TopAppBar(
                        title = { Text("Settings", color = ConduitColors.TextPrimary) },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    )
                }
            },
            bottomBar = {
                // Floating rounded capsule tab bar (iOS style)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = ConduitColors.Surface.copy(alpha = 0.85f),
                        shadowElevation = 8.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Chats tab
                            val chatsSelected = selectedTab == 0
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = if (chatsSelected) ConduitColors.Accent.copy(alpha = 0.18f) else Color.Transparent,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(22.dp))
                                    .clickable { selectedTab = 0 }
                                    .padding(vertical = 6.dp, horizontal = 8.dp),
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                ) {
                                    Icon(ConduitIcons.Chat, contentDescription = "Chats", tint = if (chatsSelected) ConduitColors.Accent else ConduitColors.TextSecondary)
                                    Spacer(Modifier.height(2.dp))
                                    Text("Chats", color = if (chatsSelected) ConduitColors.Accent else ConduitColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            // Settings tab
                            val settingsSelected = selectedTab == 1
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = if (settingsSelected) ConduitColors.Accent.copy(alpha = 0.18f) else Color.Transparent,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(22.dp))
                                    .clickable { selectedTab = 1 }
                                    .padding(vertical = 6.dp, horizontal = 8.dp),
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                ) {
                                    Icon(ConduitIcons.Settings, contentDescription = "Settings", tint = if (settingsSelected) ConduitColors.Accent else ConduitColors.TextSecondary)
                                    Spacer(Modifier.height(2.dp))
                                    Text("Settings", color = if (settingsSelected) ConduitColors.Accent else ConduitColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            },
        ) { padding ->
            Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (socketState != SocketState.Open) ConnectionBanner()
                    if (selectedTab == 0) {
                        // Search field: rounded filled capsule with magnifier icon,
                        // placeholder "Search chats"; the filter menu sits at its end.
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search chats", color = ConduitColors.TextSecondary) },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = ConduitColors.TextSecondary) },
                            trailingIcon = {
                                SessionsFilterButton(filter = state.filter, onPick = viewModel::setFilter)
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            shape = RoundedCornerShape(24.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = ConduitColors.Surface.copy(alpha = 0.9f),
                                unfocusedContainerColor = ConduitColors.Surface.copy(alpha = 0.9f),
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                                cursorColor = ConduitColors.Accent,
                                focusedTextColor = ConduitColors.TextPrimary,
                                unfocusedTextColor = ConduitColors.TextPrimary,
                            ),
                        )
                        // A chat change that failed (deleted or archived elsewhere) says so here.
                        state.error?.let { message ->
                            Text(
                                text = message,
                                color = ConduitColors.Attention,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.clearError() }
                                    .padding(horizontal = 20.dp, vertical = 4.dp),
                            )
                        }
                        PullToRefreshBox(
                            isRefreshing = state.refreshing,
                            onRefresh = viewModel::refresh,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            val matches: (SessionSummary) -> Boolean = { s ->
                                if (searchQuery.isBlank()) true
                                else (s.title.contains(searchQuery, ignoreCase = true) ||
                                    (s.preview?.contains(searchQuery, ignoreCase = true) == true))
                            }
                            val pinnedRows = state.pinned.filter(matches)
                            val recentRows = state.recent.filter(matches)
                            if (pinnedRows.isEmpty() && recentRows.isEmpty()) {
                                EmptyState(
                                    if (state.loading) "Loading…"
                                    else filterEmptyState(state.filter, searchQuery.isNotBlank()),
                                )
                            } else {
                                LazyColumn(modifier = Modifier.fillMaxSize()) {
                                    if (pinnedRows.isNotEmpty()) {
                                        item {
                                            SectionHeader(
                                                title = "Pinned",
                                                collapsed = collapsedSections.value.contains("pinned"),
                                                onClick = { collapsedSections.value = collapseToggle(collapsedSections.value, "pinned") },
                                            )
                                        }
                                        if (!collapsedSections.value.contains("pinned")) {
                                            items(items = pinnedRows, key = { it.id }) { session ->
                                                SessionRowWithMenu(
                                                    session = session,
                                                    pinned = true,
                                                    done = session.id in state.doneIds,
                                                    onOpen = { onOpenChat(session.id) },
                                                    onAction = { perform(session, it) },
                                                )
                                            }
                                        }
                                    }
                                    if (state.filter.isProgress) {
                                        // A progress filter lists its rows flat, as iOS flattens the list.
                                        items(items = recentRows, key = { it.id }) { session ->
                                            SessionRowWithMenu(
                                                session = session,
                                                pinned = false,
                                                done = session.id in state.doneIds,
                                                onOpen = { onOpenChat(session.id) },
                                                onAction = { perform(session, it) },
                                            )
                                        }
                                    } else {
                                        val grouped = groupByDay(recentRows)
                                        grouped.forEach { (section, sessions) ->
                                            item {
                                                SectionHeader(
                                                    title = section,
                                                    collapsed = collapsedSections.value.contains(sectionKey(section)),
                                                    onClick = { collapsedSections.value = collapseToggle(collapsedSections.value, sectionKey(section)) },
                                                )
                                            }
                                            if (!collapsedSections.value.contains(sectionKey(section))) {
                                                items(items = sessions, key = { it.id }) { session ->
                                                    SessionRowWithMenu(
                                                        session = session,
                                                        pinned = false,
                                                        done = session.id in state.doneIds,
                                                        onOpen = { onOpenChat(session.id) },
                                                        onAction = { perform(session, it) },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                            item {
                                Text("Dashboard", color = ConduitColors.TextSecondary, style = MaterialTheme.typography.labelLarge)
                                Spacer(Modifier.height(4.dp))
                                Surface(shape = RoundedCornerShape(12.dp), color = ConduitColors.Surface.copy(alpha = 0.9f), modifier = Modifier.fillMaxWidth()) {
                                    Text(text = dashboardUrl, color = ConduitColors.TextPrimary, modifier = Modifier.padding(16.dp))
                                }
                            }
                            item {
                                Spacer(Modifier.height(16.dp))
                                Text("Profile", color = ConduitColors.TextSecondary, style = MaterialTheme.typography.labelLarge)
                                Spacer(Modifier.height(4.dp))
                                Surface(shape = RoundedCornerShape(12.dp), color = ConduitColors.Surface.copy(alpha = 0.9f), modifier = Modifier.fillMaxWidth()) {
                                    Text(text = state.currentProfile, color = ConduitColors.TextPrimary, modifier = Modifier.padding(16.dp))
                                }
                            }
                            item {
                                Spacer(Modifier.height(16.dp))
                                TextButton(onClick = onSignOut) {
                                    Text("Sign out", color = ConduitColors.Attention)
                                }
                            }
                        }
                    }
                }
                if (profileSheetOpen) {
                    ModalBottomSheet(onDismissRequest = { profileSheetOpen = false }, sheetState = profileSheetState) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Profiles", color = ConduitColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(8.dp))
                            state.profiles.forEach { profile ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (profile == state.currentProfile) ConduitColors.Accent.copy(alpha = 0.15f) else ConduitColors.Surface,
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        profileSheetOpen = false
                                        viewModel.switchProfile(profile)
                                    }.padding(vertical = 4.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(12.dp),
                                    ) {
                                        Surface(shape = CircleShape, color = ConduitColors.Accent, modifier = Modifier.size(32.dp)) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(profile.take(1).uppercase(), color = ConduitColors.Background)
                                            }
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Text(profile, color = ConduitColors.TextPrimary)
                                        if (profile == state.currentProfile) {
                                            Spacer(Modifier.weight(1f))
                                            Text("✓", color = ConduitColors.Accent)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Rename (iOS RenameSheet.conversation)
    renameTarget?.let { session ->
        RenameSessionDialog(
            initialTitle = session.title,
            onDismiss = { renameTarget = null },
            onRename = { title ->
                renameTarget = null
                viewModel.rename(session, title)
            },
        )
    }

    // Delete confirmation (iOS "Delete conversation?")
    deleteTarget?.let { session ->
        DeleteSessionDialog(
            onDismiss = { deleteTarget = null },
            onDelete = {
                deleteTarget = null
                viewModel.delete(session)
            },
        )
    }

    if (reorderOpen) {
        ReorderPinnedSheet(
            pinned = state.pinnedAll,
            onMove = viewModel::movePinned,
            onDismiss = { reorderOpen = false },
        )
    }
}

/** A row, with its touch-and-hold menu (iOS V2SessionActions). */
@Composable
private fun SessionRowWithMenu(
    session: SessionSummary,
    pinned: Boolean,
    done: Boolean,
    onOpen: () -> Unit,
    onAction: (SessionAction) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box {
        SessionRow(
            session = session,
            done = done,
            onClick = onOpen,
            onLongClick = { menuOpen = true },
        )
        SessionActionsMenu(
            expanded = menuOpen,
            onDismiss = { menuOpen = false },
            pinned = pinned,
            done = done,
            onAction = onAction,
        )
    }
}

/** A collapsible section header ("Today ▾" style, iOS `sectionHeader`). */
@Composable
private fun SectionHeader(title: String, collapsed: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            text = if (collapsed) "$title ▸" else "$title ▾",
            color = ConduitColors.TextSecondary,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        )
    }
}

private fun collapseToggle(current: Set<String>, key: String): Set<String> =
    if (current.contains(key)) current - key else current + key

@Composable
private fun SessionRow(
    session: SessionSummary,
    done: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    // iOS V2SessionRow style: leading round chat bubble icon, bold title + time right,
    // preview line, thin separators inset. A Done chat is dimmed, with a check before
    // the time (`Conduit/Views/V2/V2SessionRow.swift:259-266`).
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = CircleShape,
                color = ConduitColors.Accent.copy(alpha = 0.16f),
                modifier = Modifier.size(38.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        ConduitIcons.Chat,
                        contentDescription = null,
                        tint = ConduitColors.Accent.copy(alpha = if (done) 0.5f else 1f),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = session.title.ifBlank { "Untitled" },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = ConduitColors.TextPrimary.copy(alpha = if (done) 0.5f else 1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (done) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = ConduitColors.Success,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    session.updatedAt?.let {
                        Text(text = relativeTime(it), style = MaterialTheme.typography.labelSmall, color = ConduitColors.TextSecondary)
                    }
                }
                session.preview?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = ConduitColors.TextSecondary.copy(alpha = if (done) 0.35f else 1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        // thin separator inset like iOS
        Box(
            modifier = Modifier
                .padding(start = 66.dp)
                .fillMaxWidth()
                .height(0.5.dp)
                .background(ConduitColors.TextTertiary.copy(alpha = 0.5f)),
        )
    }
}

fun daySectionLabel(epochSeconds: Double, nowMillis: Long): String {
    val cal = Calendar.getInstance()
    cal.timeInMillis = nowMillis
    val todayStart = cal.clone() as Calendar
    todayStart.set(Calendar.HOUR_OF_DAY, 0); todayStart.set(Calendar.MINUTE, 0); todayStart.set(Calendar.SECOND, 0); todayStart.set(Calendar.MILLISECOND, 0)
    val startOfYesterday = (todayStart.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    val startOfWeek = (todayStart.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -6) }
    val dateMs = (if (epochSeconds > 1e12) epochSeconds / 1000.0 else epochSeconds) * 1000.0
    return when {
        dateMs >= todayStart.timeInMillis -> "Today"
        dateMs >= startOfYesterday.timeInMillis -> "Yesterday"
        dateMs >= startOfWeek.timeInMillis -> "Last 7 days"
        else -> "Older"
    }
}

private fun groupByDay(sessions: List<SessionSummary>): List<Pair<String, List<SessionSummary>>> {
    val now = Calendar.getInstance()
    val order = listOf("Today", "Yesterday", "Last 7 days", "Older")
    val buckets = linkedMapOf<String, MutableList<SessionSummary>>()
    order.forEach { buckets[it] = mutableListOf() }
    sessions.forEach { s ->
        val epoch = s.updatedAt ?: 0.0
        val label = daySectionLabel(epoch, now.timeInMillis)
        buckets.getOrPut(label) { mutableListOf() }.add(s)
    }
    return order.mapNotNull { k -> buckets[k]?.takeIf { it.isNotEmpty() }?.let { k to it } }
}

private fun sectionKey(label: String): String = when (label) {
    "Today" -> "today"
    "Yesterday" -> "yesterday"
    "Last 7 days" -> "lastSevenDays"
    else -> "older"
}

private fun relativeTime(epochSeconds: Double): String {
    val now = System.currentTimeMillis()
    val then = (if (epochSeconds > 1e12) epochSeconds else epochSeconds * 1000.0).toLong()
    val diff = (now - then).coerceAtLeast(0)
    val min = diff / 60000
    return when {
        min < 1 -> "now"
        min < 60 -> "${min}m"
        min < 1440 -> "${min / 60}h"
        else -> "${min / 1440}d"
    }
}
