package app.conduit.android.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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

/** One transcript row. */
@Composable
fun MessageItem(message: ChatMessage, modifier: Modifier = Modifier) {
    when (message.role) {
        Role.User -> UserBubble(message.text, message.timestamp, modifier)
        Role.Assistant -> AssistantMessage(message, modifier)
        Role.System -> SystemMessage(message.text, modifier)
    }
}

/** User bubble: right-aligned, amber gradient (iOS conduitUserBubble -> conduitUserBubbleShade), time below. */
@Composable
private fun UserBubble(text: String, timestamp: Double?, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color.Transparent,
            modifier = Modifier.widthIn(max = 320.dp).padding(vertical = 4.dp),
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
                    text = text,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
        Text(
            text = formatMessageTime(timestamp),
            style = MaterialTheme.typography.labelSmall,
            color = ConduitColors.TextSecondary,
            modifier = Modifier.padding(end = 8.dp),
        )
    }
}

/** Assistant text full-width Markdown + collapsed reasoning + tool steps + action row (Copy icon). */
@Composable
private fun AssistantMessage(message: ChatMessage, modifier: Modifier = Modifier) {
    val clipboard = LocalClipboardManager.current
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 6.dp)) {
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
        // Action row: only Copy for now (iOS uses doc.on.doc icon)
        Row(modifier = Modifier.padding(top = 4.dp)) {
            IconButton(onClick = { clipboard.setText(AnnotatedString(message.text)) }) {
                Icon(
                    imageVector = Icons.Filled.ContentCopy,
                    contentDescription = "Copy",
                    tint = ConduitColors.TextSecondary,
                    modifier = Modifier.size(20.dp),
                )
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
