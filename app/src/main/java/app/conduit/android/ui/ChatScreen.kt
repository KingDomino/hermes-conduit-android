package app.conduit.android.ui

import app.conduit.android.data.tr
import app.conduit.android.data.trf
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.conduit.android.calls.ConduitCallManager
import app.conduit.android.data.AttachmentKind
import app.conduit.android.data.ChatReducer
import app.conduit.android.data.ConnectionStatus
import app.conduit.android.data.PinnedReplies
import app.conduit.android.data.ReplyPictures
import app.conduit.android.data.composerAction
import app.conduit.android.net.SocketState
import app.conduit.android.proto.BotProfile
import app.conduit.android.proto.Cards
import app.conduit.android.proto.ChatMessage
import app.conduit.android.proto.Role
import app.conduit.android.ui.cards.CardActions
import app.conduit.android.ui.cards.ProvideCardActions
import app.conduit.android.ui.theme.ConduitBackdrop
import app.conduit.android.ui.theme.ConduitColors
import coil3.ImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * Chat screen, copied from iOS `V2ConversationScreen` (`ChatTitleControl`,
 * RootView.swift:953; the ⋯ menu, V2ConversationScreen.swift:1236) and V2's
 * composer: the header floats over the transcript, which fades out under it.
 */
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    connection: ConduitConnection,
    title: String = tr("Chat"),
    onBack: () -> Unit,
    /** Open another chat (a Branch): its STORED session id and the profile it lives in. */
    onOpenChat: (String, String?) -> Unit = { _, _ -> },
    /**
     * A call from Hermes this phone answered, about this chat: its voice
     * conversation opens once, and closing it hangs the call up (iOS keeps the
     * CallKit call for as long as that conversation runs). Null for a chat
     * opened any other way.
     */
    answeredCall: Int? = null,
    /**
     * Opens the Artifacts screen on this chat: its every id (live and stored,
     * as iOS reads a chat by each of them), and its folder for the Folder
     * screen's way in.
     */
    onOpenArtifacts: (sessionIds: List<String>, folder: String?) -> Unit = { _, _ -> },
) {
    var voiceOpen by remember { mutableStateOf(VoiceLaunch.take()) }
    LaunchedEffect(Unit) { VoiceLaunch.requests.collect { voiceOpen = true } }
    // An answered call opens its voice as soon as the chat is on screen. Keyed
    // on the call, so closing the sheet never reopens it.
    LaunchedEffect(answeredCall) { if (answeredCall != null) voiceOpen = true }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val composerText by viewModel.composer.collectAsStateWithLifecycle()
    val socketState by viewModel.socketState.collectAsStateWithLifecycle()
    val connectionStatus by viewModel.connectionStatus.collectAsStateWithLifecycle()
    val slashSuggestions by viewModel.slashSuggestions.collectAsStateWithLifecycle()
    val mentionSuggestions by viewModel.mentionSuggestions.collectAsStateWithLifecycle()
    val chatTitle by viewModel.title.collectAsStateWithLifecycle()
    val pinned by viewModel.pinned.collectAsStateWithLifecycle()
    val done by viewModel.done.collectAsStateWithLifecycle()
    val closed by viewModel.closed.collectAsStateWithLifecycle()
    val replyReference by viewModel.replyReference.collectAsStateWithLifecycle()
    val busyInputMode by viewModel.busyInputMode.collectAsStateWithLifecycle()
    val attachments by viewModel.attachments.collectAsStateWithLifecycle()
    val contextMeter by viewModel.contextMeter.collectAsStateWithLifecycle()
    val chatFolder by viewModel.folder.collectAsStateWithLifecycle()

    // The transcript's list state is shared with the pinned-replies sheet,
    // which scrolls it to a pinned reply.
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val pinnedRepliesBySession by PinnedReplies.bySession.collectAsStateWithLifecycle()
    var pinnedSheetOpen by remember { mutableStateOf(false) }

    // A Branch opens its new chat through here: the branch lives in this chat's profile.
    LaunchedEffect(viewModel) {
        viewModel.openChat.collect { stored -> onOpenChat(stored, viewModel.activeProfile) }
    }

    // A live card draws only where it was last brought up to date (iOS
    // `latestLiveRows`, RichCard.swift:257-268). Read only when a row holds
    // cards, and again only when a row's tools change.
    val liveRows = remember(state.messages.map { it.id to it.tools }) {
        if (state.messages.none { message -> message.tools.any { it.name.lowercase() == Cards.ToolName } }) {
            emptyMap()
        } else {
            Cards.latestLiveRows(state.messages)
        }
    }

    // Show reply speed: each reply's tokens per second, and the newest reply's id
    // (iOS `ChatRowState.replySpeed(for:)`).
    val replySpeeds by viewModel.replySpeeds.collectAsStateWithLifecycle()
    val latestAssistantId = remember(state.messages) {
        state.messages.lastOrNull { it.role == Role.Assistant && it.clarify == null }?.id
    }

    // Pin reply is device-local, keyed by the chat's STORED id.
    val chatKey = viewModel.ids.stored.ifBlank { viewModel.ids.live.orEmpty() }
    val pinnedReplyIds = pinnedRepliesBySession[chatKey].orEmpty()
    val pinnedMessages = remember(state.messages, pinnedReplyIds) {
        state.messages.filter { it.id in pinnedReplyIds }
    }

    var menuOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    var contextSheetOpen by remember { mutableStateOf(false) }
    var botScreenOpen by remember { mutableStateOf(false) }

    // Archived or deleted: the chat is gone, back to the list.
    LaunchedEffect(closed) { if (closed) onBack() }

    val shownTitle = chatTitle?.takeIf { it.isNotBlank() } ?: title

    // The top bar's face: the open profile's bot, its picture, else the
    // starter face BotFace draws (iOS `BotChatAgentFace`).
    val botRoster by viewModel.botRoster.collectAsStateWithLifecycle()
    val profileName = viewModel.activeProfile
    val chatBot = remember(botRoster, profileName) {
        botRoster.firstOrNull { it.name.equals(profileName, ignoreCase = true) }
    }
    // "Bot's Screen" in the ⋯ menu, only where the bot's host can have one:
    // asked while the menu is shut, as iOS asks it (`BotScreenSupport`).
    val botScreenSupported = rememberChatBotScreenSupport(
        connection,
        chatBot,
        connected = socketState == SocketState.Open,
    )
    // The composer and the voice sheet name the agent whose chat is open
    // (iOS `composerPlaceholder`).
    val agentName = remember(botRoster, profileName) {
        ComposerPlaceholder.agentName(profileName, botRoster)
    }
    val botPictures = rememberBotPictures { name -> viewModel.botPicture(name) }
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val action = composerAction(
        hasText = composerText.isNotBlank() || attachments.isNotEmpty(),
        busy = state.busy,
        busyInputMode = busyInputMode,
    )

    // Pictures in this chat, in transcript order: the files a send carried
    // and the pictures the replies name (iOS `ImageGallerySource`).
    val pictures = remember(state.messages) {
        state.messages.flatMap { message ->
            val local = message.attachments
                .filter { it.kind == AttachmentKind.Image }
                .map { Picture(it.uri, it.displayName) }
            val replies = if (message.role == Role.Assistant) {
                ReplyPictures.pictures(message.text).mapNotNull { (raw, alt) ->
                    viewModel.pictureUrl(raw)?.let { Picture(it, alt.ifBlank { tr("Picture") }) }
                }
            } else {
                emptyList()
            }
            local + replies
        }
    }
    var viewer by remember { mutableStateOf<ViewerRequest?>(null) }
    val openViewer: (String) -> Unit = { url ->
        val index = pictures.indexOfFirst { it.url == url }
        viewer = if (index >= 0) {
            ViewerRequest(pictures, index)
        } else {
            ViewerRequest(listOf(Picture(url, tr("Picture"))), 0)
        }
    }

    // A reply's pictures load through a client that signs the dashboard's
    // own origin (never anyone else's); a picture a stored prompt names by
    // its gateway path is read through that same sign-in.
    val context = LocalContext.current
    var pictureClient by remember { mutableStateOf<OkHttpClient?>(null) }
    LaunchedEffect(viewModel) { pictureClient = viewModel.pictureClient() }
    val pictureLoader = remember(pictureClient) {
        ImageLoader.Builder(context)
            .components {
                add(GatewayPictureFetcherFactory { path -> viewModel.pictureBytes(path) })
                pictureClient?.let { client ->
                    add(OkHttpNetworkFetcherFactory(callFactory = { client }))
                }
            }
            .build()
    }

    ConduitBackdrop {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                val density = LocalDensity.current
                // iOS `TranscriptScroller` (TranscriptScroller.swift:133-148):
                // following the newest row, or browsing. Opening a chat
                // follows it whatever the first pass shows; only the reader
                // leaves following, and only the end brings them back. A row
                // growing taller never counts as the reader leaving.
                //
                // iOS' near-bottom tolerance (:205): a last row still peeking
                // in by this much is the end for what the reader does; putting
                // the newest row at the very end asks `canScrollForward`.
                val nearBottomTolerance = remember(density) { with(density) { 40.dp.toPx() } }
                fun nearEnd(): Boolean {
                    val info = listState.layoutInfo
                    if (info.totalItemsCount == 0) return true
                    val last = info.visibleItemsInfo.lastOrNull() ?: return true
                    if (last.index < info.totalItemsCount - 1) return false
                    return last.offset + last.size - info.viewportEndOffset <= nearBottomTolerance
                }
                var follow by rememberSaveable(
                    stateSaver = listSaver<TranscriptFollow, Boolean>(
                        save = { listOf(it.followsNewest) },
                        // A finger can't stay down across recreation.
                        restore = { TranscriptFollow(followsNewest = it[0]) },
                    ),
                ) { mutableStateOf(TranscriptFollow()) }
                val dragged by listState.interactionSource.collectIsDraggedAsState()
                // Which message may still be writing a `::preview` line; its
                // page is read once the line is complete (iOS isComplete,
                // HTMLPreviewBlock.swift:31-33).
                val streamingId = if (state.streaming) state.messages.lastOrNull()?.id else null
                val readPreview: suspend (String) -> String? = remember(viewModel) {
                    { path: String -> viewModel.readPreview(path) }
                }
                // What a review card sends with: the open chat's prompt send,
                // while nothing is typed in its way (iOS `richCardActions`,
                // ChatView.swift:3096).
                val cardActions = remember(
                    viewModel,
                    composerText,
                    attachments,
                    state.busy,
                    connectionStatus.connected,
                ) {
                    CardActions(
                        composerEmpty = composerText.isBlank() && attachments.isEmpty(),
                        canSend = connectionStatus.connected && !state.busy,
                        tap = { body, message -> viewModel.sendReviewTap(body, message) },
                        send = { text -> viewModel.send(text) },
                        chat = viewModel.cardChat,
                    )
                }
                suspend fun scrollToNewest() {
                    val last = listState.layoutInfo.totalItemsCount - 1
                    if (last >= 0) listState.scrollToItem(last, scrollOffset = Int.MAX_VALUE)
                }
                LaunchedEffect(dragged) {
                    // A finger on the transcript takes it over, and letting go
                    // near the end gives the newest row back (iOS
                    // `userDragBegan`/`userDragEnded`,
                    // TranscriptScroller.swift:560-607).
                    follow = if (dragged) follow.dragBegan() else follow.dragEnded(nearEnd())
                    if (follow.pinToNewest() && listState.canScrollForward) scrollToNewest()
                }
                LaunchedEffect(listState) {
                    // Every layout pass, not only a new message: a picture or
                    // a web preview loading makes its row taller, and
                    // following lands at the very end again (iOS
                    // `layoutChanged`, TranscriptScroller.swift:442-478). A
                    // finger's momentum up past the end is the reader browsing
                    // (:490-515); a row growing taller is never that.
                    var previous: Pair<Int, Int>? = null
                    snapshotFlow { listState.layoutInfo to listState.isScrollInProgress }
                        .collect { (info, scrolling) ->
                            val first = info.visibleItemsInfo.firstOrNull()
                            val position = first?.let { it.index to it.offset }
                            val last = previous
                            if (info.totalItemsCount > 0) {
                                if (scrolling && !dragged && last != null && position != null &&
                                    scrolledUp(last, position)
                                ) {
                                    follow = follow.flingingUp(nearEnd())
                                } else if (!scrolling) {
                                    follow = follow.restedAtEnd(nearEnd())
                                    if (follow.pinToNewest() && listState.canScrollForward) scrollToNewest()
                                }
                            }
                            previous = position ?: last
                        }
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (state.messages.isEmpty()) {
                        EmptyState(tr("No messages yet. Say hello."))
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().fadeTopEdge(statusTop + 56.dp),
                            contentPadding = PaddingValues(
                                start = 18.dp,
                                end = 18.dp,
                                top = statusTop + 56.dp + (if (pinnedMessages.isNotEmpty()) 38.dp else 0.dp),
                                bottom = 18.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            items(items = state.messages, key = { it.id }) { msg ->
                                if (msg.role == Role.Clarify) {
                                    // Hermes' question is a transcript row where
                                    // it was asked (iOS `ChatView.swift:1693-1699`,
                                    // `AppState+Clarify.swift:808-814`).
                                    msg.clarify?.let { clarify ->
                                        ClarifyCard(
                                            clarify = clarify,
                                            onAnswer = { questionId, answer ->
                                                viewModel.answerClarify(clarify.requestId, questionId, answer)
                                            },
                                            onSkip = { questionId -> viewModel.skipClarify(clarify.requestId, questionId) },
                                            onSendForm = { answers -> viewModel.submitClarifyForm(clarify.requestId, answers) },
                                            onSkipAll = { viewModel.skipRemainingClarify(clarify.requestId) },
                                        )
                                    }
                                } else {
                                    ProvideCardActions(cardActions) {
                                        MessageItem(
                                            message = msg,
                                            canReact = ChatReducer.canReact(state, msg),
                                            onQuote = viewModel::quote,
                                            onReply = viewModel::replyTo,
                                            onReact = { emoji -> viewModel.react(msg.id, emoji) },
                                            onBranch = viewModel::branch,
                                            onRetry = viewModel::retry,
                                            onPinReply = { id ->
                                                if (chatKey.isNotBlank()) PinnedReplies.toggle(context, chatKey, id)
                                            },
                                            onEditAndResend = viewModel::editAndResend,
                                            canRetry = msg.id == latestAssistantId,
                                            pinned = msg.id in pinnedReplyIds,
                                            readPreview = readPreview,
                                            isComplete = msg.id != streamingId,
                                            imageLoader = pictureLoader,
                                            resolvePicture = viewModel::pictureUrl,
                                            onOpenPicture = openViewer,
                                            liveRows = liveRows,
                                            replySpeed = replySpeeds?.speedFor(
                                                rowId = msg.rowId,
                                                isLatestAssistant = msg.id == latestAssistantId,
                                                busy = state.busy,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (pinnedMessages.isNotEmpty()) {
                        PinnedRepliesStrip(
                            count = pinnedMessages.size,
                            onClick = { pinnedSheetOpen = true },
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .padding(start = 18.dp, end = 18.dp, top = statusTop + 58.dp),
                        )
                    }
                }

                if (pinnedSheetOpen && pinnedMessages.isNotEmpty()) {
                    PinnedRepliesDialog(
                        messages = pinnedMessages,
                        onDismiss = { pinnedSheetOpen = false },
                        onPick = { id ->
                            pinnedSheetOpen = false
                            val index = state.messages.indexOfFirst { it.id == id }
                            if (index >= 0) {
                                // The reader takes over, so the scroll does not
                                // snap back to the newest row.
                                follow = TranscriptFollow(followsNewest = false)
                                scope.launch { listState.scrollToItem(index) }
                            }
                        },
                    )
                }

                state.approval?.let { approval ->
                    ApprovalCard(
                        approval = approval,
                        onChoice = viewModel::answerApproval,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }

                state.error?.let { err ->
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }

                if (slashSuggestions.isNotEmpty()) {
                    SlashSuggestions(
                        commands = slashSuggestions,
                        onPick = viewModel::pickSuggestion,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }

                if (slashSuggestions.isEmpty() && mentionSuggestions.isNotEmpty()) {
                    MentionSuggestions(
                        candidates = mentionSuggestions,
                        onPick = viewModel::pickMention,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }

                ReadAloudPlayerBar(
                    controller = (androidx.compose.ui.platform.LocalContext.current.applicationContext as app.conduit.android.ConduitApp).readAloud,
                )

                Composer(
                    text = composerText,
                    placeholder = trf("Message %s…", agentName),
                    replyReference = replyReference,
                    action = action,
                    isSlashCommand = app.conduit.android.proto.Parse.parseSlashCommand(composerText) != null,
                    attachments = attachments,
                    onTextChange = viewModel::onComposerChange,
                    onSend = { viewModel.sendComposer() },
                    onStop = viewModel::stop,
                    onSubmitMode = { mode -> viewModel.submitInMode(composerText, mode) },
                    onPickChoice = { choice -> viewModel.submitChoice(composerText, choice) },
                    onRemoveReply = viewModel::clearReply,
                    onAttachmentAdded = viewModel::addAttachment,
                    onAttachmentRemoved = viewModel::removeAttachment,
                    onAttachmentFailed = viewModel::attachmentFailed,
                    onOpenAttachment = { attachment ->
                        val index = pictures.indexOfFirst { it.url == attachment.uri }
                        viewer = if (index >= 0) {
                            ViewerRequest(pictures, index)
                        } else {
                            ViewerRequest(listOf(Picture(attachment.uri, attachment.displayName)), 0)
                        }
                    },
                    contextPercent = contextMeter.percent,
                    onOpenContext = { contextSheetOpen = true },
                    onVoice = { voiceOpen = true },
                )
            }

            ChatHeader(
                title = shownTitle,
                faceBot = chatBot,
                faceName = profileName,
                facePictures = botPictures,
                status = connectionStatus,
                menuOpen = menuOpen,
                onMenuOpenChange = { menuOpen = it },
                onBack = onBack,
                pinned = pinned,
                done = done,
                canRefresh = socketState == SocketState.Open,
                onRefresh = viewModel::refresh,
                onRename = { renameOpen = true },
                onTogglePin = viewModel::togglePin,
                onToggleDone = viewModel::toggleDone,
                onArchive = viewModel::archive,
                onDelete = { deleteOpen = true },
                onArtifacts = {
                    onOpenArtifacts(
                        listOfNotNull(viewModel.ids.live, viewModel.ids.stored).filter { it.isNotBlank() },
                        chatFolder,
                    )
                },
                onBotScreen = if (botScreenSupported && chatBot != null) ({ botScreenOpen = true }) else null,
            )

            ComingSoonHost()
        }
    }

    if (renameOpen) {
        RenameSessionDialog(
            initialTitle = chatTitle.orEmpty(),
            onDismiss = { renameOpen = false },
            onRename = { newTitle ->
                renameOpen = false
                viewModel.rename(newTitle)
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

    viewer?.let { request ->
        PictureViewer(
            pictures = request.pictures,
            startIndex = request.index,
            imageLoader = pictureLoader,
            onBytes = { url -> viewModel.pictureBytes(url) },
            onClose = { viewer = null },
        )
    }

    if (contextSheetOpen) {
        ContextSheet(viewModel = viewModel, onDismiss = { contextSheetOpen = false })
    }

    if (botScreenOpen) {
        chatBot?.let { bot ->
            ChatBotScreenDialog(connection, bot, onDismiss = { botScreenOpen = false })
        }
    }

    // The voice conversation covers the chat; the chat keeps what was said.
    if (voiceOpen) {
        // An answered call ends when its voice conversation does (iOS ends the
        // CallKit call with it).
        DisposableEffect(answeredCall) {
            onDispose { answeredCall?.let { ConduitCallManager.end(it) } }
        }
        VoiceConversationSheet(
            viewModel = viewModel,
            profileName = agentName,
            onClose = { voiceOpen = false },
        )
    }
}

/** What the viewer shows, and which of its pictures was tapped. */
private data class ViewerRequest(val pictures: List<Picture>, val index: Int)

/**
 * The list moved toward older messages: the first row on screen went up, or
 * the same row did (iOS `contentOffsetY < previousOffsetY`,
 * TranscriptScroller.swift:490-493).
 */
private fun scrolledUp(previous: Pair<Int, Int>, now: Pair<Int, Int>): Boolean =
    now.first < previous.first || (now.first == previous.first && now.second < previous.second - 1)

/**
 * The floating chat header: round glass back, the real chat title in a thin
 * gold capsule, and the ⋯ glass control with the connection dot inside
 * (iOS `V2ConversationScreen.swift:927-960, 1357-1440`;
 * `ChatTitleControl`, RootView.swift:953).
 */
@Composable
private fun ChatHeader(
    title: String,
    faceBot: BotProfile?,
    faceName: String,
    facePictures: BotPictureCache,
    status: ConnectionStatus,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    pinned: Boolean,
    done: Boolean,
    canRefresh: Boolean,
    onRefresh: () -> Unit,
    onRename: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleDone: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    onArtifacts: () -> Unit,
    onBotScreen: (() -> Unit)?,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        GlassCircleButton(
            contentDescription = tr("Back"),
            onClick = onBack,
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            Icon(
                ConduitIcons.ChevronBack,
                contentDescription = null,
                tint = ConduitColors.TextPrimary,
                modifier = Modifier.size(18.dp),
            )
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = ConduitColors.Accent.copy(alpha = 0.06f),
            border = androidx.compose.foundation.BorderStroke(1.dp, ConduitColors.Accent.copy(alpha = 0.35f)),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 8.dp)
                .widthIn(max = 280.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 7.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
            ) {
                // The profile's face beside the title, as iOS' agent face
                // (ChatView.swift's row mark) wears it.
                if (faceBot != null) {
                    BotPictureFace(faceBot, size = 22.dp, pictures = facePictures)
                } else {
                    NamedFace(faceName, faceName, size = 22.dp, pictures = facePictures)
                }
                Spacer(Modifier.width(7.dp))
                Text(
                    text = tr(title),
                    color = ConduitColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Box(modifier = Modifier.align(Alignment.CenterEnd)) {
            GlassCircleButton(
                contentDescription = tr("Conversation options"),
                onClick = { onMenuOpenChange(true) },
            ) {
                Icon(
                    MessageActionIcons.More,
                    contentDescription = null,
                    tint = ConduitColors.TextPrimary,
                    modifier = Modifier.size(16.dp),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 7.dp)
                    .size(7.dp)
                    .background(connectionDotColor(status), CircleShape),
            )
            DropdownMenu(expanded = menuOpen, onDismissRequest = { onMenuOpenChange(false) }) {
                DropdownMenuItem(
                    text = { Text(tr("Refresh conversation")) },
                    enabled = canRefresh,
                    onClick = { onMenuOpenChange(false); onRefresh() },
                )
                DropdownMenuItem(
                    text = { Text(tr("Artifacts")) },
                    onClick = { onMenuOpenChange(false); onArtifacts() },
                )
                if (onBotScreen != null) {
                    DropdownMenuItem(
                        text = { Text(tr("Bot's Screen")) },
                        enabled = status.connected,
                        onClick = { onMenuOpenChange(false); onBotScreen() },
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(tr("Rename…")) },
                    onClick = { onMenuOpenChange(false); onRename() },
                )
                DropdownMenuItem(
                    text = { Text(if (pinned) tr("Unpin") else tr("Pin")) },
                    onClick = { onMenuOpenChange(false); onTogglePin() },
                )
                DropdownMenuItem(
                    text = { Text(if (done) tr("Mark as Not Done") else tr("Mark as Done")) },
                    onClick = { onMenuOpenChange(false); onToggleDone() },
                )
                DropdownMenuItem(
                    text = { Text(tr("Archive")) },
                    onClick = { onMenuOpenChange(false); onArchive() },
                )
                DropdownMenuItem(
                    text = { Text(tr("Delete"), color = Color(0xFFFF453A)) },
                    onClick = { onMenuOpenChange(false); onDelete() },
                )
                HorizontalDivider()
                // iOS's section header for the gateway row
                // (V2ConversationScreen.swift:1364-1371): its status word.
                Text(
                    text = connectionStatusWord(status),
                    color = ConduitColors.TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
                DropdownMenuItem(
                    text = { Text(tr("Gateway")) },
                    onClick = { onMenuOpenChange(false); comingSoon() },
                )
            }
        }
    }
}

/** A 40 pt glass circle, as every V2 toolbar control (V2TopBar/`V2PreGlassToolbarControl`). */
@Composable
fun GlassCircleButton(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .size(40.dp)
            .background(ConduitColors.Surface.copy(alpha = 0.55f), CircleShape)
            .border(1.dp, ConduitColors.overlay(0.16f), CircleShape)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** Content fades out over [height] at the top, as it scrolls under V2's bar. */
private fun Modifier.fadeTopEdge(height: Dp): Modifier = graphicsLayer {
    // Its own layer, or the fade cuts through to the window and reads dark in light mode.
    compositingStrategy = CompositingStrategy.Offscreen
}.drawWithContent {
    drawContent()
    val h = height.toPx()
    if (h > 0f && size.height > 0f) {
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Transparent,
                (h / size.height).coerceIn(0f, 1f) to Color.Black,
            ),
            blendMode = BlendMode.DstIn,
        )
    }
}

/** The dot on the ⋯ button, as iOS `statusColor` (V2ConversationScreen.swift:1287-1291). */
internal fun connectionDotColor(status: ConnectionStatus): Color = when {
    status.connected -> Color(0xFF34C759)                        // .green
    status.hidesBriefReconnect -> ConduitColors.TextSecondary    // .secondary
    status.recovering -> Color(0xFFFF9F0A)                       // .orange
    else -> Color(0xFFFF453A)                                    // .red
}

/** The ⋯ menu's status word, as iOS `statusWord` (V2ConversationScreen.swift:1293-1296). */
internal fun connectionStatusWord(status: ConnectionStatus): String = when {
    status.connected -> tr("Connected")
    status.recovering -> tr("Reconnecting…")
    else -> tr("Disconnected")
}

@Composable
fun EmptyState(text: String) {
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text = text, color = ConduitColors.TextSecondary)
    }
}

/** The slim strip over the transcript: how many replies are pinned here. */
@Composable
private fun PinnedRepliesStrip(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(ConduitColors.Surface.copy(alpha = 0.86f), RoundedCornerShape(14.dp))
            .border(1.dp, ConduitColors.Accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            ConduitIcons.Pin,
            contentDescription = null,
            tint = ConduitColors.Accent,
            modifier = Modifier.size(13.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(text = tr("Pinned"), color = ConduitColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        Text(text = trf("%s pinned", count), color = ConduitColors.TextSecondary, fontSize = 12.sp)
    }
}

/** The pinned replies list: each reply's first lines; a tap scrolls to it. */
@Composable
private fun PinnedRepliesDialog(
    messages: List<ChatMessage>,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Pinned replies")) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                messages.forEach { message ->
                    Text(
                        text = message.text.trim().ifEmpty { tr("Reply") },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = ConduitColors.TextPrimary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(message.id) }
                            .padding(vertical = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(tr("Done")) }
        },
    )
}

