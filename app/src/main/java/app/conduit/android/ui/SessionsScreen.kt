package app.conduit.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.conduit.android.data.SessionsFilter
import app.conduit.android.net.SocketState
import app.conduit.android.proto.SessionSummary
import app.conduit.android.ui.theme.ConduitBackdrop
import app.conduit.android.ui.theme.ConduitColors
import java.util.Calendar

/**
 * Sessions list, copied from iOS V2: the profile strip and its trailing
 * capsule of controls (`V2TopBar.swift:17-117`), the search field, the day
 * sections (`V2ChatsView.swift:2491`), the row (`V2SessionRow.swift:190-300`)
 * and the four tabs with the gold voice circle (`V2Shell.swift:1314`).
 */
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
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                when (selectedTab) {
                    0 -> ChatsHeader(
                        profile = state.currentProfile,
                        onProfile = { profileSheetOpen = true },
                        filter = state.filter,
                        onFilter = viewModel::setFilter,
                        onNewChat = onNewChat,
                    )
                    else -> SimpleHeader(title = tabTitle(selectedTab))
                }

                if (socketState != SocketState.Open) ConnectionBanner()

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (selectedTab) {
                        0 -> ChatsTab(
                            state = state,
                            searchQuery = searchQuery,
                            onSearch = { searchQuery = it },
                            collapsedSections = collapsedSections.value,
                            onToggleSection = { key ->
                                collapsedSections.value = collapseToggle(collapsedSections.value, key)
                            },
                            onOpenChat = onOpenChat,
                            onAction = ::perform,
                            onRefresh = viewModel::refresh,
                            onClearError = viewModel::clearError,
                        )
                        1, 2 -> EmptyState(ComingSoon.MESSAGE)
                        else -> SettingsTab(
                            state = state,
                            dashboardUrl = dashboardUrl,
                            onSignOut = onSignOut,
                        )
                    }
                }

                BottomTabBar(
                    selectedTab = selectedTab,
                    onSelect = { selectedTab = it },
                    onVoice = { comingSoon() },
                )
            }
            ComingSoonHost()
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

private fun tabTitle(tab: Int): String = when (tab) {
    1 -> "Tasks"
    2 -> "Bots"
    else -> "Settings"
}

/** A header title for the tabs iOS keeps when no profile strip is needed. */
@Composable
private fun SimpleHeader(title: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .height(44.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(title, color = ConduitColors.TextPrimary, style = MaterialTheme.typography.titleLarge)
    }
}

/**
 * The Chats bar: the selected profile's glass chip, then the trailing capsule
 * with Folder, grid, Filter and New chat (iOS `V2TopBar` + `V2SessionsBarControls`).
 */
@Composable
private fun ChatsHeader(
    profile: String,
    onProfile: () -> Unit,
    filter: SessionsFilter,
    onFilter: (SessionsFilter) -> Unit,
    onNewChat: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .background(Color.White.copy(alpha = 0.07f), RoundedCornerShape(20.dp))
                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(20.dp))
                .clickable(onClick = onProfile)
                .padding(start = 3.dp, end = 12.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .background(ConduitColors.Surface, CircleShape)
                    .border(1.5.dp, ConduitColors.Accent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = profile.take(1).uppercase(),
                    color = ConduitColors.Accent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = profile,
                color = ConduitColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
        Spacer(Modifier.weight(1f))
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color.White.copy(alpha = 0.07f),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
        ) {
            Row(modifier = Modifier.padding(horizontal = 2.dp)) {
                HeaderIconButton(Icons.Filled.Folder, "Folders") { comingSoon() }
                HeaderIconButton(Icons.Filled.GridView, "Projects") { comingSoon() }
                HeaderFilterButton(filter = filter, onFilter = onFilter)
                HeaderIconButton(Icons.Filled.EditNote, "New chat", onClick = onNewChat)
            }
        }
    }
}

@Composable
private fun HeaderIconButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = ConduitColors.TextPrimary, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun HeaderFilterButton(filter: SessionsFilter, onFilter: (SessionsFilter) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            modifier = Modifier
                .size(44.dp)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { open = true },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                androidx.compose.material.icons.Icons.Filled.FilterList,
                contentDescription = "Filter",
                tint = if (filter == SessionsFilter.All) ConduitColors.TextPrimary else ConduitColors.Accent,
                modifier = Modifier.size(19.dp),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SessionsFilter.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    trailingIcon = {
                        if (option == filter) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = ConduitColors.Accent)
                        }
                    },
                    onClick = { open = false; onFilter(option) },
                )
            }
        }
    }
}

/** The search field and the list, as V2ChatsView draws them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatsTab(
    state: app.conduit.android.ui.SessionsUiState,
    searchQuery: String,
    onSearch: (String) -> Unit,
    collapsedSections: Set<String>,
    onToggleSection: (String) -> Unit,
    onOpenChat: (String) -> Unit,
    onAction: (SessionSummary, SessionAction) -> Unit,
    onRefresh: () -> Unit,
    onClearError: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .background(ConduitColors.Surface.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(24.dp))
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                ConduitIcons.Search,
                contentDescription = null,
                tint = ConduitColors.TextSecondary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = searchQuery,
                onValueChange = onSearch,
                modifier = Modifier.weight(1f),
                singleLine = true,
                textStyle = TextStyle(color = ConduitColors.TextPrimary, fontSize = 16.sp),
                decorationBox = { inner ->
                    Box {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Search ${ChatViewModel.AGENT_NAME}",
                                color = ConduitColors.TextSecondary,
                                fontSize = 16.sp,
                            )
                        }
                        inner()
                    }
                },
            )
        }

        state.error?.let { message ->
            Text(
                text = message,
                color = ConduitColors.Attention,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onClearError)
                    .padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }

        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = onRefresh,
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
                                collapsed = collapsedSections.contains("pinned"),
                                onClick = { onToggleSection("pinned") },
                            )
                        }
                        if (!collapsedSections.contains("pinned")) {
                            items(items = pinnedRows, key = { it.id }) { session ->
                                SessionRowWithMenu(
                                    session = session,
                                    pinned = true,
                                    done = session.id in state.doneIds,
                                    onOpen = { onOpenChat(session.id) },
                                    onAction = { onAction(session, it) },
                                )
                            }
                        }
                    }
                    if (state.filter.isProgress) {
                        items(items = recentRows, key = { it.id }) { session ->
                            SessionRowWithMenu(
                                session = session,
                                pinned = false,
                                done = session.id in state.doneIds,
                                onOpen = { onOpenChat(session.id) },
                                onAction = { onAction(session, it) },
                            )
                        }
                    } else {
                        val grouped = groupByDay(recentRows)
                        grouped.forEach { (section, sessions) ->
                            item {
                                SectionHeader(
                                    title = section,
                                    collapsed = collapsedSections.contains(sectionKey(section)),
                                    onClick = { onToggleSection(sectionKey(section)) },
                                )
                            }
                            if (!collapsedSections.contains(sectionKey(section))) {
                                items(items = sessions, key = { it.id }) { session ->
                                    SessionRowWithMenu(
                                        session = session,
                                        pinned = false,
                                        done = session.id in state.doneIds,
                                        onOpen = { onOpenChat(session.id) },
                                        onAction = { onAction(session, it) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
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

/** A collapsible section header ("Today ▾", iOS `sectionHeader`, V2ChatsView.swift:2491). */
@Composable
private fun SectionHeader(title: String, collapsed: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Text(
            text = title,
            color = ConduitColors.TextSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = if (collapsed) "▸" else "▾",
            color = ConduitColors.TextSecondary,
            fontSize = 12.sp,
        )
    }
}

private fun collapseToggle(current: Set<String>, key: String): Set<String> =
    if (current.contains(key)) current - key else current + key

/**
 * One chat row, copied from iOS `V2SessionRow` (V2SessionRow.swift:190-300):
 * 38 pt round source icon, a semibold title with the time at the end, a
 * one-line preview, 13 pt above and below, a 0.5 pt hairline inset to the
 * title's start (66 pt).
 */
@Composable
private fun SessionRow(
    session: SessionSummary,
    done: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 13.dp, bottom = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .background(ConduitColors.TextSecondary.copy(alpha = 0.16f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    ConduitIcons.Chat,
                    contentDescription = null,
                    tint = ConduitColors.TextSecondary.copy(alpha = if (done) 0.5f else 1f),
                    modifier = Modifier.size(19.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = session.title.ifBlank { "Untitled" },
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ConduitColors.TextPrimary.copy(alpha = if (done) 0.5f else 1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (done) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = ConduitColors.Success,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                    session.updatedAt?.let {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = relativeTime(it),
                            color = ConduitColors.TextPrimary.copy(alpha = 0.45f),
                            fontSize = 13.sp,
                            maxLines = 1,
                        )
                    }
                }
                session.preview?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = it,
                        color = ConduitColors.TextPrimary.copy(alpha = if (done) 0.35f else 0.5f),
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .padding(start = 66.dp)
                .fillMaxWidth()
                .height(0.5.dp)
                .background(ConduitColors.TextPrimary.copy(alpha = 0.14f)),
        )
    }
}

/** The four tabs over one glass capsule, with the gold voice circle beside them. */
@Composable
private fun BottomTabBar(selectedTab: Int, onSelect: (Int) -> Unit, onVoice: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = Color.White.copy(alpha = 0.07f),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
            modifier = Modifier.weight(1f),
            shadowElevation = 6.dp,
        ) {
            Row(modifier = Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                TabItem("Chats", ConduitIcons.Chat, selectedTab == 0) { onSelect(0) }
                TabItem("Tasks", Icons.Filled.Checklist, selectedTab == 1) { onSelect(1) }
                TabItem("Bots", Icons.Filled.People, selectedTab == 2) { onSelect(2) }
                TabItem("Settings", Icons.Filled.Tune, selectedTab == 3) { onSelect(3) }
            }
        }
        Spacer(Modifier.width(10.dp))
        VoiceButton(onClick = onVoice)
    }
}

@Composable
private fun RowScope.TabItem(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .weight(1f)
            .background(
                if (selected) Color.White.copy(alpha = 0.10f) else Color.Transparent,
                RoundedCornerShape(22.dp),
            )
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (selected) ConduitColors.Accent else ConduitColors.TextSecondary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            color = if (selected) ConduitColors.Accent else ConduitColors.TextSecondary,
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun SettingsTab(
    state: app.conduit.android.ui.SessionsUiState,
    dashboardUrl: String,
    onSignOut: () -> Unit,
) {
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
