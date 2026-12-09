package app.conduit.android.ui

import app.conduit.android.data.tr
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.conduit.android.proto.MessageReaction
import app.conduit.android.proto.Role
import app.conduit.android.ui.theme.ConduitColors

/**
 * The message actions copied from iOS `ChatView.swift`: the row under each
 * message (React, Copy, more) and the long-press menu (Copy, Quote, React).
 * Branch and Read Aloud are out of Plan 2's scope and are not offered.
 *
 * Every glyph is a thin outline drawn in [ConduitIcons] from the SF Symbol
 * iOS names at the same button (the citation on each one below).
 */
object MessageActionIcons {
    /** iOS `face.smiling` (React). */
    val React: ImageVector = ConduitIcons.Smile

    /** iOS `steeringwheel` (Steer). */
    val Steer: ImageVector = steeringWheel("Steer")

    /** iOS `text.line.last.and.arrowtriangle.forward` (Queue). */
    val Queue: ImageVector = queueIcon("Queue")

    /** iOS `ellipsis`, the row's More menu (ChatView.swift:3245). */
    val More: ImageVector = ConduitIcons.Ellipsis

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

    /** iOS `quote.bubble` (ChatView.swift:3197). */
    val Quote: ImageVector = ConduitIcons.QuoteBubble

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
                text = { Text(tr("Copy")) },
                leadingIcon = { Icon(ConduitIcons.Copy, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = { onCopy(); onDismiss() },
            )
            DropdownMenuItem(
                text = { Text(tr("Quote")) },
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
 * (`ChatView.swift:3438-3481`): React, Copy, Quote, Branch, Read Aloud and
 * then the ⋯ menu; a sent message's row is its time, Copy and ⋯
 * (`ChatView.swift:1783-1789`). Each glyph is small and muted, as iOS draws
 * them `.scaledFont(.subheadline.weight(.semibold))` in `.secondary` inside a
 * 44 pt frame, and the row space is iOS's `.subheadline` 4 pt (a sent
 * message's `.footnote` 2 pt in a 32 pt frame, after its `-6` padding).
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
    readAloud: ReadAloudFace = ReadAloudFace.Idle,
    onPinReply: () -> Unit = { comingSoon() },
    onRetry: () -> Unit = { comingSoon() },
    onEditAndResend: () -> Unit = { comingSoon() },
    /** Only the chat's last reply offers Retry (iOS hides it on older ones). */
    canRetry: Boolean = true,
    /** This reply is pinned on this device: its row shows the glyph. */
    pinned: Boolean = false,
) {
    val sent = role == Role.User
    Row(
        modifier = modifier.fillMaxWidth().padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(
            if (sent) 2.dp else 4.dp,
            if (sent) Alignment.End else Alignment.Start,
        ),
    ) {
        if (sent) {
            Text(
                text = timestamp,
                color = ConduitColors.Accent.copy(alpha = 0.70f),
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.Medium,
            )
            SmallActionButton(tr("Copy"), ConduitIcons.Copy, onCopy, box = 32.dp, glyph = 13.dp)
            MessageMoreMenu(
                role = role,
                box = 32.dp,
                glyph = 13.dp,
                onQuote = onQuote,
                onBranch = onBranch,
                onPinReply = onPinReply,
                onRetry = onRetry,
                onEditAndResend = onEditAndResend,
            )
            return@Row
        }

        // A reply's row, in iOS order (ChatView.swift:3461-3480), at the
        // reading column's trailing edge after a Spacer, as the HStack draws it.
        Spacer(Modifier.weight(1f))
        SmallActionButton(
            contentDescription = if (mine == null) tr("React to this response") else tr("Change your reaction"),
            icon = MessageActionIcons.React,
            onClick = onReact,
            enabled = canReact,
            tint = if (mine != null) ConduitColors.Accent else ConduitColors.TextSecondary.copy(alpha = 0.75f),
        )
        SmallActionButton(tr("Copy response"), ConduitIcons.Copy, onCopy)
        SmallActionButton(tr("Quote"), MessageActionIcons.Quote, onQuote)
        SmallActionButton(tr("Branch"), ConduitIcons.Branch, onBranch)
        if (pinned) {
            Icon(
                ConduitIcons.Pin,
                contentDescription = tr("Pinned reply"),
                tint = ConduitColors.Accent,
                modifier = Modifier.size(13.dp),
            )
        }
        ReadAloudButton(readAloud, onReadAloud)
        MessageMoreMenu(
            role = role,
            onQuote = onQuote,
            onBranch = onBranch,
            onPinReply = onPinReply,
            onRetry = onRetry,
            onEditAndResend = onEditAndResend,
            canRetry = canRetry,
            pinned = pinned,
        )
    }
}

/** What the Read Aloud button shows (iOS `ReadAloudButton`, ChatView.swift:3322-3360). */
enum class ReadAloudFace { Idle, Preparing, Playing, Paused }

@Composable
private fun ReadAloudButton(face: ReadAloudFace, onClick: () -> Unit) {
    if (face == ReadAloudFace.Preparing) {
        // A spinner while the voice is being made; a tap stops it.
        Box(
            modifier = Modifier.size(44.dp).combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.material3.CircularProgressIndicator(
                modifier = Modifier.size(15.dp),
                strokeWidth = 2.dp,
                color = ConduitColors.Accent,
            )
        }
        return
    }
    SmallActionButton(
        contentDescription = when (face) {
            ReadAloudFace.Paused -> tr("Resume reading response")
            ReadAloudFace.Playing -> tr("Stop reading response")
            else -> tr("Read response aloud")
        },
        icon = when (face) {
            ReadAloudFace.Paused -> ConduitIcons.Play
            ReadAloudFace.Playing -> ConduitIcons.Stop
            else -> ConduitIcons.SpeakerWave
        },
        onClick = onClick,
        tint = if (face == ReadAloudFace.Idle) ConduitColors.TextSecondary.copy(alpha = 0.75f) else ConduitColors.Accent,
    )
}

/** One small muted footer glyph in its touch target, as iOS's 44 pt frame. */
@Composable
private fun SmallActionButton(
    contentDescription: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tint: Color = ConduitColors.TextSecondary.copy(alpha = 0.75f),
    box: Dp = 44.dp,
    glyph: Dp = 15.dp,
) {
    Box(
        modifier = Modifier
            .size(box)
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
            modifier = Modifier.size(glyph),
        )
    }
}

/**
 * The ⋯ at the end of a row (iOS `AssistantMessageMoreMenu`,
 * ChatView.swift:3174; `UserMessageMoreMenu`, ChatView.swift:1999): Quote,
 * Branch, Retry and Pin reply on a reply, in iOS's order
 * (ChatView.swift:3197-3234); Quote and Edit and resend on a sent message
 * (ChatView.swift:2024-2041).
 */
@Composable
private fun MessageMoreMenu(
    role: Role,
    onQuote: () -> Unit,
    onBranch: () -> Unit,
    onPinReply: () -> Unit,
    onRetry: () -> Unit,
    onEditAndResend: () -> Unit,
    canRetry: Boolean = true,
    pinned: Boolean = false,
    box: Dp = 44.dp,
    glyph: Dp = 15.dp,
) {
    var moreOpen by remember { mutableStateOf(false) }
    Box {
        SmallActionButton(tr("More"), MessageActionIcons.More, onClick = { moreOpen = true }, box = box, glyph = glyph)
        DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
            if (role == Role.Assistant) {
                DropdownMenuItem(
                    text = { Text(tr("Quote")) },
                    leadingIcon = { Icon(ConduitIcons.QuoteBubble, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = { moreOpen = false; onQuote() },
                )
                DropdownMenuItem(
                    text = { Text(tr("Branch")) },
                    leadingIcon = { Icon(ConduitIcons.Branch, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = { moreOpen = false; onBranch() },
                )
                if (canRetry) {
                    DropdownMenuItem(
                        text = { Text(tr("Retry")) },
                        leadingIcon = { Icon(ConduitIcons.Refresh, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        onClick = { moreOpen = false; onRetry() },
                    )
                }
                DropdownMenuItem(
                    text = { Text(if (pinned) tr("Unpin reply") else tr("Pin reply")) },
                    leadingIcon = { Icon(ConduitIcons.Pin, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = { moreOpen = false; onPinReply() },
                )
            } else {
                DropdownMenuItem(
                    text = { Text(tr("Quote")) },
                    leadingIcon = { Icon(ConduitIcons.TextQuote, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = { moreOpen = false; onQuote() },
                )
                DropdownMenuItem(
                    text = { Text(tr("Edit and resend")) },
                    leadingIcon = { Icon(ConduitIcons.Pencil, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = { moreOpen = false; onEditAndResend() },
                )
            }
        }
    }
}
