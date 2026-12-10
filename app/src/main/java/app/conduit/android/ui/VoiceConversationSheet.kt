package app.conduit.android.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.conduit.android.ConduitApp
import app.conduit.android.data.tr
import app.conduit.android.data.trf
import app.conduit.android.ui.theme.ConduitBackdrop
import app.conduit.android.ui.theme.ConduitColors
import app.conduit.android.voice.DictationCustomWords
import app.conduit.android.voice.VoiceCall
import app.conduit.android.voice.VoiceChatPort
import app.conduit.android.voice.VoiceMode
import app.conduit.android.voice.live.GeminiLiveConversationController
import app.conduit.android.voice.live.LocalLiveConversationController
import app.conduit.android.voice.live.LocalLiveRedirectResult
import app.conduit.android.voice.VoiceConversationController
import app.conduit.android.voice.VoiceState
import app.conduit.android.voice.VoiceStatusCopy
import kotlinx.coroutines.flow.map

/** A [ChatViewModel] as the chat a voice conversation talks through. */
class ChatVoicePort(private val vm: ChatViewModel) : VoiceChatPort {
    override val updates = vm.state.map { it.messages to it.busy }
    override fun send(text: String) = vm.send(text)
    override fun stop() = vm.stop()
}

/**
 * Asks to open the voice conversation as soon as the next chat is on screen
 * (the gold voice button on the tab bar has no chat of its own yet: iOS opens
 * the conversation in the profile's current or a new chat).
 */
object VoiceLaunch {
    @Volatile var pending = false

    /** A request for the chat already on screen (a wake phrase said in it). */
    val requests = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    fun request() { pending = true }

    /** True once, when a request is waiting. */
    fun take(): Boolean = pending.also { pending = false }
}

/**
 * The Classic voice conversation screen (iOS `VoiceConversationSheet`, v1
 * body): a status card with the state and the microphone's level, what was
 * heard and answered, and the microphone, mute and close buttons. Strings are
 * iOS'. Not built or run (see the PR).
 */
@Composable
fun VoiceConversationSheet(
    viewModel: ChatViewModel,
    profileName: String,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as ConduitApp
    val controller: VoiceCall = remember(viewModel) {
        val mode = app.voicePrefs.voiceMode
        val liveProvider = mode.liveProvider
        if (mode == VoiceMode.LocalLive) {
            // Before the provider check: Local Live has no live provider (it runs its own session).
            LocalLiveConversationController(
                client = app.localLiveClient,
                chat = ChatVoicePort(viewModel),
                openRelay = { listener -> app.openLocalLiveRelay(listener) },
                runtimeId = { viewModel.ids.live ?: viewModel.ids.stored },
                redirectTurn = { text ->
                    // Words said over a reply steer the running turn, as a typed message would.
                    // steer() sends them itself when the gateway refuses the redirect, which is the
                    // approximation here: the call can't tell which one the chat took.
                    if (viewModel.state.value.busy) {
                        viewModel.steer(text)
                        LocalLiveRedirectResult.Redirected
                    } else {
                        LocalLiveRedirectResult.NotRunning
                    }
                },
            )
        } else if (liveProvider != null) {
            GeminiLiveConversationController(
                prefs = app.voicePrefs,
                tokens = app.liveTokens(liveProvider),
                chat = ChatVoicePort(viewModel),
                languageTag = { java.util.Locale.getDefault().toLanguageTag() },
                openRelay = { listener -> app.openGrokRelay(listener) },
            )
        } else {
            VoiceConversationController(
                context = context,
                prefs = app.voicePrefs,
                backend = { app.voiceBackend },
                chat = ChatVoicePort(viewModel),
                words = { DictationCustomWords.load(context) },
            )
        }
    }
    val latestClose = rememberUpdatedState(onClose)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) controller.start() else latestClose.value()
    }
    LaunchedEffect(controller) {
        val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (ok) controller.start() else permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    // The conversation owns the microphone and the speaker: wake listening and Read Aloud step aside.
    DisposableEffect(controller) {
        app.wake.microphoneHeld = true
        app.readAloud.stop()
        onDispose {
            controller.release()
            app.wake.microphoneHeld = false
        }
    }
    // Keep phone awake during voice conversations (Settings > Voice > Calls).
    val view = LocalView.current
    DisposableEffect(controller) {
        view.keepScreenOn = app.voicePrefs.keepScreenAwake
        onDispose { view.keepScreenOn = false }
    }
    val close = { controller.close(); onClose() }
    BackHandler(onBack = close)

    val state = controller.state
    val paused = controller.isMicrophonePaused
    val interrupt = controller.interruptAvailable
    val connecting = controller.isConnecting
    // One title while a live call opens: the sheet names the mode that is opening (iOS Local Live
    // shows a plain "Connecting…" until its readiness check passes).
    val connectingTitle = if (app.voicePrefs.voiceMode == VoiceMode.GeminiLive) {
        tr("Connecting to Gemini Live…")
    } else {
        trf("Connecting to %s…", tr(app.voicePrefs.voiceMode.title))
    }
    val title = if (connecting) connectingTitle else VoiceStatusCopy.title(state, paused, interrupt)
    val detail = if (connecting) "" else VoiceStatusCopy.detail(state, paused, interrupt)
    val tint = when {
        paused -> ConduitColors.Attention
        state is VoiceState.Failed -> Color(0xFFFF453A)
        state == VoiceState.Listening || state == VoiceState.Speaking -> ConduitColors.Accent
        else -> ConduitColors.Aura
    }

    ConduitBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // ConduitSheetHeader: the title and a close button.
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    tr("Voice conversation"),
                    color = ConduitColors.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = close) {
                    Icon(ConduitIcons.Xmark, contentDescription = tr("Close"), tint = ConduitColors.TextPrimary, modifier = Modifier.size(18.dp))
                }
            }
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                InfoSection(trf("%s voice", profileName)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(44.dp).background(tint.copy(alpha = 0.13f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(stateIcon(state, paused), contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(tr(title), color = ConduitColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            Text(tr(detail), color = ConduitColors.TextSecondary, fontSize = 13.sp, lineHeight = 17.sp)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("Mic input"), color = ConduitColors.TextSecondary, fontSize = 12.sp)
                        Spacer(Modifier.width(8.dp))
                        InputLevelMeter(if (state == VoiceState.Listening && !paused) controller.level else 0f)
                    }
                }
                if (controller.lastHeard.isNotEmpty() || controller.lastReply.isNotEmpty() || controller.visualText.isNotEmpty()) {
                    InfoSection("Conversation") {
                        if (controller.lastHeard.isNotEmpty()) {
                            Text(tr("You"), color = ConduitColors.TextSecondary, fontSize = 12.sp)
                            Text(controller.lastHeard, color = ConduitColors.TextPrimary, fontSize = 15.sp)
                        }
                        if (controller.lastReply.isNotEmpty()) {
                            Text(tr("Hermes"), color = ConduitColors.TextSecondary, fontSize = 12.sp)
                            Text(controller.lastReply, color = ConduitColors.TextPrimary, fontSize = 15.sp, maxLines = 12)
                        }
                        if (controller.visualText.isNotEmpty()) {
                            // What the reply wrote to be seen (a table, code, links): shown as the
                            // markdown text it is. Rich rendering is not ported.
                            Text(tr("On your screen"), color = ConduitColors.TextSecondary, fontSize = 12.sp)
                            Text(controller.visualText, color = ConduitColors.TextPrimary, fontSize = 15.sp)
                        }
                    }
                }
                InfoSection("Microphone and audio") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        val micLabel = when {
                            state == VoiceState.Transcribing -> tr("Transcribing")
                            interrupt -> tr("Interrupt")
                            state == VoiceState.Idle || paused || state is VoiceState.Failed -> tr("Listen")
                            else -> tr("Pause mic")
                        }
                        val micIcon = when {
                            state == VoiceState.Transcribing -> ConduitIcons.Waveform
                            interrupt -> ConduitIcons.Stop
                            state == VoiceState.Idle || paused || state is VoiceState.Failed -> Icons.Outlined.Mic
                            else -> Icons.Outlined.MicOff
                        }
                        if (controller.isPushToTalk) {
                            HoldToTalkButton(
                                held = controller.isPushToTalkHeld,
                                enabled = state != VoiceState.Transcribing && state != VoiceState.Thinking,
                                modifier = Modifier.weight(1f),
                                onPress = { controller.beginPushToTalk() },
                                onRelease = { send -> controller.endPushToTalk(send) },
                            )
                        } else ControlButton(micLabel, micIcon, Modifier.weight(1f), enabled = state != VoiceState.Transcribing) {
                            when {
                                interrupt -> controller.interrupt()
                                state == VoiceState.Idle || paused || state is VoiceState.Failed -> controller.listen()
                                else -> controller.pauseMicrophone()
                            }
                        }
                        ControlButton(
                            if (controller.isOutputMuted) tr("Unmute") else tr("Mute"),
                            if (controller.isOutputMuted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp,
                            Modifier.weight(1f),
                        ) { controller.muteOutput(!controller.isOutputMuted) }
                    }
                    Footnote(
                        if (controller.isPushToTalk) tr("Hold to talk, let go to send. Close ends the voice session.")
                        else tr("Pause only affects the microphone. Close ends the voice session."),
                    )
                }
                Text(
                    tr("Your conversation also continues in chat. Close ends this voice session."),
                    color = ConduitColors.TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                )
            }
        }
    }
}

private fun stateIcon(state: VoiceState, paused: Boolean): ImageVector = when {
    paused -> Icons.Outlined.MicOff
    else -> when (state) {
        VoiceState.Idle -> Icons.Outlined.Mic
        VoiceState.Listening -> ConduitIcons.Waveform
        VoiceState.Transcribing -> ConduitIcons.Checkmark
        VoiceState.Thinking -> ConduitIcons.TextBubble
        VoiceState.Speaking -> ConduitIcons.SpeakerWave
        is VoiceState.Failed -> ConduitIcons.WarningTriangle
    }
}

@Composable
private fun ControlButton(label: String, icon: ImageVector, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .background(ConduitColors.Accent.copy(alpha = if (enabled) 0.16f else 0.06f), RoundedCornerShape(17.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = ConduitColors.Accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = ConduitColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

/**
 * Push to talk (iOS Classic voice, #886): hold to speak, let go to send;
 * sliding off the button before letting go cancels.
 */
@Composable
private fun HoldToTalkButton(
    held: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    onPress: () -> Unit,
    onRelease: (send: Boolean) -> Unit,
) {
    val press = rememberUpdatedState(onPress)
    val release = rememberUpdatedState(onRelease)
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .background(ConduitColors.Accent.copy(alpha = if (held) 0.4f else if (enabled) 0.16f else 0.06f), RoundedCornerShape(17.dp))
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown()
                    press.value()
                    // Null when the finger slides off the button or the gesture is taken away.
                    val up = waitForUpOrCancellation()
                    release.value(up != null)
                }
            }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Outlined.Mic, contentDescription = null, tint = ConduitColors.Accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(tr("Hold to talk"), color = ConduitColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

/** The microphone's level as a row of bars (iOS `VoiceInputLevelMeter`). */
@Composable
private fun InputLevelMeter(level: Float) {
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(20.dp)) {
        val bars = 16
        repeat(bars) { i ->
            val on = level * bars > i
            Box(
                Modifier
                    .width(4.dp)
                    .height((6 + i / 2).dp)
                    .background(if (on) ConduitColors.Accent else ConduitColors.overlay(0.12f), RoundedCornerShape(2.dp)),
            )
        }
    }
}
