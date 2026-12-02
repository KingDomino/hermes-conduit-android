package app.conduit.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import app.conduit.android.net.SocketState
import app.conduit.android.proto.SessionSummary
import app.conduit.android.ui.theme.ConduitBackdrop
import app.conduit.android.ui.theme.ConduitColors
import java.util.Calendar

// Icon mappings (iOS SF Symbols → Material Symbols, material-icons-extended):
// - magnifyingglass → Icons.Filled.Search
// - bubble.left.and.bubble.right → ConduitIcons.Chat (hand-drawn) / could use Icons.AutoMirrored.Filled.ChatBubbleOutline
// - gearshape/slider.horizontal.3 → ConduitIcons.Settings (hand-drawn) / Icons.Filled.Settings or Icons.Filled.Tune
// - square.and.pencil → Icons.Filled.EditNote (New chat button)
// - folder → Icons.Filled.Folder (not used yet)
// - square.grid.2x2 → Icons.Filled.GridView (not used yet)
// - line.3.horizontal.decrease → Icons.Filled.FilterList (not used yet)
// - doc.on.doc → Icons.Filled.ContentCopy (used in MessageItem)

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
                        // Search field: rounded filled capsule with magnifier icon, placeholder "Search chats"
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search chats", color = ConduitColors.TextSecondary) },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = ConduitColors.TextSecondary) },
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
                        PullToRefreshBox(
                            isRefreshing = state.refreshing,
                            onRefresh = viewModel::refresh,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            val filtered = state.sessions.filter { s ->
                                if (searchQuery.isBlank()) true
                                else (s.title.contains(searchQuery, ignoreCase = true) ||
                                    (s.preview?.contains(searchQuery, ignoreCase = true) == true))
                            }
                            if (filtered.isEmpty()) {
                                EmptyState(if (state.loading) "Loading…" else "No Sessions\nSessions will appear here once created.")
                            } else {
                                val grouped = groupByDay(filtered)
                                LazyColumn(modifier = Modifier.fillMaxSize()) {
                                    grouped.forEach { (section, sessions) ->
                                        item {
                                            // Section header: "Today ▾" style
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        val cur = collapsedSections.value
                                                        collapsedSections.value = if (cur.contains(sectionKey(section))) cur - sectionKey(section) else cur + sectionKey(section)
                                                    }
                                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                            ) {
                                                Text(
                                                    text = if (collapsedSections.value.contains(sectionKey(section))) "$section ▸" else "$section ▾",
                                                    color = ConduitColors.TextSecondary,
                                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                                )
                                            }
                                        }
                                        if (!collapsedSections.value.contains(sectionKey(section))) {
                                            items(items = sessions, key = { it.id }) { session ->
                                                SessionRow(session, onClick = { onOpenChat(session.id) })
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
}

@Composable
private fun SessionRow(session: SessionSummary, onClick: () -> Unit) {
    // iOS V2SessionRow style: leading round chat bubble icon, bold title + time right, preview line, thin separators inset
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(shape = CircleShape, color = ConduitColors.Accent.copy(alpha = 0.16f), modifier = Modifier.size(38.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(ConduitIcons.Chat, contentDescription = null, tint = ConduitColors.Accent, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = session.title.ifBlank { "Untitled" },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = ConduitColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    session.updatedAt?.let {
                        Text(text = relativeTime(it), style = MaterialTheme.typography.labelSmall, color = ConduitColors.TextSecondary)
                    }
                }
                session.preview?.takeIf { it.isNotBlank() }?.let {
                    Text(text = it, style = MaterialTheme.typography.bodySmall, color = ConduitColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

// ... (rest of helper functions: dateSectionLabel, groupByDay, sectionKey, relativeTime unchanged)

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
