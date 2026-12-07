package app.conduit.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VolumeUp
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

    /** iOS `hand.raised.fill` (Interrupt). */
    val Interrupt: ImageVector = buildIcon("Interrupt") {
        // Palm.
        moveTo(5f, 11f); lineTo(5f, 16f); arcTo(7f, 7f, 0f, false, true, 19f, 16f)
        lineTo(19f, 11f); lineTo(17f, 11f); lineTo(17f, 16f); arcTo(5f, 5f, 0f, false, true, 7f, 16f)
        lineTo(7f, 11f); close()
        // Fingers.
        moveTo(7f, 4f); lineTo(9f, 4f); lineTo(9f, 12f); lineTo(7f, 12f); close()
        moveTo(10f, 2f); lineTo(12f, 2f); lineTo(12f, 12f); lineTo(10f, 12f); close()
        moveTo(13f, 3f); lineTo(15f, 3f); lineTo(15f, 12f); lineTo(13f, 12f); close()
        moveTo(16f, 5f); lineTo(18f, 5f); lineTo(18f, 12f); lineTo(16f, 12f); close()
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
 * The row under a message, copied from iOS `AssistantBubble`'s footer
 * (`ChatView.swift:3428-3462`): React, Copy, Quote, Branch and Read Aloud,
 * then the ⋯ menu; a sent message's row is its time, Copy and ⋯
 * (`ChatView.swift:1780-1788`). Each glyph is small and muted, as iOS draws
 * them `.scaledFont(.subheadline.weight(.semibold))` in `.secondary`.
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
    onBranch: () -> Unit = { comingSoon() },
    onReadAloud: () -> Unit = { comingSoon() },
    onPinReply: () -> Unit = { comingSoon() },
    onRetry: () -> Unit = { comingSoon() },
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (role == Role.User) Arrangement.End else Arrangement.Start,
    ) {
        if (role == Role.User) {
            Text(
                text = timestamp,
                color = ConduitColors.Accent.copy(alpha = 0.70f),
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(end = 4.dp),
            )
            SmallActionButton("Copy", Icons.Filled.ContentCopy, onCopy)
            MessageMoreMenu(
                role = role,
                onQuote = onQuote,
                onBranch = onBranch,
                onPinReply = onPinReply,
                onRetry = onRetry,
            )
            return@Row
        }

        // A reply's row, in iOS order (ChatView.swift:3448-3460), at the
        // reading column's trailing edge after a Spacer, as the HStack draws it.
        Spacer(Modifier.weight(1f))
        SmallActionButton(
            contentDescription = if (mine == null) "React to this response" else "Change your reaction",
            icon = MessageActionIcons.React,
            onClick = onReact,
            enabled = canReact,
            tint = if (mine != null) ConduitColors.Accent else ConduitColors.TextSecondary.copy(alpha = 0.75f),
        )
        SmallActionButton("Copy response", Icons.Filled.ContentCopy, onCopy)
        SmallActionButton("Quote", MessageActionIcons.Quote, onQuote)
        SmallActionButton("Branch", Icons.Filled.AccountTree, onBranch)
        SmallActionButton("Read response aloud", Icons.Filled.VolumeUp, onReadAloud)
        MessageMoreMenu(
            role = role,
            onQuote = onQuote,
            onBranch = onBranch,
            onPinReply = onPinReply,
            onRetry = onRetry,
        )
    }
}

/** One small muted footer glyph in its 40 pt touch target. */
@Composable
private fun SmallActionButton(
    contentDescription: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tint: Color = ConduitColors.TextSecondary.copy(alpha = 0.75f),
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else tint.copy(alpha = 0.4f),
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * The ⋯ at the end of a row (iOS `AssistantMessageMoreMenu`,
 * ChatView.swift:3174; `UserMessageMoreMenu`, ChatView.swift:1999): Quote,
 * Branch, Pin reply and Retry on a reply; Quote and Edit and resend on a sent
 * message.
 */
@Composable
private fun MessageMoreMenu(
    role: Role,
    onQuote: () -> Unit,
    onBranch: () -> Unit,
    onPinReply: () -> Unit,
    onRetry: () -> Unit,
) {
    var moreOpen by remember { mutableStateOf(false) }
    Box {
        SmallActionButton("More", MessageActionIcons.More, onClick = { moreOpen = true })
        DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
            DropdownMenuItem(
                text = { Text("Quote") },
                leadingIcon = { Icon(MessageActionIcons.Quote, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = { moreOpen = false; onQuote() },
            )
            if (role == Role.Assistant) {
                DropdownMenuItem(
                    text = { Text("Branch") },
                    leadingIcon = { Icon(Icons.Filled.AccountTree, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = { moreOpen = false; onBranch() },
                )
                DropdownMenuItem(
                    text = { Text("Pin reply") },
                    leadingIcon = { Icon(Icons.Filled.PushPin, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = { moreOpen = false; onPinReply() },
                )
                DropdownMenuItem(
                    text = { Text("Retry") },
                    leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = { moreOpen = false; onRetry() },
                )
            } else {
                DropdownMenuItem(
                    text = { Text("Edit and resend") },
                    leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = { moreOpen = false; comingSoon() },
                )
            }
        }
    }
}
