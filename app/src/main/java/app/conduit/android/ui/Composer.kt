package app.conduit.android.ui

import app.conduit.android.data.tr
import app.conduit.android.data.trf
import app.conduit.android.proto.BotMode
import app.conduit.android.proto.BotProfile
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.conduit.android.data.Attachment
import app.conduit.android.data.AttachmentKind
import app.conduit.android.data.AttachmentStaging
import app.conduit.android.data.AttachmentTypePolicy
import app.conduit.android.data.BusyInputMode
import app.conduit.android.data.ChatDeviceSettings
import app.conduit.android.data.ComposerAction
import app.conduit.android.data.ComposerSendChoice
import app.conduit.android.data.PastedText
import app.conduit.android.data.StageResult
import app.conduit.android.data.composerSendChoices
import app.conduit.android.ui.theme.ConduitColors
import app.conduit.android.voice.ComposerDictation
import app.conduit.android.voice.ComposerDictationService
import app.conduit.android.voice.DictationCustomWords
import coil3.compose.AsyncImage
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** iOS `composerFoundation` (`ComposerBar.swift:561`): near black on dark, white on light. */
private val ComposerFoundation: Color get() = if (app.conduit.android.ui.theme.AppearanceSettings.isDark) Color(0xFF12141B) else Color.White
private val ComposerStroke: Color get() = ConduitColors.overlay(0.14f)

/**
 * The agent the composer's placeholder names: the bot whose chat is open, as
 * iOS `AppState+BotMode.swift composerPlaceholder` does with the chat's own
 * profile.
 */
internal object ComposerPlaceholder {
    /**
     * The chat's profile in the roster names it, else its profile name
     * capitalized. The default profile stays "Hermes", the name this app's
     * transcript header shows.
     */
    fun agentName(profile: String?, roster: List<BotProfile>): String {
        val shown = profile?.trim().orEmpty()
        if (shown.isEmpty() || BotMode.isDefaultProfile(shown)) return ChatViewModel.AGENT_NAME
        roster.firstOrNull { it.name.equals(shown, ignoreCase = true) }?.let { return it.displayLabel }
        return shown.replaceFirstChar { it.uppercase() }
    }
}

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
     * draft, a staged attachment, a quoted reply, or a
     * steer/queue/interrupt action expands the composer; Send, Stop and
     * Unavailable rest (`turnControlExpandsComposer`,
     * ComposerBar.swift:1174-1178).
     */
    fun rests(
        hasText: Boolean,
        hasFocus: Boolean,
        hasReply: Boolean,
        action: ComposerAction,
        hasAttachments: Boolean = false,
        /** A dictation is starting or running: iOS counts it as the composer in use (ComposerBar.swift:1142). */
        isDictating: Boolean = false,
    ): Boolean =
        !hasText && !hasFocus && !hasReply && !hasAttachments && !isDictating &&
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
 *
 * Photos, camera shots, documents and long pastes stage as chips above the
 * field (iOS `attachmentStrip`, ComposerBar.swift:1590-1625): a thumbnail or
 * type icon, the name, its type and size, and a remove ×.
 */
@Composable
fun Composer(
    text: String,
    placeholder: String,
    replyReference: ComposerReplyReference?,
    action: ComposerAction,
    isSlashCommand: Boolean = false,
    attachments: List<Attachment> = emptyList(),
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onSubmitMode: (BusyInputMode) -> Unit,
    onPickChoice: (ComposerSendChoice) -> Unit = {},
    onRemoveReply: () -> Unit,
    onAttachmentAdded: (Attachment) -> Unit = {},
    onAttachmentRemoved: (String) -> Unit = {},
    onAttachmentFailed: (String) -> Unit = {},
    onOpenAttachment: (Attachment) -> Unit = {},
    /** How full this chat's context window is, shown in the composer's ring. */
    contextPercent: Double = 0.0,
    /** Tapping the ring opens the Context sheet; null hides it (a chat that isn't open). */
    onOpenContext: (() -> Unit)? = null,
    /** The gold voice circle: opens the voice conversation in this chat. */
    onVoice: () -> Unit = { comingSoon() },
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val device by ChatDeviceSettings.values.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val stagePaste: (String) -> Unit = { pasted ->
        scope.launch {
            val result = withContext(Dispatchers.IO) { AttachmentStaging.stageText(context, pasted) }
            when (result) {
                is StageResult.Staged -> onAttachmentAdded(result.attachment)
                is StageResult.TooLarge -> onAttachmentFailed(result.message)
                is StageResult.Failed -> onAttachmentFailed(result.message)
            }
        }
    }
    val dictation = rememberComposerDictation(
        text = text,
        onTextChange = onTextChange,
        onError = onAttachmentFailed,
    )
    val dictationHoldsSlot = ComposerDictation.holdsSendSlot(dictation.service.isDictating, dictation.service.isStarting)
    val rests = ComposerLayoutPolicy.rests(
        isDictating = dictationHoldsSlot || dictation.service.isTranscribing,
        hasText = text.isNotBlank() || attachments.isNotEmpty(),
        hasFocus = focused,
        hasReply = replyReference != null,
        action = action,
        hasAttachments = attachments.isNotEmpty(),
    )

    // The field keeps one fixed slot in the tree so it never detaches: the
    // resting and in-use layouts differ only in the padding around it and in
    // which controls sit beside it, never in where the field itself lives.
    val field: @Composable (Modifier) -> Unit = { fieldModifier ->
        BasicTextField(
            value = text,
            onValueChange = { new ->
                // Typed here: a dictation ends there, keeping its words.
                dictation.service.yieldToTyping()
                val inserted = PastedText.inserted(text, new)
                if (inserted != null && PastedText.becomesAttachment(inserted)) {
                    stagePaste(inserted)
                } else {
                    onTextChange(new)
                }
            },
            modifier = fieldModifier.onFocusChanged { focused = it.isFocused },
            textStyle = TextStyle(
                color = ConduitColors.TextPrimary,
                fontSize = 17.sp,
                lineHeight = 22.sp,
            ),
            // Settings › Chat's typing choices: Return sends when asked to,
            // else it starts a new line in this multi-line field.
            keyboardOptions = KeyboardOptions(
                capitalization = if (device.autocorrect) {
                    KeyboardCapitalization.Sentences
                } else {
                    KeyboardCapitalization.None
                },
                autoCorrectEnabled = device.autocorrect,
                imeAction = if (device.returnKeySends) ImeAction.Send else ImeAction.Default,
            ),
            keyboardActions = KeyboardActions(onSend = { onSend() }),
            maxLines = 6,
            decorationBox = { inner ->
                Box(
                    Modifier.padding(end = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (text.isEmpty()) {
                        Text(
                            text = tr(placeholder),
                            color = ConduitColors.TextSecondary,
                            fontSize = 17.sp,
                            lineHeight = 22.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // The 8dp end padding above is trailing slack inside the
                    // text layout: when a line exactly fills the field width,
                    // the last glyph's ink and the caret at its end are
                    // clipped at the layout edge (iOS' text container
                    // reserves fragment padding there).
                    inner()
                }
            },
        )
    }

    val pickers = rememberAttachmentPickers(
        onAttachmentAdded = onAttachmentAdded,
        onAttachmentFailed = onAttachmentFailed,
    )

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
                // The reply chip and the attachment strip share one always
                // present slot, so the field below never moves between
                // parents when they appear or go (it lost focus before).
                Column {
                    if (replyReference != null) {
                        ReplyReferenceChip(
                            reference = replyReference,
                            onRemove = onRemoveReply,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                    if (attachments.isNotEmpty()) {
                        AttachmentStrip(
                            attachments = attachments,
                            onRemove = onAttachmentRemoved,
                            onOpen = onOpenAttachment,
                        )
                    }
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
                    // Leading and trailing slots are always emitted, empty
                    // when in use: the field's index in the row never changes.
                    Box {
                        if (rests) {
                            AttachButton(
                                onCamera = pickers.takePhoto,
                                onPhotoLibrary = pickers.pickPhotos,
                                onDocument = pickers.pickDocument,
                            )
                        }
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
                    Box {
                        if (rests) {
                            TrailingControls(
                                action = action,
                                isSlashCommand = isSlashCommand,
                                onSend = onSend,
                                onStop = onStop,
                                onSubmitMode = onSubmitMode,
                                onPickChoice = onPickChoice,
                                contextPercent = contextPercent,
                                onOpenContext = onOpenContext,
                                dictation = dictation,
                            )
                        }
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
                        AttachButton(
                            onCamera = pickers.takePhoto,
                            onPhotoLibrary = pickers.pickPhotos,
                            onDocument = pickers.pickDocument,
                        )
                        Spacer(Modifier.weight(1f))
                        TrailingControls(
                            action = action,
                            isSlashCommand = isSlashCommand,
                            onSend = onSend,
                            onStop = onStop,
                            onSubmitMode = onSubmitMode,
                            onPickChoice = onPickChoice,
                            contextPercent = contextPercent,
                            onOpenContext = onOpenContext,
                            dictation = dictation,
                        )
                    }
                }
            }
        }
        // Beside the resting bar only, as V2 keeps it; the in-use composer's
        // mic and action live in their own row below the field.
        if (rests) {
            VoiceButton(
                onClick = onVoice,
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
    }
}

/** The picker launchers one composer keeps across its resting/in-use layouts. */
private class AttachmentPickers(
    val pickPhotos: () -> Unit,
    val takePhoto: () -> Unit,
    val pickDocument: () -> Unit,
)

/**
 * One photo picker for both attach buttons (iOS `photosPicker`,
 * ComposerBar.swift:615-625: ten at most, pictures and videos), the system
 * camera writing into the app's cache through its FileProvider, and the
 * document picker for any file.
 */
@Composable
private fun rememberAttachmentPickers(
    onAttachmentAdded: (Attachment) -> Unit,
    onAttachmentFailed: (String) -> Unit,
): AttachmentPickers {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var cameraOutput by remember { mutableStateOf<File?>(null) }

    fun report(result: StageResult) {
        when (result) {
            is StageResult.Staged -> onAttachmentAdded(result.attachment)
            is StageResult.TooLarge -> onAttachmentFailed(result.message)
            is StageResult.Failed -> onAttachmentFailed(result.message)
        }
    }

    fun stageUri(uri: android.net.Uri) {
        scope.launch {
            val result = withContext(Dispatchers.IO) { AttachmentStaging.stage(context, uri) }
            report(result)
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(10),
    ) { uris ->
        scope.launch {
            val results = withContext(Dispatchers.IO) {
                uris.map { uri -> AttachmentStaging.stage(context, uri) }
            }
            results.forEach(::report)
        }
    }
    val documentPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) stageUri(uri) }
    val camera = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { saved ->
        val file = cameraOutput
        cameraOutput = null
        if (saved && file != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    AttachmentStaging.stageCameraShot(context, file)
                }
                report(result)
            }
        } else {
            file?.delete()
        }
    }

    return AttachmentPickers(
        pickPhotos = {
            photoPicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
            )
        },
        takePhoto = {
            val file = AttachmentStaging.cameraFile(context)
            cameraOutput = file
            val uri = AttachmentStaging.contentUri(context, file)
            AttachmentStaging.grantCameraWrite(context, uri)
            camera.launch(uri)
        },
        pickDocument = { documentPicker.launch(arrayOf("*/*")) },
    )
}

/** The staged files' chip strip (iOS `attachmentStrip`, ComposerBar.swift:1590-1625). */
@Composable
private fun AttachmentStrip(
    attachments: List<Attachment>,
    onRemove: (String) -> Unit,
    onOpen: (Attachment) -> Unit,
) {
    Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp))) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            attachments.forEach { attachment ->
                ComposerAttachmentChip(
                    attachment = attachment,
                    onRemove = { onRemove(attachment.id) },
                    onOpen = { onOpen(attachment) },
                )
            }
        }
    }
}

/**
 * One staged attachment: a thumbnail (or type icon), the real file name or
 * "Pasted text", its type and size, and × (iOS `ComposerAttachmentChip`,
 * ComposerAttachments.swift:468-670).
 */
@Composable
fun ComposerAttachmentChip(
    attachment: Attachment,
    onRemove: () -> Unit,
    onOpen: () -> Unit,
) {
    Row(
        modifier = Modifier
            .background(ConduitColors.Accent.copy(alpha = 0.09f), RoundedCornerShape(14.dp))
            .border(1.dp, ConduitColors.overlay(0.08f), RoundedCornerShape(14.dp))
            .padding(start = 5.dp, end = 2.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.clickable(onClick = onOpen),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(ConduitColors.overlay(0.06f)),
                contentAlignment = Alignment.Center,
            ) {
                when (attachment.kind) {
                    AttachmentKind.Image -> AsyncImage(
                        model = attachment.uri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(40.dp),
                    )
                    AttachmentKind.Video -> Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = ConduitColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                    AttachmentKind.Document -> Icon(
                        Icons.Filled.Description,
                        contentDescription = null,
                        tint = ConduitColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.widthIn(max = 140.dp)) {
                Text(
                    text = AttachmentTypePolicy.displayName(attachment),
                    color = ConduitColors.TextPrimary,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = AttachmentTypePolicy.detailLabel(attachment),
                    color = ConduitColors.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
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
                contentDescription = "Remove " + AttachmentTypePolicy.displayName(attachment),
                tint = ConduitColors.TextSecondary,
                modifier = Modifier.size(15.dp),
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
    contextPercent: Double,
    onOpenContext: (() -> Unit)?,
    dictation: ComposerDictationController,
) {
    val service = dictation.service
    val view = LocalView.current
    val holdsSlot = ComposerDictation.holdsSendSlot(service.isDictating, service.isStarting)
    Row(horizontalArrangement = Arrangement.spacedBy(ComposerLayoutPolicy.CONTROL_SPACING)) {
        if (onOpenContext != null) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onOpenContext,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                ContextRing(percent = contextPercent)
            }
        }
        // Send and the mic give way to dictation's Stop, and come back
        // (iOS ComposerBar.swift:958, 1106-1110).
        if (!holdsSlot) {
            RoundComposerControl(
                icon = Icons.Outlined.Mic,
                contentDescription = tr("Dictate"),
                tint = ConduitColors.TextSecondary,
                background = ConduitColors.Aura.copy(alpha = 0.14f),
                onClick = dictation.onMicTap,
            )
        }
        if (holdsSlot) {
            DictationStopButton(service = service)
        } else if (action != ComposerAction.Unavailable) {
            ComposerActionButton(
                action = action,
                isSlashCommand = isSlashCommand,
                onTap = {
                    when (action) {
                        ComposerAction.Send -> {
                            Haptics.tap(view)
                            onSend()
                        }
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

/**
 * The "+" inside the capsule (`attachmentButton`, ComposerBar.swift:1636):
 * Camera (where the device has one), Photo Library and Document. iOS lists
 * Mention a Bot only when there are other bots to name, so it is absent
 * here.
 */
@Composable
private fun AttachButton(
    onCamera: () -> Unit,
    onPhotoLibrary: () -> Unit,
    onDocument: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val hasCamera = remember(context) {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    }
    Box {
        Box(
            modifier = Modifier
                .size(32.dp)
                .background(ConduitColors.Accent.copy(alpha = 0.08f), CircleShape)
                .border(1.dp, ConduitColors.overlay(0.16f), CircleShape)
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
                contentDescription = tr("Attach"),
                tint = ConduitColors.TextPrimary,
                modifier = Modifier.size(17.dp),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            // iOS V2's attach menu (ComposerBar.swift:1638-1686).
            if (hasCamera) {
                DropdownMenuItem(
                    text = { Text(tr("Camera")) },
                    leadingIcon = { Icon(Icons.Filled.PhotoCamera, contentDescription = null) },
                    onClick = { open = false; onCamera() },
                )
            }
            DropdownMenuItem(
                text = { Text(tr("Photo Library")) },
                leadingIcon = { Icon(Icons.Filled.Photo, contentDescription = null) },
                onClick = { open = false; onPhotoLibrary() },
            )
            DropdownMenuItem(
                text = { Text(tr("Document")) },
                leadingIcon = { Icon(Icons.Filled.Description, contentDescription = null) },
                onClick = { open = false; onDocument() },
            )
        }
    }
}

/** One 32 pt round face (iOS `controlSize`, ComposerBar.swift:1242). */
@Composable
private fun RoundComposerControl(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    background: Color = ConduitColors.overlay(0.04f),
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .background(background, CircleShape)
            .border(1.dp, ConduitColors.overlay(0.16f), CircleShape)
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
            Triple(Color(0xFFFF453A), ConduitIcons.Stop, tr("Stop"))
        ComposerAction.Steer ->
            Triple(ConduitColors.Aura, MessageActionIcons.Steer, BusyInputMode.Steer.title)
        ComposerAction.Interrupt ->
            Triple(ConduitColors.Attention, MessageActionIcons.Interrupt, BusyInputMode.Interrupt.title)
        ComposerAction.Queue ->
            Triple(ConduitColors.Aura, MessageActionIcons.Queue, BusyInputMode.Queue.title)
        ComposerAction.Send ->
            Triple(ConduitColors.Accent, ConduitIcons.ArrowUp, tr("Send"))
        ComposerAction.Unavailable ->
            Triple(ConduitColors.TextSecondary.copy(alpha = 0.48f), ConduitIcons.ArrowUp, tr("Send"))
    }
    Box {
        Box(
            modifier = Modifier
                .size(32.dp)
                .background(tint, CircleShape)
                .border(1.dp, ConduitColors.overlay(0.16f), CircleShape)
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
                    text = { Text(tr(choice.title)) },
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
            .background(ConduitColors.overlay(0.05f), RoundedCornerShape(16.dp))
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
                text = trf("Replying to %s", reference.authorName),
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
                contentDescription = tr("Remove quoted reply"),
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
