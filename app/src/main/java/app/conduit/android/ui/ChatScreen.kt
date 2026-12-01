package app.conduit.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import app.conduit.android.ui.theme.ConduitColors

/** Chat screen, laid out like iOS V2TopBar + V2ConversationScreen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    title: String = "Chat",
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val composer by viewModel.composer.collectAsStateWithLifecycle()
    val socketState by viewModel.socketState.collectAsStateWithLifecycle()

    var menuOpen by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = ConduitColors.Background,
        topBar = {
            TopAppBar(
                title = {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = ConduitColors.Surface,
                        modifier = Modifier.fillMaxWidth(0.7f),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = title,
                                color = ConduitColors.TextPrimary,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Hermes",
                                color = ConduitColors.TextSecondary,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(ConduitIcons.ArrowBack, contentDescription = "Back", tint = ConduitColors.TextPrimary)
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(ConduitIcons.MoreVert, contentDescription = "Options", tint = ConduitColors.TextPrimary)
                        }
                        Surface(
                            shape = CircleShape,
                            color = if (socketState == SocketState.Open) ConduitColors.Success else ConduitColors.Attention,
                            modifier = Modifier
                                .size(8.dp)
                                .align(Alignment.TopEnd)
                                .padding(top = 10.dp, end = 10.dp),
                        ) {}
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text("Refresh") }, onClick = { menuOpen = false })
                        }
                    }
                },
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = ConduitColors.Background),
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (socketState != SocketState.Open) ConnectionBanner()

            val listState = rememberLazyListState()
            val atBottom by remember {
                derivedStateOf {
                    val info = listState.layoutInfo
                    info.totalItemsCount == 0 || (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= info.totalItemsCount - 1
                }
            }
            var wasAtBottom by remember { mutableStateOf(true) }
            LaunchedEffect(atBottom) { wasAtBottom = atBottom }
            LaunchedEffect(state.messages) {
                if (state.messages.isEmpty()) return@LaunchedEffect
                if (wasAtBottom) listState.scrollToItem(state.messages.lastIndex)
                else {
                    val idx = listState.firstVisibleItemIndex
                    listState.scrollToItem(idx.coerceAtLeast(0))
                }
                wasAtBottom = atBottom
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (state.messages.isEmpty()) {
                    EmptyState("No messages yet. Say hello.")
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        items(items = state.messages, key = { it.id }) { msg -> MessageItem(msg) }
                    }
                }
            }

            state.approval?.let { approval ->
                ApprovalCard(approval = approval, onChoice = viewModel::answerApproval, modifier = Modifier.padding(horizontal = 12.dp))
            }

            state.error?.let { err ->
                Text(
                    text = err,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }

            Composer(
                text = composer,
                busy = state.busy,
                placeholder = "Message $title…",
                onTextChange = viewModel::onComposerChange,
                onSend = { viewModel.sendComposer() },
                onStop = viewModel::stop,
            )
        }
    }
}

@Composable
private fun Composer(
    text: String,
    busy: Boolean,
    placeholder: String,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    Surface(color = ConduitColors.Surface, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Surface(shape = CircleShape, color = ConduitColors.SurfaceVariant, modifier = Modifier.size(40.dp)) {
                IconButton(onClick = { }) {
                    Icon(ConduitIcons.Add, contentDescription = "Add", tint = ConduitColors.TextPrimary)
                }
            }
            Spacer(Modifier.width(8.dp))
            Surface(shape = RoundedCornerShape(24.dp), color = ConduitColors.SurfaceVariant, modifier = Modifier.weight(1f)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = onTextChange,
                    placeholder = { Text(placeholder, color = ConduitColors.TextSecondary) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 6,
                )
            }
            Spacer(Modifier.width(8.dp))
            if (busy) {
                IconButton(onClick = onStop) {
                    Icon(ConduitIcons.Stop, contentDescription = "Stop", tint = ConduitColors.TextPrimary)
                }
            } else {
                IconButton(onClick = onSend, enabled = text.isNotBlank()) {
                    Icon(ConduitIcons.Send, contentDescription = "Send", tint = ConduitColors.Accent)
                }
            }
        }
    }
}

@Composable
fun ConnectionBanner() {
    Surface(color = ConduitColors.Attention.copy(alpha = 0.2f), modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "Reconnecting…",
            color = ConduitColors.TextPrimary,
            modifier = Modifier.padding(8.dp),
        )
    }
}

@Composable
fun EmptyState(text: String) {
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text = text, color = ConduitColors.TextSecondary)
    }
}