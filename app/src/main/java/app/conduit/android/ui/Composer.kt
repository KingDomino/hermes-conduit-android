package app.conduit.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.conduit.android.data.BusyInputMode
import app.conduit.android.data.ComposerAction
import app.conduit.android.data.ComposerSendChoice
import app.conduit.android.data.composerSendChoices
import app.conduit.android.ui.theme.ConduitColors

/** iOS's composer foundation on dark (`ComposerBar.swift:1310`). */
private val ComposerFoundation = Color(0xFF12141B)
private val ComposerStroke = Color.White.copy(alpha = 0.14f)

/**
 * How the composer lays itself out, copied from iOS V2
 * (`Conduit/Views/Components/ComposerBar.swift:900-950, 1155-1170,
 * 1251-1268`): resting, the field and its controls share one row; in use,
 * the field spans the card and the controls wait in a row below. The round
 * controls keep iOS' 12 pt visual gap (`controlSpacing`,
 * ComposerBar.swift:1245-1248).
 */
internal object ComposerLayoutPolicy {
    /** The visual gap between two 32 pt round controls (`controlSpacing`, ComposerBar.swift:1247). */
    val CONTROL_SPACING = 12.dp

    /**
     * iOS V2 `rests` (`ComposerBar.swift:1155-1158`) with its
     * `composerInUse` rule (`ComposerBar.swift:1146-1153`): a focus, a
     * draft, a quoted reply, or a steer/queue/interrupt action expands the
     * composer; Send, Stop and Unavailable rest (`turnControlExpandsComposer`,
     * ComposerBar.swift:1174-1178).
     */
    fun rests(
        hasText: Boolean,
        hasFocus: Boolean,
        hasReply: Boolean,
        action: ComposerAction,
    ): Boolean =
        !hasText && !hasFocus && !hasReply &&
            action != ComposerAction.Steer &&
            action != ComposerAction.Interrupt &&
            action != ComposerAction.Queue
}

/**
 * The chat composer, copied from iOS V2 (`ComposerBar.swift:900-950`): one
 * capsule with the attach "+" inside it, the field, the dictation mic and the
 * one round action button, then the gold voice circle beside it
 * (`V2VoiceButton.diameter`, V2VoiceButton.swift:77). While in use the field
 * takes the card's width and the controls move to a row below.
 */
@Composable
fun Composer(
    text: String,
    placeholder: String,
    replyReference: ComposerReplyReference?,
    action: ComposerAction,
    isSlashCommand: Boolean = false,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onSubmitMode: (BusyInputMode) -> Unit,
    onPickChoice: (ComposerSendChoice) -> Unit = {},
    onRemoveReply: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val rests = ComposerLayoutPolicy.rests(
        hasText = text.isNotBlank(),
        hasFocus = focused,
        hasReply = replyReference != null,
        action = action,
    )

    // The field keeps one fixed slot in the tree so it never detaches: the
    // resting and in-use layouts differ only in the padding around it and in
    // which controls sit beside it, never in where the field itself lives.
    val field: @Composable (Modifier) -> Unit = { fieldModifier ->
        BasicTextField(
            value = text,
            onValueChange = onTextChange,
            modifier = fieldModifier.onFocusChanged { focused = it.isFocused },
            textStyle = TextStyle(
                color = ConduitColors.TextPrimary,
                fontSize = 17.sp,
                lineHeight = 22.sp,
            ),
            maxLines = 6,
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) {
                        Text(
                            text = placeholder,
                            color = ConduitColors.TextSecondary,
                            fontSize = 17.sp,
                            lineHeight = 22.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            },
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 10.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                // iOS gives the gold voice button its spot only beside the
                // resting bar (`trailingInset`, ComposerBar.swift:595-601,
                // 1217-1221); an in-use composer takes the full width.
                .then(if (rests) Modifier.padding(end = 68.dp) else Modifier)
                .background(ComposerFoundation, RoundedCornerShape(30.dp))
                .border(1.dp, ComposerStroke, RoundedCornerShape(30.dp)),
        ) {
            Column {
                if (replyReference != null) {
                    ReplyReferenceChip(
                        reference = replyReference,
                        onRemove = onRemoveReply,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
                // iOS' resting row (ComposerBar.swift:906-944): attach, the
                // field, then its trailing controls. In use, the same row keeps
                // only the full-width field and the controls drop below
                // (ComposerBar.swift:894-948); the field itself never moves.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (rests) {
                                Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
                            } else {
                                Modifier
                            },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (rests) {
                        AttachButton()
                    }
                    field(
                        Modifier
                            .weight(1f)
                            .then(
                                if (rests) {
                                    Modifier.padding(horizontal = 10.dp, vertical = 12.dp)
                                } else {
                                    Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 2.dp)
                                },
                            ),
                    )
                    if (rests) {
                        TrailingControls(
                            action = action,
                            isSlashCommand = isSlashCommand,
                            onSend = onSend,
                            onStop = onStop,
                            onSubmitMode = onSubmitMode,
                            onPickChoice = onPickChoice,
                        )
                    }
                }
                if (!rests) {
                    // In use, every control sits in the row below the field.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AttachButton()
                        Spacer(Modifier.weight(1f))
                        TrailingControls(
                            action = action,
                            isSlashCommand = isSlashCommand,
                            onSend = onSend,
                            onStop = onStop,
                            onSubmitMode = onSubmitMode,
                            onPickChoice = onPickChoice,
                        )
                    }
                }
            }
        }
        // Beside the resting bar only, as V2 keeps it; the in-use composer's
        // mic and action live in their own row below the field.
        if (rests) {
            VoiceButton(
                onClick = { comingSoon() },
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
    }
}

/** The dictate mic and the one action button, 12 pt apart as iOS' round controls. */
@Composable
private fun TrailingControls(
    action: ComposerAction,
    isSlashCommand: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onSubmitMode: (BusyInputMode) -> Unit,
    onPickChoice: (ComposerSendChoice) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(ComposerLayoutPolicy.CONTROL_SPACING)) {
        RoundComposerControl(
            icon = Icons.Outlined.Mic,
            contentDescription = "Dictate",
            tint = ConduitColors.TextSecondary,
            background = ConduitColors.Aura.copy(alpha = 0.14f),
            onClick = { comingSoon() },
        )
        if (action != ComposerAction.Unavailable) {
            ComposerActionButton(
                action = action,
                isSlashCommand = isSlashCommand,
                onTap = {
                    when (action) {
                        ComposerAction.Send -> onSend()
                        ComposerAction.Stop -> onStop()
                        ComposerAction.Steer -> onSubmitMode(BusyInputMode.Steer)
                        ComposerAction.Interrupt -> onSubmitMode(BusyInputMode.Interrupt)
                        ComposerAction.Queue -> onSubmitMode(BusyInputMode.Queue)
                        ComposerAction.Unavailable -> Unit
                    }
                },
                onPickChoice = onPickChoice,
            )
        }
    }
}

/** The "+" inside the capsule (`attachmentButton`, ComposerBar.swift:1636). */
@Composable
private fun AttachButton() {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            modifier = Modifier
                .size(32.dp)
                .background(ConduitColors.Accent.copy(alpha = 0.08f), CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { open = true },
                    onLongClick = { open = true },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Add,
                contentDescription = "Attach",
                tint = ConduitColors.TextPrimary,
                modifier = Modifier.size(17.dp),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            // iOS V2's attach menu (ComposerBar.swift:1638-1686).
            listOf(
                Triple("Camera", Icons.Filled.PhotoCamera, "camera"),
                Triple("Photo Library", Icons.Filled.Photo, "photo"),
                Triple("Document", Icons.Filled.Description, "document"),
                Triple("Mention a Bot", Icons.Outlined.AlternateEmail, "mention"),
            ).forEach { (label, icon, _) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    leadingIcon = { Icon(icon, contentDescription = null) },
                    onClick = { open = false; comingSoon() },
                )
            }
        }
    }
}

/** One 32 pt round face (iOS `controlSize`, ComposerBar.swift:1242). */
@Composable
private fun RoundComposerControl(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    background: Color = Color.White.copy(alpha = 0.04f),
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .background(background, CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(15.dp))
    }
}

/** The single action button; touch and hold offers the other busy modes. */
@Composable
private fun ComposerActionButton(
    action: ComposerAction,
    isSlashCommand: Boolean,
    onTap: () -> Unit,
    onPickChoice: (ComposerSendChoice) -> Unit,
) {
    val choices = composerSendChoices(action, isSlashCommand)
    var menuOpen by remember(action) { mutableStateOf(false) }
    val (tint, icon, label) = when (action) {
        ComposerAction.Stop ->
            Triple(Color(0xFFFF453A), ConduitIcons.Stop, "Stop")
        ComposerAction.Steer ->
            Triple(ConduitColors.Aura, MessageActionIcons.Steer, BusyInputMode.Steer.title)
        ComposerAction.Interrupt ->
            Triple(ConduitColors.Attention, MessageActionIcons.Interrupt, BusyInputMode.Interrupt.title)
        ComposerAction.Queue ->
            Triple(ConduitColors.Aura, MessageActionIcons.Queue, BusyInputMode.Queue.title)
        ComposerAction.Send ->
            Triple(ConduitColors.Accent, ConduitIcons.ArrowUp, "Send")
        ComposerAction.Unavailable ->
            Triple(ConduitColors.TextSecondary.copy(alpha = 0.48f), ConduitIcons.ArrowUp, "Send")
    }
    Box {
        Box(
            modifier = Modifier
                .size(32.dp)
                .background(tint, CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onTap,
                    onLongClick = { if (choices.isNotEmpty()) menuOpen = true },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (action == ComposerAction.Unavailable) ConduitColors.TextSecondary else Color.White,
                modifier = Modifier.size(18.dp),
            )
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            choices.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(choice.title) },
                    leadingIcon = {
                        Icon(
                            when (choice) {
                                is ComposerSendChoice.Mode -> when (choice.mode) {
                                    BusyInputMode.Steer -> MessageActionIcons.Steer
                                    BusyInputMode.Interrupt -> MessageActionIcons.Interrupt
                                    BusyInputMode.Queue -> MessageActionIcons.Queue
                                }
                                ComposerSendChoice.Background -> Icons.Filled.Layers
                                ComposerSendChoice.Btw -> Icons.AutoMirrored.Filled.Chat
                            },
                            contentDescription = null,
                        )
                    },
                    onClick = {
                        menuOpen = false
                        onPickChoice(choice)
                    },
                )
            }
        }
    }
}

/**
 * The composer's "Replying to…" chip (`replyReferenceChip`,
 * ComposerBar.swift:2797): a removable card above the field.
 */
@Composable
fun ReplyReferenceChip(
    reference: ComposerReplyReference,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(16.dp))
            .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            MessageActionIcons.Quote,
            contentDescription = null,
            tint = ConduitColors.Accent,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Replying to ${reference.authorName}",
                color = ConduitColors.TextPrimary,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = reference.excerpt,
                color = ConduitColors.TextSecondary,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .size(36.dp)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onRemove,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Close,
                contentDescription = "Remove quoted reply",
                tint = ConduitColors.TextSecondary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * The gold voice circle (`V2VoiceButton.diameter` 56, five waveform bars),
 * beside the composer as on iOS (V2VoiceButton.swift:840-870).
 */
@Composable
fun VoiceButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(56.dp)
            .background(ConduitColors.Accent, CircleShape)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(width = 30.dp, height = 22.dp)) {
            val barWidth = 3.5.dp.toPx()
            val gap = 3.dp.toPx()
            val percentages = listOf(0.34f, 0.62f, 0.9f, 0.62f, 0.34f)
            val total = percentages.size * barWidth + (percentages.size - 1) * gap
            var x = (size.width - total) / 2f
            percentages.forEach { fraction ->
                val barHeight = size.height * fraction
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.82f),
                    topLeft = Offset(x, (size.height - barHeight) / 2f),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
                )
                x += barWidth + gap
            }
        }
    }
}
