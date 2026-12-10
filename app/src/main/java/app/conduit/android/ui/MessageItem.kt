package app.conduit.android.ui

import app.conduit.android.data.trf
import app.conduit.android.data.tr
import app.conduit.android.voice.faceOf
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.conduit.android.data.Attachment
import app.conduit.android.data.AttachmentKind
import app.conduit.android.data.AttachmentTypePolicy
import app.conduit.android.data.ChatDeviceSettings
import app.conduit.android.data.ChatLongReplies
import app.conduit.android.data.ChatStepSummary
import app.conduit.android.proto.ChatMessage
import app.conduit.android.proto.Cards
import app.conduit.android.proto.ReplySpeeds
import app.conduit.android.proto.CardBoard
import app.conduit.android.proto.Role
import app.conduit.android.ui.cards.CardBoardView
import app.conduit.android.ui.cards.LiveUpdatedLine
import app.conduit.android.ui.theme.ConduitColors
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.SubcomposeAsyncImage
import android.text.format.DateFormat
import java.util.Date

/**
 * One transcript row with the iOS action row under it:
 * `ChatView.swift:1754` (user bubble) and `ChatView.swift:3384` (reply).
 * A sent message whose text is a whole-reply envelope shows the compact
 * "Replying to" card instead of the raw `> ` quote
 * (`UserMessageContent`, ChatView.swift:2240).
 */
@Composable
fun MessageItem(
    message: ChatMessage,
    canReact: Boolean = false,
    onQuote: (String) -> Unit = {},
    onReply: (String) -> Unit = {},
    onReact: (String) -> Unit = {},
    onBranch: (String) -> Unit = {},
    onRetry: (String) -> Unit = {},
    onPinReply: (String) -> Unit = {},
    onEditAndResend: (String) -> Unit = {},
    /** Only the chat's last reply offers Retry. */
    canRetry: Boolean = false,
    /** Whether this reply is pinned on this device. */
    pinned: Boolean = false,
    readPreview: (suspend (String) -> String?)? = null,
    isComplete: Boolean = true,
    /** Signs the dashboard's pictures; the platform loader when null. */
    imageLoader: coil3.ImageLoader? = null,
    /** Resolves a reply picture against the dashboard. */
    resolvePicture: (String) -> String? = { it },
    /** A tap on any picture opens the full-screen viewer at it. */
    onOpenPicture: (String) -> Unit = {},
    /** Each live card name's last chat row (iOS `latestLiveRows`), so only the last one draws. */
    liveRows: Map<String, String> = emptyMap(),
    /** Show reply speed: how fast this reply was written, in tokens per second (iOS `ReplySpeeds`). */
    replySpeed: Double? = null,
    modifier: Modifier = Modifier,
) {
    when (message.role) {
        Role.User -> UserBubble(
            message = message,
            canReact = canReact,
            onQuote = onQuote,
            onReact = onReact,
            onEditAndResend = onEditAndResend,
            readPreview = readPreview,
            isComplete = isComplete,
            imageLoader = imageLoader,
            resolvePicture = resolvePicture,
            onOpenPicture = onOpenPicture,
            modifier = modifier,
        )
        Role.Assistant -> AssistantMessage(
            message = message,
            canReact = canReact,
            onReply = onReply,
            onReact = onReact,
            onBranch = onBranch,
            onRetry = onRetry,
            onPinReply = onPinReply,
            canRetry = canRetry,
            pinned = pinned,
            readPreview = readPreview,
            isComplete = isComplete,
            imageLoader = imageLoader,
            resolvePicture = resolvePicture,
            onOpenPicture = onOpenPicture,
            liveRows = liveRows,
            replySpeed = replySpeed,
            modifier = modifier,
        )
        Role.System -> SystemMessage(message.text, modifier)
        // A clarify row is drawn by the transcript with its answer actions
        // (`ClarifyCard`, ChatScreen), not as an ordinary bubble.
        Role.Clarify -> Unit
    }
}

/**
 * User bubble, copied from iOS `UserMessageContent` (ChatView.swift:2240):
 * amber gradient, corner 21, a 1 pt white 20% rim and the accent's own glow;
 * a whole-reply envelope heads it with a compact "Replying to" card; the
 * footer is the time, Copy and ⋯ (ChatView.swift:1754-1791).
 *
 * It hugs its words like iOS: the row leaves a 40 pt gap at its leading edge
 * (`UserBubble`'s `Spacer(minLength: 40)`, ChatView.swift:1769) and the
 * bubble takes the width of its content, up to that gap (`HugsIdealWidth`,
 * ChatView.swift:2377). The padding is iOS' own, 17 by 11
 * (ChatView.swift:2314-2315).
 */
@Composable
private fun UserBubble(
    message: ChatMessage,
    canReact: Boolean,
    onQuote: (String) -> Unit,
    onReact: (String) -> Unit,
    onEditAndResend: (String) -> Unit,
    readPreview: (suspend (String) -> String?)?,
    isComplete: Boolean,
    imageLoader: coil3.ImageLoader?,
    resolvePicture: (String) -> String?,
    onOpenPicture: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    val view = LocalView.current
    var menuOpen by remember { mutableStateOf(false) }
    val reply = remember(message.text) { ReplyQuoteEnvelope.parse(message.text) }
    val displayText = reply?.message ?: message.text
    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        Box {
            Box(
                modifier = Modifier
                    // iOS' leading gap: the bubble may take the row's width
                    // less this 40 pt, and only what its words need of it.
                    .padding(start = 40.dp, top = 4.dp, bottom = 4.dp)
                    .shadow(
                        elevation = 10.dp,
                        shape = RoundedCornerShape(21.dp),
                        ambientColor = ConduitColors.Accent.copy(alpha = 0.16f),
                        spotColor = ConduitColors.Accent.copy(alpha = 0.16f),
                    )
                    .background(
                        Brush.linearGradient(
                            colors = listOf(ConduitColors.UserBubble, ConduitColors.UserBubbleShade),
                        ),
                        shape = RoundedCornerShape(21.dp),
                    )
                    // The bubble's own hairline rim (iOS
                    // `UserMessageContent`, ChatView.swift:2324-2326).
                    .border(1.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(21.dp))
                    .combinedClickable(
                        onClick = {},
                        onLongClick = {
                            Haptics.longPress(view)
                            menuOpen = true
                        },
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .padding(horizontal = 17.dp, vertical = 11.dp),
                ) {
                    reply?.let {
                        ReplyReferenceQuoteCard(quote = it.quote)
                        Spacer(Modifier.size(9.dp))
                    }
                    if (displayText.isNotEmpty()) {
                        MarkdownContent(
                            content = displayText,
                            // Hug the words: a short message keeps its own
                            // width (iOS `HugsIdealWidth`, ChatView.swift:2377)
                            // and long text still wraps inside the row's width
                            // less the 40 pt gap.
                            modifier = Modifier.width(IntrinsicSize.Max),
                            textColor = Color.White,
                            usesAccentSurface = true,
                            readPreview = readPreview,
                            isComplete = isComplete,
                            imageLoader = imageLoader,
                            resolvePicture = resolvePicture,
                            onOpenPicture = onOpenPicture,
                        )
                        if (message.attachments.isNotEmpty()) Spacer(Modifier.size(9.dp))
                    }
                    if (message.attachments.isNotEmpty()) {
                        UserAttachmentPreviews(
                            attachments = message.attachments,
                            imageLoader = imageLoader,
                            onOpenPicture = onOpenPicture,
                        )
                    }
                }
            }
            MessageLongPressMenu(
                expanded = menuOpen,
                role = Role.User,
                canReact = canReact,
                selectedEmoji = message.reactions.firstOrNull { it.isFromUser }?.emoji,
                onDismiss = { menuOpen = false },
                onCopy = { clipboard.setText(AnnotatedString(displayText)) },
                onQuote = { onQuote(displayText) },
                onReact = onReact,
            )
        }
        if (message.reactions.isNotEmpty()) {
            ReactionChips(
                reactions = message.reactions,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (message.pending) {
            Text(
                text = tr("Sends when connected"),
                style = MaterialTheme.typography.labelSmall,
                color = ConduitColors.TextSecondary,
                modifier = Modifier.padding(end = 8.dp, top = 2.dp),
            )
        }
        MessageActionsRow(
            role = Role.User,
            timestamp = formatMessageTime(message.timestamp),
            canReact = canReact,
            mine = message.reactions.firstOrNull { it.isFromUser }?.emoji,
            onReact = {},
            onCopy = { clipboard.setText(AnnotatedString(displayText)) },
            onQuote = { onQuote(displayText) },
            onEditAndResend = { onEditAndResend(displayText) },
        )
    }
}

/**
 * The compact "Replying to" card at the top of a quoted message
 * (`ReplyReferenceQuoteCard`, ChatQuote.swift:276): a white 3 pt bar, the
 * label and a two-line excerpt, on a white 12% rounded card.
 */
@Composable
fun ReplyReferenceQuoteCard(quote: String, modifier: Modifier = Modifier) {
    val excerpt = remember(quote) { ChatQuote.excerpt(markdown = quote) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(width = 3.dp, height = 34.dp)
                .background(Color.White.copy(alpha = 0.7f), RoundedCornerShape(1.5.dp)),
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    MessageActionIcons.Quote,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.size(11.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = tr("Replying to"),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = excerpt,
                color = Color.White.copy(alpha = 0.82f),
                fontSize = 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Assistant text full-width Markdown + collapsed reasoning + tool steps + iOS action row. */
@Composable
private fun AssistantMessage(
    message: ChatMessage,
    canReact: Boolean,
    onReply: (String) -> Unit,
    onReact: (String) -> Unit,
    onBranch: (String) -> Unit,
    onRetry: (String) -> Unit,
    onPinReply: (String) -> Unit,
    canRetry: Boolean,
    pinned: Boolean,
    readPreview: (suspend (String) -> String?)?,
    isComplete: Boolean,
    imageLoader: coil3.ImageLoader?,
    resolvePicture: (String) -> String?,
    onOpenPicture: (String) -> Unit,
    liveRows: Map<String, String>,
    replySpeed: Double?,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    val readAloud = (androidx.compose.ui.platform.LocalContext.current.applicationContext as app.conduit.android.ConduitApp).readAloud
    val device by ChatDeviceSettings.values.collectAsStateWithLifecycle()
    val view = LocalView.current
    var menuOpen by remember { mutableStateOf(false) }
    var pickerOpen by remember { mutableStateOf(false) }
    var replyExpanded by remember(message.id) { mutableStateOf(false) }
    val collapses = ChatLongReplies.shouldCollapse(
        message.text,
        device.collapseLongReplies,
        device.longReplyLines,
    )
    val shownReply = if (collapses && !replyExpanded) {
        ChatLongReplies.firstLines(message.text, device.longReplyLines)
    } else {
        message.text
    }
    val mine = message.reactions.firstOrNull { it.isFromUser }?.emoji
    // A finished conduit_show draws its board in place of its step
    // (iOS ChatView.swift:1683-1688); a board that can't be drawn keeps it.
    val parsedTools = remember(message.id, message.tools) {
        message.tools.map { tool -> tool to Cards.boardFor(tool) }
    }
    val boards = parsedTools.mapNotNull { it.second }
    val stepTools = parsedTools.filter { it.second == null }.map { it.first }
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 0.dp)) {
        Box {
            Column(
                modifier = Modifier.fillMaxWidth().combinedClickable(
                    onClick = {},
                    onLongClick = {
                        Haptics.longPress(view)
                        menuOpen = true
                    },
                ),
            ) {
                // iOS draw: the agent's 30 pt face, its name, and the time,
                // caption semibold and caption2 medium in the accent
                // (ChatView.swift:3017-3022, 3975-3988). A step with no words
                // of its own draws no agent row at all (iOS keeps such a turn
                // as its thinking and tool rows, HermesClient.swift:6883-6902).
                if (message.text.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
                        Surface(shape = CircleShape, color = ConduitColors.Accent, modifier = Modifier.size(30.dp)) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    ChatViewModel.AGENT_NAME.take(1),
                                    color = ConduitColors.Background,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = ChatViewModel.AGENT_NAME,
                            color = ConduitColors.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = formatMessageTime(message.timestamp),
                            color = ConduitColors.Accent.copy(alpha = 0.70f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        // Show reply speed: "42 tok/s" (iOS ChatView.swift:3447-3456).
                        if (replySpeed != null) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = ReplySpeeds.label(replySpeed),
                                color = ConduitColors.TextSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                modifier = Modifier.semantics { contentDescription = ReplySpeeds.spokenLabel(replySpeed) },
                            )
                        }
                    }
                }
                message.reasoning?.takeIf { it.isNotBlank() }?.let { CollapsibleRow(label = tr("Thinking"), body = it, monospace = false) }
                if (stepTools.isNotEmpty() && device.stepSummary != ChatStepSummary.Hidden) {
                    CollapsibleRow(
                        label = trf("%s steps", stepTools.size),
                        body = stepTools.joinToString("\n") { it.name },
                        monospace = true,
                        initiallyExpanded = device.stepSummary == ChatStepSummary.Detailed,
                    )
                }
                if (message.text.isNotEmpty()) {
                    MarkdownContent(
                        content = shownReply,
                        modifier = Modifier.fillMaxWidth(),
                        readPreview = readPreview,
                        isComplete = isComplete,
                        imageLoader = imageLoader,
                        resolvePicture = resolvePicture,
                        onOpenPicture = onOpenPicture,
                    )
                    if (collapses) {
                        TextButton(onClick = { replyExpanded = !replyExpanded }) {
                            Text(tr(if (replyExpanded) "Show less" else "Show more"), fontSize = 13.sp)
                        }
                    }
                }
                if (boards.isNotEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(top = if (message.text.isNotEmpty()) 10.dp else 0.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        boards.forEach { board ->
                            AssistantCardBoard(
                                board = board,
                                rowId = message.id,
                                liveRows = liveRows,
                                readPreview = readPreview,
                                isComplete = isComplete,
                                imageLoader = imageLoader,
                                resolvePicture = resolvePicture,
                                onOpenPicture = onOpenPicture,
                            )
                        }
                    }
                }
            }
            MessageLongPressMenu(
                expanded = menuOpen,
                role = Role.Assistant,
                canReact = canReact,
                selectedEmoji = mine,
                onDismiss = { menuOpen = false },
                onCopy = { clipboard.setText(AnnotatedString(message.text)) },
                onQuote = { onReply(message.text) },
                onReact = onReact,
            )
        }
        if (message.reactions.isNotEmpty()) {
            ReactionChips(
                reactions = message.reactions,
                modifier = Modifier.padding(top = 2.dp),
                onTap = if (canReact) ({ Haptics.tap(view); pickerOpen = true }) else null,
            )
        }
        // A step with no words offers no reply actions either; iOS draws its
        // step rows without the reply's action row (ChatView.swift:1649-1675).
        if (message.text.isNotEmpty()) {
            MessageActionsRow(
                role = Role.Assistant,
                timestamp = formatMessageTime(message.timestamp),
                canReact = canReact,
                mine = mine,
                onReact = { Haptics.tap(view); pickerOpen = true },
                onCopy = { clipboard.setText(AnnotatedString(message.text)) },
                onQuote = { onReply(message.text) },
                onBranch = { onBranch(message.id) },
                onRetry = { onRetry(message.id) },
                onPinReply = { onPinReply(message.id) },
                canRetry = canRetry,
                pinned = pinned,
                readAloud = readAloud.faceOf(message.id),
                onReadAloud = {
                    // Resume a paused reading from its own button (iOS ReadAloudButton).
                    if (readAloud.isPaused && readAloud.isActive(message.id)) readAloud.togglePause()
                    else readAloud.toggle(message.id, message.text)
                },
            )
        }
        // The tapback bar for the row's React button and for tapping a chip.
        DropdownMenu(expanded = pickerOpen, onDismissRequest = { pickerOpen = false }) {
            TapbackPicker(selected = mine) { emoji ->
                pickerOpen = false
                onReact(emoji)
            }
        }
    }
}

/**
 * One board inside an assistant row (iOS `ChatBoardView`, ChatView.swift:3070-3101):
 * its cards where Hermes could draw them, the plugin's Markdown where it
 * couldn't, and "Updated below" where a later live card replaced this one.
 */
@Composable
private fun AssistantCardBoard(
    board: CardBoard,
    rowId: String,
    liveRows: Map<String, String>,
    readPreview: (suspend (String) -> String?)?,
    isComplete: Boolean,
    imageLoader: coil3.ImageLoader?,
    resolvePicture: (String) -> String?,
    onOpenPicture: (String) -> Unit,
) {
    val markdown = board.markdown
    if (board.cards.isEmpty() && markdown != null) {
        MarkdownContent(
            content = markdown,
            modifier = Modifier.fillMaxWidth(),
            readPreview = readPreview,
            isComplete = isComplete,
            imageLoader = imageLoader,
            resolvePicture = resolvePicture,
            onOpenPicture = onOpenPicture,
        )
        return
    }
    val current = Cards.current(board.cards, rowId, liveRows)
    if (current.isEmpty()) {
        LiveUpdatedLine(board.cards.firstOrNull()?.title)
    } else {
        CardBoardView(cards = current, tabs = board.tabs)
    }
}

@Composable
private fun SystemMessage(text: String, modifier: Modifier = Modifier) {
    val device by ChatDeviceSettings.values.collectAsStateWithLifecycle()
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall.copy(
            fontFamily = device.fontStyle.fontFamily(),
            fontWeight = device.fontStyle.bodyFontWeight(),
            fontSize = MaterialTheme.typography.bodySmall.fontSize * device.textSize.scale,
        ),
        color = ConduitColors.TextSecondary,
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}

@Composable
private fun CollapsibleRow(
    label: String,
    body: String,
    monospace: Boolean,
    /** Detailed steps open themselves; Summary keeps them folded. */
    initiallyExpanded: Boolean = false,
) {
    val device by ChatDeviceSettings.values.collectAsStateWithLifecycle()
    var expanded by remember(label, initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(app.conduit.android.ui.theme.ConduitColors.overlay(0.05f), RoundedCornerShape(22.dp))
                .border(0.5.dp, app.conduit.android.ui.theme.ConduitColors.overlay(0.07f), RoundedCornerShape(22.dp))
                .clickable { expanded = !expanded }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = tr(label),
                color = ConduitColors.TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.weight(1f))
            Icon(
                ConduitIcons.ChevronDown,
                contentDescription = null,
                tint = ConduitColors.TextTertiary,
                modifier = Modifier
                    .size(11.dp)
                    .rotate(if (expanded) 180f else 0f),
            )
        }
        AnimatedVisibility(visible = expanded) {
            Surface(shape = RoundedCornerShape(16.dp), color = ConduitColors.SurfaceVariant, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text(
                    text = body.ifEmpty { "…" },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = if (monospace) FontFamily.Monospace else device.fontStyle.fontFamily(),
                    fontWeight = if (monospace) null else device.fontStyle.bodyFontWeight(),
                    fontSize = MaterialTheme.typography.bodySmall.fontSize * device.textSize.scale,
                    color = ConduitColors.TextSecondary,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
    }
}

@Composable
private fun formatMessageTime(timestamp: Double?): String {
    val context = LocalContext.current
    val epochMs = remember(timestamp) {
        timestamp?.let { (if (it > 1e12) it else it * 1000).toLong() } ?: System.currentTimeMillis()
    }
    return DateFormat.getTimeFormat(context).format(Date(epochMs))
}

/**
 * A sent message's pictures and files, under its words and leading-aligned
 * with them (iOS `UserMessageContent`, ChatView.swift:2290-2310; the files
 * follow the pictures, `UserAttachmentPreviews`, ChatView.swift:2337-2376).
 *
 * One picture shows whole: 224 pt wide at its own shape, cropped to fill
 * (`imagePreview`, ChatView.swift:2720-2745). Two or more go as the iOS
 * mosaic of at most four tiles, the fourth saying "+N" past four
 * (`PictureGrid`, PictureGrid.swift:9-116). A tap opens the viewer there.
 */
@Composable
private fun UserAttachmentPreviews(
    attachments: List<Attachment>,
    imageLoader: coil3.ImageLoader?,
    onOpenPicture: (String) -> Unit,
) {
    val pictures = attachments.filter { it.kind == AttachmentKind.Image }
    // iOS stacks the reply's text, its pictures and its files 9 pt apart
    // (VStack(spacing: 9), ChatView.swift:2296-2310).
    Column(
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        if (pictures.size > 1) {
            PictureMosaic(
                pictures = pictures,
                imageLoader = imageLoader,
                onOpenPicture = onOpenPicture,
            )
        }
        attachments.forEach { attachment ->
            if (attachment.kind == AttachmentKind.Image) {
                if (pictures.size == 1) {
                    UserPicturePreview(
                        attachment = attachment,
                        imageLoader = imageLoader,
                        onOpenPicture = onOpenPicture,
                    )
                }
            } else {
                UserDocumentPreview(attachment)
            }
        }
    }
}

/** The mosaic's plans in dp, filled with the pictures it shows. */
@Composable
private fun PictureMosaic(
    pictures: List<Attachment>,
    imageLoader: coil3.ImageLoader?,
    onOpenPicture: (String) -> Unit,
) {
    val shown = PictureGridLayout.shownCount(pictures.size)
    val more = PictureGridLayout.moreCount(pictures.size)
    BoxWithConstraints(modifier = Modifier.widthIn(max = PictureGridLayout.MAX_WIDTH.dp)) {
        val plan = remember(maxWidth, shown) { PictureGridLayout.plan(shown, maxWidth.value) }
        Box(
            modifier = Modifier
                .size(plan.width.dp, plan.height.dp)
                .clip(RoundedCornerShape(PictureGridLayout.CORNER.dp)),
        ) {
            plan.tiles.forEachIndexed { index, tile ->
                PictureTile(
                    attachment = pictures[index],
                    more = if (index == plan.tiles.lastIndex) more else null,
                    imageLoader = imageLoader,
                    onOpenPicture = onOpenPicture,
                    modifier = Modifier
                        .offset(tile.x.dp, tile.y.dp)
                        .size(tile.width.dp, tile.height.dp),
                )
            }
        }
    }
}

/**
 * One mosaic tile: the picture cropped to fill it, the tile's own corners
 * inside the mosaic, its hairline rim, and the "+N" veil on the last tile
 * shown (`PictureTileImage` / `PictureGridMoreBadge`, PictureGrid.swift:152-190).
 * A tile still loading, or one that won't, keeps the same square with its
 * spinner or symbol (`PictureTilePlaceholder`).
 */
@Composable
private fun PictureTile(
    attachment: Attachment,
    more: Int?,
    imageLoader: coil3.ImageLoader?,
    onOpenPicture: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tileShape = RoundedCornerShape(PictureGridLayout.TILE_CORNER.dp)
    var state by remember(attachment.uri) { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }
    Box(
        modifier = modifier
            .clip(tileShape)
            .border(1.dp, Color.White.copy(alpha = AttachmentPictureLayout.RIM_ALPHA), tileShape)
            .clickable { onOpenPicture(attachment.uri) },
        contentAlignment = Alignment.Center,
    ) {
        PictureTilePlaceholder(
            state = when {
                attachment.uri.isEmpty() -> PictureState.Attached
                state is AsyncImagePainter.State.Error -> PictureState.Unavailable
                state is AsyncImagePainter.State.Success -> PictureState.Loaded
                else -> PictureState.Loading
            },
        )
        if (attachment.uri.isNotEmpty()) {
            AsyncImage(
                model = attachment.uri,
                contentDescription = attachment.displayName,
                imageLoader = imageLoader ?: SingletonImageLoader.get(LocalContext.current),
                contentScale = ContentScale.Crop,
                onState = { state = it },
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (more != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = PictureGridLayout.BADGE_ALPHA), tileShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "+$more",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/** What a picture's place shows before (or instead of) the picture itself. */
private enum class PictureState { Loading, Loaded, Unavailable, Attached }

/**
 * A tile's backing while its picture loads or when it won't: the tile filled
 * with the accent's white veil and a spinner or a symbol in it (iOS
 * `PictureTilePlaceholder`, PictureGrid.swift:127-150). A loaded tile draws
 * nothing of its own.
 */
@Composable
private fun PictureTilePlaceholder(state: PictureState) {
    if (state == PictureState.Loaded) return
    Box(
        modifier = Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.13f)),
        contentAlignment = Alignment.Center,
    ) {
        if (state == PictureState.Loading) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.dp,
                modifier = Modifier.size(20.dp),
            )
        } else {
            Icon(
                imageVector = if (state == PictureState.Unavailable) Icons.Filled.BrokenImage else Icons.Filled.Image,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * One picture of a message: 224 pt wide at the picture's own shape, cropped
 * to fill, 14 pt corners and a hairline rim over the accent bubble (iOS
 * `imagePreview` / `previewHeight(for:)`, ChatView.swift:2720-2745). While it
 * loads, or when it won't, its place says so (iOS `placeholder` and the
 * unavailable label, ChatView.swift:2570-2600).
 */
@Composable
private fun UserPicturePreview(
    attachment: Attachment,
    imageLoader: coil3.ImageLoader?,
    onOpenPicture: (String) -> Unit,
) {
    var intrinsic by remember(attachment.uri) { mutableStateOf(Size.Zero) }
    val height = if (intrinsic.width > 0f && intrinsic.height > 0f) {
        AttachmentPictureLayout.previewHeight(intrinsic.width, intrinsic.height)
    } else {
        AttachmentPictureLayout.previewHeight()
    }
    val shape = RoundedCornerShape(AttachmentPictureLayout.CORNER.dp)
    val modifier = Modifier
        .size(AttachmentPictureLayout.WIDTH.dp, height.dp)
        .clip(shape)
        .border(1.dp, Color.White.copy(alpha = AttachmentPictureLayout.RIM_ALPHA), shape)
        .clickable { onOpenPicture(attachment.uri) }
    if (attachment.uri.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            PictureChip(PictureState.Attached)
        }
        return
    }
    SubcomposeAsyncImage(
        model = attachment.uri,
        contentDescription = attachment.displayName,
        imageLoader = imageLoader ?: SingletonImageLoader.get(LocalContext.current),
        modifier = modifier,
        contentScale = ContentScale.Crop,
        onSuccess = { state -> intrinsic = state.painter.intrinsicSize },
        loading = {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                PictureChip(PictureState.Loading)
            }
        },
        error = {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                PictureChip(PictureState.Unavailable)
            }
        },
    )
}

/**
 * The small capsule a picture's place says "Loading image…", "Image
 * unavailable" or "Image attached" in (iOS' label, ChatView.swift:2575-2590).
 */
@Composable
private fun PictureChip(state: PictureState) {
    Row(
        modifier = Modifier
            .background(Color.White.copy(alpha = 0.13f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state == PictureState.Loading) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 1.5.dp,
                modifier = Modifier.size(12.dp),
            )
        } else {
            Icon(
                imageVector = if (state == PictureState.Unavailable) Icons.Filled.BrokenImage else Icons.Filled.Image,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.size(14.dp),
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = when (state) {
                PictureState.Loading -> tr("Loading image…")
                PictureState.Unavailable -> tr("Image unavailable")
                else -> tr("Image attached")
            },
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/**
 * A file that isn't a picture, under the message's pictures (iOS
 * `UserDocumentAttachmentChip`'s chip, ChatView.swift:2795-2860): its name
 * and type on the accent bubble's white veil.
 */
@Composable
private fun UserDocumentPreview(attachment: Attachment) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.Description,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.85f),
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = AttachmentTypePolicy.displayName(attachment),
                color = Color.White,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = AttachmentTypePolicy.detailLabel(attachment),
                color = Color.White.copy(alpha = 0.75f),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
