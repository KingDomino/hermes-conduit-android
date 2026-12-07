package app.conduit.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.outlined.InsertEmoticon
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import app.conduit.android.proto.MessageReaction
import app.conduit.android.proto.Role
import app.conduit.android.ui.theme.ConduitColors

/**
 * The message actions copied from iOS `ChatView.swift`: the row under each
 * message (React, Copy, more) and the long-press menu (Copy, Quote, React).
 * Branch and Read Aloud are out of Plan 2's scope and are not offered.
 */
object MessageActionIcons {
    /** iOS `face.smiling` (React). */
    val React: ImageVector = Icons.Outlined.InsertEmoticon

    /** iOS `steeringwheel` (Steer). */
    val Steer: ImageVector = steeringWheel("Steer")

    /** iOS `text.line.last.and.arrowtriangle.forward` (Queue). */
    val Queue: ImageVector = queueIcon("Queue")

    /** iOS `ellipsis`. */
    val More: ImageVector = buildIcon("More") {
        dot(5f, 12f); dot(12f, 12f); dot(19f, 12f)
    }

    /** iOS `quote.bubble` / `text.quote`. */
    val Quote: ImageVector = Icons.Filled.FormatQuote

    private fun steeringWheel(name: String): ImageVector = buildIcon(name) {
        // Outer ring (even-odd: outer circle forward, inner circle back).
        moveTo(12f, 2f)
        arcTo(10f, 10f, 0f, false, true, 12f, 22f)
        arcTo(10f, 10f, 0f, false, true, 12f, 2f)
        close()
        moveTo(12f, 4.2f)
        arcTo(7.8f, 7.8f, 0f, false, false, 12f, 19.8f)
        arcTo(7.8f, 7.8f, 0f, false, false, 12f, 4.2f)
        close()
        // Spokes.
        moveTo(11.3f, 2.2f); lineTo(12.7f, 2.2f); lineTo(12.7f, 11f); lineTo(11.3f, 11f); close()
        moveTo(2.6f, 13.6f); lineTo(11f, 11.9f); lineTo(11.4f, 13.3f); lineTo(3f, 15f); close()
        moveTo(21.4f, 13.6f); lineTo(13f, 11.9f); lineTo(12.6f, 13.3f); lineTo(21f, 15f); close()
    }

    private fun queueIcon(name: String): ImageVector = buildIcon(name) {
        // Three queued lines.
        moveTo(3f, 5f); horizontalLineTo(13f); verticalLineTo(7f); horizontalLineTo(3f); close()
        moveTo(3f, 10f); horizontalLineTo(11f); verticalLineTo(12f); horizontalLineTo(3f); close()
        moveTo(3f, 15f); horizontalLineTo(9f); verticalLineTo(17f); horizontalLineTo(3f); close()
        // The turn that follows.
        moveTo(15f, 12f); lineTo(21f, 16f); lineTo(15f, 20f); close()
    }

    private fun PathBuilder.dot(cx: Float, cy: Float, r: Float = 1.8f) {
        moveTo(cx - r, cy)
        arcTo(r, r, 0f, false, true, cx + r, cy)
        arcTo(r, r, 0f, false, true, cx - r, cy)
        close()
    }

    private fun buildIcon(name: String, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = SolidColor(Color.Black),
                pathFillType = PathFillType.EvenOdd,
                pathBuilder = block,
            )
        }.build()
}

/** One chip per emoji, both authors' picks of it sharing a count (iOS `MessageReactionChips`). */
@Composable
fun ReactionChips(
    reactions: List<MessageReaction>,
    modifier: Modifier = Modifier,
    onTap: (() -> Unit)? = null,
) {
    if (reactions.isEmpty()) return
    val order = mutableListOf<String>()
    val byEmoji = mutableMapOf<String, MutableList<MessageReaction>>()
    reactions.forEach { reaction ->
        if (byEmoji[reaction.emoji] == null) order += reaction.emoji
        byEmoji.getOrPut(reaction.emoji) { mutableListOf() } += reaction
    }
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        order.forEach { emoji ->
            val entries = byEmoji[emoji].orEmpty()
            val includesUser = entries.any { it.isFromUser }
            Box(
                modifier = Modifier
                    .background(ConduitColors.Surface, CircleShape)
                    .border(
                        width = 1.dp,
                        color = if (includesUser) ConduitColors.Accent.copy(alpha = 0.7f)
                        else ConduitColors.TextSecondary.copy(alpha = 0.2f),
                        shape = CircleShape,
                    )
                    .then(if (onTap != null) Modifier.clickable { onTap() } else Modifier),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = emoji, style = MaterialTheme.typography.bodyMedium)
                    if (entries.size > 1) {
                        Text(
                            text = entries.size.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = ConduitColors.TextSecondary,
                        )
                    }
                }
            }
        }
    }
}

/** The Tapback bar: six reactions in a row (iOS `TapbackPicker`); the chosen one is circled. */
@Composable
fun TapbackPicker(
    selected: String?,
    modifier: Modifier = Modifier,
    onPick: (String) -> Unit,
) {
    Row(modifier = modifier.padding(horizontal = 6.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        MessageReaction.tapbacks.forEach { emoji ->
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .then(
                        if (emoji == selected) Modifier.background(ConduitColors.Accent.copy(alpha = 0.22f), CircleShape)
                        else Modifier,
                    )
                    .clickable { onPick(emoji) },
                contentAlignment = Alignment.Center,
            ) {
                Text(text = emoji, style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}

/**
 * The long-press menu on a message: Copy, Quote, React (the plan's Task 2.1).
 * React shows the tapback bar in place of the rows.
 */
@Composable
fun MessageLongPressMenu(
    expanded: Boolean,
    role: Role,
    canReact: Boolean,
    selectedEmoji: String?,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onQuote: () -> Unit,
    onReact: (String) -> Unit,
) {
    var picking by remember(expanded) { mutableStateOf(false) }
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (!picking) {
            DropdownMenuItem(
                text = { Text("Copy") },
                leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = { onCopy(); onDismiss() },
            )
            DropdownMenuItem(
                text = { Text("Quote") },
                leadingIcon = { Icon(MessageActionIcons.Quote, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = { onQuote(); onDismiss() },
            )
            if (role == Role.Assistant) {
                DropdownMenuItem(
                    text = { Text("React") },
                    leadingIcon = { Icon(MessageActionIcons.React, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    enabled = canReact,
                    onClick = { picking = true },
                )
            }
        } else {
            TapbackPicker(selected = selectedEmoji) { emoji ->
                onReact(emoji)
                onDismiss()
            }
        }
    }
}

/**
 * The row under a message, in iOS order (`ChatView.swift:3438-3481`): the time,
 * then React, Copy and the ⋯ menu (Quote). Branch and Read Aloud are hidden.
 */
@Composable
fun MessageActionsRow(
    role: Role,
    timestamp: String,
    canReact: Boolean,
    mine: String?,
    onReact: () -> Unit,
    onCopy: () -> Unit,
    onQuote: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (role == Role.User) Arrangement.End else Arrangement.Start,
    ) {
        if (role != Role.User) {
            Text(
                text = timestamp,
                style = MaterialTheme.typography.labelSmall,
                color = ConduitColors.Accent,
                modifier = Modifier.padding(start = 4.dp),
            )
            Spacer(Modifier.weight(1f))
        }
        if (role == Role.Assistant) {
            IconButton(onClick = onReact, enabled = canReact) {
                Icon(
                    imageVector = MessageActionIcons.React,
                    contentDescription = if (mine == null) "React to this response" else "Change your reaction",
                    tint = if (mine != null) ConduitColors.Accent else ConduitColors.TextSecondary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        if (role == Role.User) {
            Text(
                text = timestamp,
                style = MaterialTheme.typography.labelSmall,
                color = ConduitColors.TextSecondary,
                modifier = Modifier.padding(end = 4.dp),
            )
        }
        IconButton(onClick = onCopy) {
            Icon(
                imageVector = Icons.Filled.ContentCopy,
                contentDescription = "Copy",
                tint = ConduitColors.TextSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
        var moreOpen by remember { mutableStateOf(false) }
        Box {
            IconButton(onClick = { moreOpen = true }) {
                Icon(
                    imageVector = MessageActionIcons.More,
                    contentDescription = "More",
                    tint = ConduitColors.TextSecondary,
                    modifier = Modifier.size(22.dp),
                )
            }
            DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Quote") },
                    leadingIcon = { Icon(MessageActionIcons.Quote, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = { moreOpen = false; onQuote() },
                )
            }
        }
    }
}
