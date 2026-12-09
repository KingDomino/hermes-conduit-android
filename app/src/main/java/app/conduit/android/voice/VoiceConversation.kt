package app.conduit.android.voice

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.conduit.android.data.VoiceBackend
import app.conduit.android.data.tr
import app.conduit.android.proto.ChatMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** The chat a voice conversation talks through: its rows and busy flag, and sending. */
interface VoiceChatPort {
    /** The chat's rows and whether a turn is running, on every change. */
    val updates: Flow<Pair<List<ChatMessage>, Boolean>>
    fun send(text: String)
    /** Interrupts the running turn. */
    fun stop()
}

/**
 * The Classic voice conversation (iOS `VoiceConversationController`,
 * `Voice/VoiceConversationController.swift`, and `VoiceConversationSheet`):
 * Listen, send the words as a chat message, wait for Hermes' answer, speak it,
 * listen again. The chat is the same one on screen, so the whole exchange also
 * stays in the transcript, as in iOS.
 *
 * Not ported from iOS' controller: push to talk, speech over Hermes' voice
 * with echo cancellation (barge-in is a tap on Interrupt), Keep Listening
 * When Locked, steering a running turn by speaking, background jobs, voice
 * photos, spoken commands ("that's all"), and the live provider modes.
 * **Not built or run:** see the PR.
 */
class VoiceConversationController(
    context: Context,
    private val prefs: VoicePrefs,
    private val backend: () -> VoiceBackend?,
    private val chat: VoiceChatPort,
    private val words: () -> List<String> = { emptyList() },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val listener = VoiceListener(context, backend)
    private val speaker = ReplySpeaker(context, backend)

    var state: VoiceState by mutableStateOf(VoiceState.Idle)
        private set
    var isMicrophonePaused by mutableStateOf(false)
        private set
    var isOutputMuted by mutableStateOf(false)
        private set
    var isActive by mutableStateOf(false)
        private set

    /** 0…1, the microphone's level while it is live. */
    var level by mutableFloatStateOf(0f)
        private set

    /** What was said and what Hermes answered, newest last, for the call screen. */
    var lastHeard by mutableStateOf("")
        private set
    var lastReply by mutableStateOf("")
        private set

    private var watcherJob: Job? = null
    private var silences = 0

    val interruptAvailable: Boolean get() = state == VoiceState.Speaking && !isOutputMuted

    init {
        listener.onLevel = { level = it }
        listener.onTranscribing = { state = VoiceState.Transcribing }
    }

    /** Opens the conversation and starts listening. */
    fun start() {
        if (isActive) return
        isActive = true
        isMicrophonePaused = false
        silences = 0
        listen()
    }

    /** Listen (from Idle or a paused microphone). */
    fun listen() {
        if (!isActive) return
        isMicrophonePaused = false
        speaker.stop()
        level = 0f
        state = VoiceState.Listening
        listener.listen(prefs.voiceMessageEngine(), words()) { result ->
            level = 0f
            when (result) {
                is VoiceListener.Result.Words -> {
                    silences = 0
                    submit(result.text)
                }
                VoiceListener.Result.Silence -> {
                    // Continuous Conversation keeps listening through silence;
                    // without it the conversation waits for a tap on Listen.
                    silences++
                    if (prefs.continuousConversation && silences < MAXIMUM_SILENCES) listen() else state = VoiceState.Idle
                }
                is VoiceListener.Result.Failed -> state = VoiceState.Failed(result.message)
            }
        }
    }

    private fun submit(text: String) {
        lastHeard = text
        state = VoiceState.Thinking
        var before = 0
        watcherJob?.cancel()
        // The rows at the moment of sending: the answer is what comes after them.
        watcherJob = scope.launch {
            var watcher: VoiceTurnWatcher? = null
            chat.updates.collect { (messages, busy) ->
                if (watcher == null) {
                    before = messages.size
                    watcher = VoiceTurnWatcher(before)
                    chat.send(text)
                    return@collect
                }
                val result = watcher!!.observe(messages, busy) as? VoiceTurnWatcher.Result.Reply ?: return@collect
                watcherJob?.cancel()
                answered(result.text)
            }
        }
    }

    private fun answered(reply: String) {
        lastReply = reply
        if (!isActive) return
        if (reply.isBlank() || isOutputMuted) {
            afterSpeech()
            return
        }
        state = VoiceState.Speaking
        speaker.speak(
            text = reply,
            useHermes = prefs.speaksWithHermes,
            // Voice conversations always play at normal speed (iOS Settings > Read Aloud).
            rate = 1f,
            onEnd = { outcome ->
                when (outcome) {
                    is ReplySpeaker.Outcome.Failed -> state = VoiceState.Failed(outcome.message)
                    ReplySpeaker.Outcome.Stopped -> Unit
                    ReplySpeaker.Outcome.Finished -> afterSpeech()
                }
            },
        )
    }

    private fun afterSpeech() {
        if (!isActive || isMicrophonePaused) { state = VoiceState.Idle; return }
        if (prefs.continuousConversation) listen() else state = VoiceState.Idle
    }

    /** Stops Hermes' speech and starts listening right away. */
    fun interrupt() {
        if (state == VoiceState.Thinking) chat.stop()
        watcherJob?.cancel()
        listen()
    }

    /** Pauses microphone capture while keeping the voice session open. */
    fun pauseMicrophone() {
        listener.cancel()
        level = 0f
        isMicrophonePaused = true
        if (state == VoiceState.Listening || state == VoiceState.Transcribing) state = VoiceState.Idle
    }

    fun setOutputMuted(muted: Boolean) {
        isOutputMuted = muted
        if (muted) speaker.stop()
    }

    /** Ends the conversation (the sheet's Close). The chat keeps what was said. */
    fun close() {
        isActive = false
        watcherJob?.cancel()
        listener.cancel()
        speaker.stop()
        level = 0f
        state = VoiceState.Idle
    }

    fun release() {
        close()
        speaker.shutdown()
        scope.cancel()
    }

    private companion object {
        /** Silent listens in a row before a hands-free conversation waits for a tap. */
        const val MAXIMUM_SILENCES = 4
    }
}
