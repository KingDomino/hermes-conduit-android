package app.conduit.android.ui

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import java.util.Calendar
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.conduit.android.net.SocketState
import app.conduit.android.proto.SessionSummary
import app.conduit.android.ui.theme.ConduitColors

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

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = ConduitColors.Background,
        topBar = {
            if (selectedTab == 0) {
                TopAppBar(
                    title = {
                        Box {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = ConduitColors.Surface,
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
                        IconButton(onClick = onNewChat) {
                            Icon(ConduitIcons.Add, contentDescription = "New chat", tint = ConduitColors.TextPrimary)
                        }
                    },
                    colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                        containerColor = ConduitColors.Background,
                    ),
                )
            } else {
                TopAppBar(
                    title = { Text("Settings", color = ConduitColors.TextPrimary) },
                    colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = ConduitColors.Background),
                )
            }
        },
        bottomBar = {
            NavigationBar(containerColor = ConduitColors.Surface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(ConduitIcons.Chat, contentDescription = "Chats") },
                    label = { Text("Chats") },
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(ConduitIcons.Settings, contentDescription = "Settings") },
                    label = { Text("Settings") },
                )
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (socketState != SocketState.Open) ConnectionBanner()
            if (selectedTab == 0) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search chats", color = ConduitColors.TextSecondary) },
                    leadingIcon = { Icon(ConduitIcons.Search, contentDescription = null, tint = ConduitColors.TextSecondary) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(12.dp),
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
                        EmptyState(if (state.loading) "Loading…" else "No chats yet. Tap + to start.")
                    } else {
                        val grouped = groupByDay(filtered)
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            grouped.forEach { (section, sessions) ->
                                item {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                val cur = collapsedSections.value
                                                collapsedSections.value = if (cur.contains(sectionKey(section))) cur - sectionKey(section) else cur + sectionKey(section)
                                            }
                                            .padding(horizontal = 16.dp, vertical = 8.dp),
                                    ) {
                                        Text(
                                            text = if (collapsedSections.value.contains(sectionKey(section))) "▸" else "▾",
                                            color = ConduitColors.TextSecondary,
                                            style = MaterialTheme.typography.labelLarge,
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = section,
                                            color = ConduitColors.TextSecondary,
                                            style = MaterialTheme.typography.labelLarge,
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
                        Surface(shape = RoundedCornerShape(12.dp), color = ConduitColors.Surface, modifier = Modifier.fillMaxWidth()) {
                            Text(text = dashboardUrl, color = ConduitColors.TextPrimary, modifier = Modifier.padding(16.dp))
                        }
                    }
                    item {
                        Spacer(Modifier.height(16.dp))
                        Text("Profile", color = ConduitColors.TextSecondary, style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.height(4.dp))
                        Surface(shape = RoundedCornerShape(12.dp), color = ConduitColors.Surface, modifier = Modifier.fillMaxWidth()) {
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

@Composable
private fun SessionRow(session: SessionSummary, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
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
                    style = MaterialTheme.typography.titleSmall,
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
}

private fun dateSectionLabel(epoch: Double, now: Calendar): String {
    val todayStart = now.clone() as Calendar
    todayStart.set(Calendar.HOUR_OF_DAY, 0); todayStart.set(Calendar.MINUTE, 0); todayStart.set(Calendar.SECOND, 0); todayStart.set(Calendar.MILLISECOND, 0)
    val startOfYesterday = (todayStart.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    val startOfWeek = (todayStart.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -6) }
    val dateMs = (if (epoch > 1e12) epoch / 1000.0 else epoch) * 1000.0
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
        val label = dateSectionLabel(epoch, now)
        buckets.getOrPut(label) { mutableListOf() }.add(s)
    }
    return order.mapNotNull { label -> buckets[label]?.takeIf { it.isNotEmpty() }?.let { label to it } }
}

// Exposed for JVM tests.
fun daySectionLabel(epochSeconds: Double, nowMillis: Long): String {
    val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
    return dateSectionLabel(epochSeconds, cal)
}

fun relativeTime(epoch: Double): String {
    val nowSec = System.currentTimeMillis() / 1000.0
    val secs = if (epoch > 1e12) epoch / 1000.0 else epoch
    val diff = (nowSec - secs).coerceAtLeast(0.0)
    return when {
        diff < 60 -> "now"
        diff < 3600 -> "${(diff / 60).toInt()}m"
        diff < 86400 -> "${(diff / 3600).toInt()}h"
        diff < 604800 -> "${(diff / 86400).toInt()}d"
        else -> "${(diff / 604800).toInt()}w"
    }
}

private fun sectionKey(section: String): String = when (section) {
    "Today" -> "today"
    "Yesterday" -> "yesterday"
    "Last 7 days" -> "lastSevenDays"
    "Older" -> "older"
    else -> section
}
