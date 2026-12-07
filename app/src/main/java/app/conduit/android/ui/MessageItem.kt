package app.conduit.android.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.conduit.android.data.Attachment
import app.conduit.android.data.AttachmentKind
import app.conduit.android.data.AttachmentTypePolicy
import app.conduit.android.proto.ChatMessage
import app.conduit.android.proto.Role
import app.conduit.android.ui.theme.ConduitColors
import coil3.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    readPreview: (suspend (String) -> String?)? = null,
    isComplete: Boolean = true,
    /** Signs the dashboard's pictures; the platform loader when null. */
    imageLoader: coil3.ImageLoader? = null,
    /** Resolves a reply picture against the dashboard. */
    resolvePicture: (String) -> String? = { it },
    /** A tap on any picture opens the full-screen viewer at it. */
    onOpenPicture: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    when (message.role) {
        Role.User -> UserBubble(
            message = message,
            canReact = canReact,
            onQuote = onQuote,
            onReact = onReact,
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
            readPreview = readPreview,
            isComplete = isComplete,
            imageLoader = imageLoader,
            resolvePicture = resolvePicture,
            onOpenPicture = onOpenPicture,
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
 */
@Composable
private fun UserBubble(
    message: ChatMessage,
    canReact: Boolean,
    onQuote: (String) -> Unit,
    onReact: (String) -> Unit,
    readPreview: (suspend (String) -> String?)?,
    isComplete: Boolean,
    imageLoader: coil3.ImageLoader?,
    resolvePicture: (String) -> String?,
    onOpenPicture: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    var menuOpen by remember { mutableStateOf(false) }
    val reply = remember(message.text) { ReplyQuoteEnvelope.parse(message.text) }
    val displayText = reply?.message ?: message.text
    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        Box {
            Box(
                modifier = Modifier
                    .widthIn(max = 320.dp)
                    .padding(vertical = 4.dp)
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
                    .combinedClickable(onClick = {}, onLongClick = { menuOpen = true }),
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
                            modifier = Modifier.fillMaxWidth(),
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
                text = "Sends when connected",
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
                    text = "Replying to",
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
    readPreview: (suspend (String) -> String?)?,
    isComplete: Boolean,
    imageLoader: coil3.ImageLoader?,
    resolvePicture: (String) -> String?,
    onOpenPicture: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    var menuOpen by remember { mutableStateOf(false) }
    var pickerOpen by remember { mutableStateOf(false) }
    val mine = message.reactions.firstOrNull { it.isFromUser }?.emoji
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 0.dp)) {
        Box {
            Column(
                modifier = Modifier.fillMaxWidth().combinedClickable(onClick = {}, onLongClick = { menuOpen = true }),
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
                    }
                }
                message.reasoning?.takeIf { it.isNotBlank() }?.let { CollapsibleRow(label = "Thinking", body = it, monospace = false) }
                if (message.tools.isNotEmpty()) {
                    CollapsibleRow(label = "${message.tools.size} steps", body = message.tools.joinToString("\n") { it.name }, monospace = true)
                }
                if (message.text.isNotEmpty()) {
                    MarkdownContent(
                        content = message.text,
                        modifier = Modifier.fillMaxWidth(),
                        readPreview = readPreview,
                        isComplete = isComplete,
                        imageLoader = imageLoader,
                        resolvePicture = resolvePicture,
                        onOpenPicture = onOpenPicture,
                    )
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
                onTap = if (canReact) ({ pickerOpen = true }) else null,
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
                onReact = { pickerOpen = true },
                onCopy = { clipboard.setText(AnnotatedString(message.text)) },
                onQuote = { onReply(message.text) },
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

@Composable
private fun SystemMessage(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = ConduitColors.TextSecondary,
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}

@Composable
private fun CollapsibleRow(label: String, body: String, monospace: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(22.dp))
                .border(0.5.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(22.dp))
                .clickable { expanded = !expanded }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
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
                    fontFamily = if (monospace) FontFamily.Monospace else null,
                    color = ConduitColors.TextSecondary,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
    }
}

private fun formatMessageTime(timestamp: Double?): String {
    val epochMs = timestamp?.let { (if (it > 1e12) it else it * 1000).toLong() } ?: System.currentTimeMillis()
    return SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(epochMs))
}

/**
 * A sent message's pictures and files, under its words (iOS
 * `UserAttachmentPreviews`, ChatView.swift:2330-2375): one picture shows
 * whole; two or more go as a mosaic of at most four tiles, the fourth
 * saying "+N" past four (`PictureGrid`, PictureGrid.swift:1-70). A tap opens
 * the picture viewer there.
 */
@Composable
private fun UserAttachmentPreviews(
    attachments: List<Attachment>,
    imageLoader: coil3.ImageLoader?,
    onOpenPicture: (String) -> Unit,
) {
    val pictures = attachments.filter { it.kind == AttachmentKind.Image }
    if (pictures.isNotEmpty()) {
        val shown = pictures.take(4)
        val more = if (pictures.size > 4) pictures.size - 4 + 1 else null
        if (shown.size == 1) {
            val picture = shown.first()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onOpenPicture(picture.uri) },
            ) {
                LocalAsyncImage(
                    model = picture.uri,
                    contentDescription = picture.displayName,
                    imageLoader = imageLoader,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                shown.chunked(2).forEachIndexed { rowIndex, row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        row.forEachIndexed { columnIndex, picture ->
                            val index = rowIndex * 2 + columnIndex
                            val isLast = index == shown.lastIndex
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(110.dp)
                                    .clip(RoundedCornerShape(if (shown.size == 2) 14.dp else 6.dp))
                                    .clickable { onOpenPicture(picture.uri) },
                                contentAlignment = Alignment.Center,
                            ) {
                                LocalAsyncImage(
                                    model = picture.uri,
                                    contentDescription = picture.displayName,
                                    imageLoader = imageLoader,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                if (isLast && more != null) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color.Black.copy(alpha = 0.5f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "+$more",
                                            color = Color.White,
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.SemiBold,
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
    attachments.filter { it.kind != AttachmentKind.Image }.forEach { attachment ->
        Row(
            modifier = Modifier
                .padding(top = 6.dp)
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
}

/** A picture with the loader when one is given, else the platform's. */
@Composable
private fun LocalAsyncImage(
    model: Any?,
    contentDescription: String?,
    imageLoader: coil3.ImageLoader?,
    contentScale: ContentScale,
    modifier: Modifier,
) {
    if (imageLoader != null) {
        AsyncImage(
            model = model,
            contentDescription = contentDescription,
            imageLoader = imageLoader,
            contentScale = contentScale,
            modifier = modifier,
        )
    } else {
        AsyncImage(
            model = model,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier,
        )
    }
}
