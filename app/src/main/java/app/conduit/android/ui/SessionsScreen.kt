package app.conduit.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.conduit.android.net.SocketState
import app.conduit.android.proto.SessionSummary

/** Sessions list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionsScreen(
    viewModel: SessionsViewModel,
    onOpenChat: (storedId: String) -> Unit,
    onNewChat: () -> Unit,
    onSignOut: () -> Unit,
    socketState: SocketState = SocketState.Open,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        modifier = Modifier.fillMaxSize().safeDrawingPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Conduit") },
                actions = {
                    // profile dropdown
                    var menuOpen by remember { mutableStateOf(false) }
                    Box {
                        TextButton(onClick = { menuOpen = true }) { Text(state.currentProfile) }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            state.profiles.forEach { profile ->
                                DropdownMenuItem(
                                    text = { Text(profile) },
                                    onClick = { menuOpen = false; viewModel.switchProfile(profile) },
                                )
                            }
                        }
                    }
                    IconButton(onClick = { viewModel.refresh() }) {
                        Icon(ConduitIcons.Refresh, contentDescription = "Refresh")
                    }
                    // overflow sign out
                    var overflowOpen by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { overflowOpen = true }) {
                            Icon(ConduitIcons.MoreVert, contentDescription = "More options")
                        }
                        DropdownMenu(expanded = overflowOpen, onDismissRequest = { overflowOpen = false }) {
                            DropdownMenuItem(text = { Text("Sign out") }, onClick = { overflowOpen = false; onSignOut() })
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            // FAB "New chat"
            FloatingActionButton(onClick = onNewChat) {
                Icon(ConduitIcons.Add, contentDescription = "New chat")
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (socketState != SocketState.Open) ConnectionBanner()
            PullToRefreshBox(
                isRefreshing = state.refreshing,
                onRefresh = viewModel::refresh,
                modifier = Modifier.fillMaxSize(),
            ) {
                if (state.sessions.isEmpty()) {
                    EmptyState(if (state.loading) "Loading…" else "No chats yet. Tap + to start.")
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        // rows use SessionSummary.id (the STORED id)
                        items(items = state.sessions, key = { it.id }) { session ->
                            SessionRow(session, onClick = { onOpenChat(session.id) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionRow(session: SessionSummary, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = session.title.ifBlank { "Untitled" },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            session.updatedAt?.let {
                Text(text = relativeTime(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        session.preview?.takeIf { it.isNotBlank() }?.let {
            Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Relative time. `updatedAt` is epoch seconds (or ms); render coarse. */
fun relativeTime(epoch: Double): String {
    val nowSec = System.currentTimeMillis() / 1000.0
    val secs = epoch.let { if (it > 1e12) it / 1000.0 else it }
    val diff = (nowSec - secs).coerceAtLeast(0.0)
    return when {
        diff < 60 -> "now"
        diff < 3600 -> "${(diff / 60).toInt()}m"
        diff < 86400 -> "${(diff / 3600).toInt()}h"
        diff < 604800 -> "${(diff / 86400).toInt()}d"
        else -> "${(diff / 604800).toInt()}w"
    }
}
