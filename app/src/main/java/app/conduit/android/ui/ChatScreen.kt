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
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.conduit.android.net.SocketState

/** Chat screen. */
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

    Scaffold(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(ConduitIcons.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            // connection banner when state != Open
            if (socketState != SocketState.Open) {
                ConnectionBanner()
            }

            val listState = rememberLazyListState()
            // track whether the user is at the bottom (last item visible)
            val atBottom by remember {
                derivedStateOf {
                    val info = listState.layoutInfo
                    info.totalItemsCount == 0 || (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= info.totalItemsCount - 1
                }
            }
            // remember whether we were at the bottom before the messages changed
            var wasAtBottom by remember { mutableStateOf(true) }
            LaunchedEffect(atBottom) {
                wasAtBottom = atBottom
            }

            LaunchedEffect(state.messages) {
                if (state.messages.isEmpty()) return@LaunchedEffect
                if (wasAtBottom) {
                    listState.scrollToItem(state.messages.lastIndex)
                } else {
                    // keep the first visible item by index; never jump to the top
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
                        // stable keys; long transcripts
                        items(items = state.messages, key = { it.id }) { msg -> MessageItem(msg) }
                    }
                }
            }

            state.approval?.let { approval -> ApprovalCard(approval = approval, onChoice = viewModel::answerApproval, modifier = Modifier.padding(horizontal = 12.dp)) }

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
                onTextChange = viewModel::onComposerChange,
                onSend = { viewModel.sendComposer() },
                onStop = viewModel::stop,
            )
        }
    }
}

/** Composer with imePadding; Send becomes Stop while busy. */
@Composable
private fun Composer(
    text: String,
    busy: Boolean,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = onTextChange,
                modifier = Modifier.weight(1f),
                placeholder = { Text("Message") },
                maxLines = 6,
            )
            Spacer(Modifier.width(8.dp))
            if (busy) {
                IconButton(onClick = onStop) {
                    Icon(ConduitIcons.Stop, contentDescription = "Stop")
                }
            } else {
                IconButton(onClick = onSend, enabled = text.isNotBlank()) {
                    Icon(ConduitIcons.Send, contentDescription = "Send")
                }
            }
        }
    }
}

/** Connection banner when state != Open. */
@Composable
fun ConnectionBanner() {
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "Reconnecting…",
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(8.dp),
        )
    }
}

/** Empty state with one line of copy. */
@Composable
fun EmptyState(text: String) {
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text = text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
