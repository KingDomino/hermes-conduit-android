package app.conduit.android.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.DropdownMenu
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.conduit.android.proto.ChatMessage
import app.conduit.android.proto.Role
import app.conduit.android.ui.theme.ConduitColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * One transcript row with the iOS action row under it:
 * `ChatView.swift:1754` (user bubble: time, Copy, ⋯) and
 * `ChatView.swift:3384` (reply: time, React, Copy, ⋯ — Read Aloud hidden).
 */
@Composable
fun MessageItem(
    message: ChatMessage,
    canReact: Boolean = false,
    onQuote: (String) -> Unit = {},
    onReact: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    when (message.role) {
        Role.User -> UserBubble(
            message = message,
            canReact = canReact,
            onQuote = onQuote,
            onReact = onReact,
            modifier = modifier,
        )
        Role.Assistant -> AssistantMessage(
            message = message,
            canReact = canReact,
            onQuote = onQuote,
            onReact = onReact,
            modifier = modifier,
        )
        Role.System -> SystemMessage(message.text, modifier)
    }
}

/** User bubble: right-aligned, amber gradient, time + Copy + ⋯ below (iOS `UserBubble`). */
@Composable
private fun UserBubble(
    message: ChatMessage,
    canReact: Boolean,
    onQuote: (String) -> Unit,
    onReact: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    var menuOpen by remember { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        Box {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color.Transparent,
                modifier = Modifier
                    .widthIn(max = 320.dp)
                    .padding(vertical = 4.dp)
                    .combinedClickable(onClick = {}, onLongClick = { menuOpen = true }),
            ) {
                Box(
                    modifier = Modifier.background(
                        Brush.linearGradient(
                            colors = listOf(ConduitColors.UserBubble, ConduitColors.UserBubbleShade),
                        ),
                        shape = RoundedCornerShape(18.dp),
                    ),
                ) {
                    Text(
                        text = message.text,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
            MessageLongPressMenu(
                expanded = menuOpen,
                role = Role.User,
                canReact = canReact,
                selectedEmoji = message.reactions.firstOrNull { it.isFromUser }?.emoji,
                onDismiss = { menuOpen = false },
                onCopy = { clipboard.setText(AnnotatedString(message.text)) },
                onQuote = { onQuote(message.text) },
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
            onCopy = { clipboard.setText(AnnotatedString(message.text)) },
            onQuote = { onQuote(message.text) },
        )
    }
}

/** Assistant text full-width Markdown + collapsed reasoning + tool steps + iOS action row. */
@Composable
private fun AssistantMessage(
    message: ChatMessage,
    canReact: Boolean,
    onQuote: (String) -> Unit,
    onReact: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    var menuOpen by remember { mutableStateOf(false) }
    var pickerOpen by remember { mutableStateOf(false) }
    val mine = message.reactions.firstOrNull { it.isFromUser }?.emoji
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Box {
            Column(
                modifier = Modifier.fillMaxWidth().combinedClickable(onClick = {}, onLongClick = { menuOpen = true }),
            ) {
                // iOS: message header (avatar, name, time in amber small text)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) {
                    Surface(shape = CircleShape, color = ConduitColors.Accent, modifier = Modifier.size(28.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("H", color = ConduitColors.Background, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(text = "Hermes", color = ConduitColors.TextPrimary, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = formatMessageTime(message.timestamp),
                        color = ConduitColors.Accent,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                message.reasoning?.takeIf { it.isNotBlank() }?.let { CollapsibleRow(label = "Thinking", body = it, monospace = false) }
                if (message.tools.isNotEmpty()) {
                    CollapsibleRow(label = "${message.tools.size} steps", body = message.tools.joinToString("\n") { it.name }, monospace = true)
                }
                if (message.text.isNotEmpty()) {
                    MarkdownContent(content = message.text, modifier = Modifier.fillMaxWidth())
                }
            }
            MessageLongPressMenu(
                expanded = menuOpen,
                role = Role.Assistant,
                canReact = canReact,
                selectedEmoji = mine,
                onDismiss = { menuOpen = false },
                onCopy = { clipboard.setText(AnnotatedString(message.text)) },
                onQuote = { onQuote(message.text) },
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
        MessageActionsRow(
            role = Role.Assistant,
            timestamp = formatMessageTime(message.timestamp),
            canReact = canReact,
            mine = mine,
            onReact = { pickerOpen = true },
            onCopy = { clipboard.setText(AnnotatedString(message.text)) },
            onQuote = { onQuote(message.text) },
        )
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
            modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = label, style = MaterialTheme.typography.labelMedium, color = ConduitColors.TextSecondary)
            Spacer(Modifier.width(4.dp))
            Text(text = if (expanded) "v" else ">", style = MaterialTheme.typography.labelSmall, color = ConduitColors.TextSecondary)
        }
        AnimatedVisibility(visible = expanded) {
            Surface(shape = RoundedCornerShape(8.dp), color = ConduitColors.SurfaceVariant, modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
                Text(
                    text = body.ifEmpty { "…" },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = if (monospace) FontFamily.Monospace else null,
                    color = ConduitColors.TextSecondary,
                    modifier = Modifier.padding(8.dp),
                )
            }
        }
    }
}

private fun formatMessageTime(timestamp: Double?): String {
    val epochMs = timestamp?.let { (if (it > 1e12) it else it * 1000).toLong() } ?: System.currentTimeMillis()
    return SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(epochMs))
}
