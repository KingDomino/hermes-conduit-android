package app.conduit.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.conduit.android.data.ChatReducer
import app.conduit.android.net.SocketState
import app.conduit.android.ui.theme.ConduitBackdrop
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
    val slashSuggestions by viewModel.slashSuggestions.collectAsStateWithLifecycle()
    val chatTitle by viewModel.title.collectAsStateWithLifecycle()
    val pinned by viewModel.pinned.collectAsStateWithLifecycle()
    val done by viewModel.done.collectAsStateWithLifecycle()
    val closed by viewModel.closed.collectAsStateWithLifecycle()

    var menuOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }

    // Archived or deleted: the chat is gone, back to the list.
    LaunchedEffect(closed) { if (closed) onBack() }

    val shownTitle = chatTitle?.takeIf { it.isNotBlank() } ?: title

    ConduitBackdrop {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = {
                        // Centered title capsule
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = ConduitColors.Surface.copy(alpha = 0.9f),
                                modifier = Modifier.fillMaxWidth(0.7f),
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = shownTitle,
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
                        }
                    },
                    navigationIcon = {
                        // Back circle button
                        IconButton(onClick = onBack) {
                            Surface(shape = CircleShape, color = ConduitColors.Surface.copy(alpha = 0.9f), modifier = Modifier.size(36.dp)) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(ConduitIcons.ArrowBack, contentDescription = "Back", tint = ConduitColors.TextPrimary)
                                }
                            }
                        }
                    },
                    actions = {
                        // ⋯ circle button with green connection dot
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Surface(shape = CircleShape, color = ConduitColors.Surface.copy(alpha = 0.9f), modifier = Modifier.size(36.dp)) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(ConduitIcons.MoreVert, contentDescription = "Options", tint = ConduitColors.TextPrimary)
                                    }
                                }
                            }
                            Surface(
                                shape = CircleShape,
                                color = if (socketState == SocketState.Open) ConduitColors.Success else ConduitColors.Attention,
                                modifier = Modifier
                                    .size(10.dp)
                                    .align(Alignment.TopEnd)
                                    .padding(top = 6.dp, end = 6.dp),
                            ) {}
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                // iOS V2ConversationScreen's ⋯ menu: Refresh conversation,
                                // then the chat's own actions (SessionActionMenuItems).
                                DropdownMenuItem(
                                    text = { Text("Refresh conversation") },
                                    enabled = socketState == SocketState.Open,
                                    onClick = {
                                        menuOpen = false
                                        viewModel.refresh()
                                    },
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Rename…") },
                                    onClick = {
                                        menuOpen = false
                                        renameOpen = true
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (pinned) "Unpin" else "Pin") },
                                    onClick = {
                                        menuOpen = false
                                        viewModel.togglePin()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (done) "Mark as Not Done" else "Mark as Done") },
                                    onClick = {
                                        menuOpen = false
                                        viewModel.toggleDone()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Archive") },
                                    onClick = {
                                        menuOpen = false
                                        viewModel.archive()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Delete", color = Color(0xFFFF453A)) },
                                    onClick = {
                                        menuOpen = false
                                        deleteOpen = true
                                    },
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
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
                            items(items = state.messages, key = { it.id }) { msg ->
                                MessageItem(
                                    message = msg,
                                    canReact = ChatReducer.canReact(state, msg),
                                    onQuote = viewModel::quote,
                                    onReact = { emoji -> viewModel.react(msg.id, emoji) },
                                )
                            }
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

                if (slashSuggestions.isNotEmpty()) {
                    SlashSuggestions(
                        commands = slashSuggestions,
                        onPick = viewModel::pickSuggestion,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }

                Composer(
                    text = composer,
                    busy = state.busy,
                    placeholder = "Message $title…",
                    onTextChange = viewModel::onComposerChange,
                    onSend = { viewModel.sendComposer() },
                    onStop = viewModel::stop,
                    onSteer = { viewModel.steer(composer) },
                    onQueue = { viewModel.queue(composer) },
                )
            }
        }
    }

    if (renameOpen) {
        RenameSessionDialog(
            initialTitle = chatTitle.orEmpty(),
            onDismiss = { renameOpen = false },
            onRename = { title ->
                renameOpen = false
                viewModel.rename(title)
            },
        )
    }

    if (deleteOpen) {
        DeleteSessionDialog(
            onDismiss = { deleteOpen = false },
            onDelete = {
                deleteOpen = false
                viewModel.delete()
            },
        )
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
    onSteer: () -> Unit,
    onQueue: () -> Unit,
) {
    // Composer capsule with circled + and placeholder "Message <name>…"
    Surface(color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            // circled + (AddCircleOutline)
            IconButton(onClick = { }) {
                Icon(Icons.Filled.AddCircleOutline, contentDescription = "Add", tint = ConduitColors.TextPrimary, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(4.dp))
            Surface(shape = RoundedCornerShape(24.dp), color = ConduitColors.Surface.copy(alpha = 0.9f), modifier = Modifier.weight(1f)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = onTextChange,
                    placeholder = { Text(placeholder, color = ConduitColors.TextSecondary) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 6,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        cursorColor = ConduitColors.Accent,
                        focusedTextColor = ConduitColors.TextPrimary,
                        unfocusedTextColor = ConduitColors.TextPrimary,
                    ),
                )
            }
            Spacer(Modifier.width(4.dp))
            if (busy) {
                // iOS offers Steer and Queue while a turn runs (ComposerSendChoice);
                // Stop stays (Models.swift:1744).
                IconButton(onClick = onSteer, enabled = text.isNotBlank()) {
                    Surface(shape = CircleShape, color = ConduitColors.Surface.copy(alpha = 0.9f), modifier = Modifier.size(40.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                MessageActionIcons.Steer,
                                contentDescription = "Steer",
                                tint = if (text.isNotBlank()) ConduitColors.Aura else ConduitColors.TextSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                IconButton(onClick = onQueue, enabled = text.isNotBlank()) {
                    Surface(shape = CircleShape, color = ConduitColors.Surface.copy(alpha = 0.9f), modifier = Modifier.size(40.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                MessageActionIcons.Queue,
                                contentDescription = "Queue",
                                tint = if (text.isNotBlank()) ConduitColors.Aura else ConduitColors.TextSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                IconButton(onClick = onStop) {
                    Surface(shape = CircleShape, color = ConduitColors.Surface.copy(alpha = 0.9f), modifier = Modifier.size(40.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(ConduitIcons.Stop, contentDescription = "Stop", tint = ConduitColors.TextPrimary)
                        }
                    }
                }
            } else {
                IconButton(onClick = onSend, enabled = text.isNotBlank()) {
                    Surface(shape = CircleShape, color = if (text.isNotBlank()) ConduitColors.Accent.copy(alpha = 0.2f) else ConduitColors.Surface.copy(alpha = 0.9f), modifier = Modifier.size(40.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(ConduitIcons.Send, contentDescription = "Send", tint = if (text.isNotBlank()) ConduitColors.Accent else ConduitColors.TextSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ConnectionBanner() {
    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = ConduitColors.Attention.copy(alpha = 0.25f),
        ) {
            Text(
                text = "Reconnecting…",
                color = ConduitColors.TextPrimary,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
fun EmptyState(text: String) {
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text = text, color = ConduitColors.TextSecondary)
    }
}
