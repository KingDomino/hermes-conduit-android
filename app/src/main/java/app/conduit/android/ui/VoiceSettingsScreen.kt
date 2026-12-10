package app.conduit.android.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.conduit.android.ConduitApp
import app.conduit.android.data.SpeechServerStatus
import app.conduit.android.data.SpeechServerTestResult
import app.conduit.android.data.tr
import app.conduit.android.data.trf
import app.conduit.android.ui.theme.ConduitBackdrop
import app.conduit.android.ui.theme.ConduitColors
import app.conduit.android.voice.DictationCustomWords
import app.conduit.android.voice.DictationEngine
import app.conduit.android.voice.ReadAloudSpeed
import app.conduit.android.voice.VoiceMode
import app.conduit.android.voice.live.DirectLiveProvider
import app.conduit.android.voice.live.GeminiLiveAvailability
import app.conduit.android.voice.live.LiveAnswerLength
import app.conduit.android.voice.live.LocalLiveStatus
import app.conduit.android.voice.WakePhraseMatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Settings > Voice (iOS `VoiceSettingsView`): Classic, Calls, Read Aloud, the
 * wake phrase and Dictation, with iOS' strings. Each choice is this phone's.
 *
 * Not ported: the live voice modes' provider pages (Gemini, Grok, GPT and Qwen Live) and API keys,
 * Local Live's agent mode page (Live > Local: its fast model, the server's own-model switch and the
 * presets), Hermes' own speech provider setup ("Set up voice", Listens with / Speaks with pages,
 * `stt.streaming`), Spoken Controls, Push to talk, Keep listening when locked, the reply and job
 * model pickers, audio device pickers, CarPlay, and the chat voice button choice. Calls from Hermes
 * has its own page. Not built or run (see the PR).
 */
@Composable
fun VoiceSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as ConduitApp
    val prefs = app.voicePrefs
    var readReplies by remember { mutableStateOf(prefs.readRepliesAloud) }
    var speed by remember { mutableStateOf(prefs.readAloudSpeed) }
    var hermesVoice by remember { mutableStateOf(prefs.speaksWithHermes) }
    var continuous by remember { mutableStateOf(prefs.continuousConversation) }
    var awake by remember { mutableStateOf(prefs.keepScreenAwake) }
    var orb by remember { mutableStateOf(prefs.animateCallOrb) }
    var mode by remember { mutableStateOf(prefs.voiceMode) }
    var pushToTalk by remember { mutableStateOf(prefs.pushToTalk) }
    var answerLength by remember { mutableStateOf(LiveAnswerLength.of(prefs.liveAnswerLength)) }
    // The host's word on the live provider, asked when the page opens in that mode.
    var geminiStatus by remember { mutableStateOf<GeminiLiveAvailability?>(null) }
    LaunchedEffect(mode) {
        val provider = mode.liveProvider
        if (provider != null) {
            geminiStatus = null
            geminiStatus = try {
                app.liveTokens(provider).availability()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                GeminiLiveAvailability.Unavailable(e.message)
            }
        }
    }

    ConduitBackdrop {
        InfoPage("Voice", onBack) {
            InfoSection(tr("Voice mode")) {
                ChoiceRow(
                    title = tr("Mode"),
                    value = tr(mode.title),
                    choices = VoiceMode.entries.map { tr(it.title) },
                ) { index ->
                    mode = VoiceMode.entries[index]
                    prefs.voiceMode = mode
                }
                Footnote(
                    when (mode) {
                        VoiceMode.Classic -> tr("Hermes listens and replies with the speech to text and assistant voice set up above. Works with any Hermes server.")
                        VoiceMode.GeminiLive -> tr("A real-time conversation with Gemini that hands the work to Hermes. Needs the Hermes notifier plugin and a Gemini key on your Hermes server.")
                        VoiceMode.QwenLive -> tr("A real-time conversation with Qwen that hands the work to Hermes. Needs the Hermes notifier plugin and a DashScope key on your Hermes server.")
                        VoiceMode.GrokLive -> tr("A real-time conversation with Grok that hands the work to Hermes. Needs the Hermes notifier plugin and a signed-in xAI account or key on your Hermes server.")
                        VoiceMode.LocalLive -> tr("A hands-free call through a speech server you run, such as Hugging Face speech-to-speech. Everything you say goes to Hermes as a turn in the call's chat, and Hermes' reply is spoken as it is written.")
                    },
                )
            }

            val liveProvider = mode.liveProvider
            if (liveProvider != null) {
                InfoSection(liveProvider.displayName) {
                    val status = geminiStatus
                    Footnote(
                        when {
                            status == null -> tr("Checking with Hermes…")
                            status.isAvailable -> tr("Ready on this Hermes server.")
                            else -> status.userFacingReason(liveProvider) ?: GeminiLiveAvailability.notAvailable(liveProvider)
                        },
                    )
                    ChoiceRow(
                        title = tr("Answer length"),
                        value = tr(answerLength.label),
                        choices = LiveAnswerLength.entries.map { tr(it.label) },
                    ) { index ->
                        answerLength = LiveAnswerLength.entries[index]
                        prefs.liveAnswerLength = answerLength.key
                    }
                    Footnote(
                        when (liveProvider) {
                            DirectLiveProvider.Qwen -> tr("Qwen Live connects to Alibaba Cloud with this key on your Hermes server.")
                            DirectLiveProvider.Grok -> tr("Grok Live runs through your Hermes server, which connects to xAI with its own sign-in. The xAI key never reaches this phone.")
                            DirectLiveProvider.Gemini -> tr("Gemini Live connects to Google with this key on your Hermes server.")
                        },
                    )
                }
            }

            if (mode == VoiceMode.LocalLive) SpeechServerSection(app)

            if (mode == VoiceMode.Classic) InfoSection("Classic") {
                ToggleRow(tr("Push to talk"), pushToTalk) { pushToTalk = it; prefs.pushToTalk = it }
                Footnote(tr("Classic voice: hold the microphone button while you speak and let go to send, so pauses never end your turn. Slide away before letting go to cancel. Pressing while Hermes speaks stops the reply. Calls from Hermes stay hands-free."))
                ChoiceRow(
                    title = tr("Speaks with"),
                    value = if (hermesVoice) "Hermes" else tr("This phone"),
                    choices = listOf(tr("This phone"), "Hermes"),
                ) { index ->
                    hermesVoice = index == 1
                    prefs.speaksWithHermes = hermesVoice
                }
                Footnote(
                    if (hermesVoice) {
                        tr("Replies are spoken by the text to speech your Hermes uses. If it can't speak a reply, this phone does.")
                    } else {
                        tr("Replies are spoken with the voices built into Android, on this phone. Nothing to set up or pay for on Hermes.")
                    },
                )
                // With push to talk every turn starts on a press.
                ToggleRow(tr("Continuous Conversation"), continuous && !pushToTalk, enabled = !pushToTalk) { continuous = it; prefs.continuousConversation = it }
                Footnote(
                    if (pushToTalk) tr("Not used while push to talk is on: each turn starts when you hold the button.") else
                    tr("When enabled, Conduit automatically listens again after each response and keeps listening through long silences until you pause the mic. When disabled, the session stays open and you start the next listening turn manually. This does not change Pause Mic, Interrupt, Close, or wake-word settings."),
                )
            }

            InfoSection("Calls") {
                ToggleRow(tr("Keep phone awake during voice conversations"), awake) { awake = it; prefs.keepScreenAwake = it }
                Footnote(tr("The screen stays on while a voice conversation is open. When off, the phone locks on its usual timer. Applies to this device."))
                ToggleRow(tr("Animate the call orb"), orb) { orb = it; prefs.animateCallOrb = it }
                Footnote(tr("The orb on the live call screen moves with the call. Turn this off for a still orb that uses less battery. Applies to this device."))
            }

            InfoSection("Read Aloud") {
                ToggleRow(tr("Read replies aloud"), readReplies) { readReplies = it; prefs.readRepliesAloud = it }
                Footnote(tr("Reads each reply in the open chat as it arrives, whether you typed or dictated the message. Stop it from the player or the speaker button. A reading starts only while Conduit is on screen, then carries on with the phone locked."))
                ChoiceRow(
                    title = tr("Speed"),
                    value = speed.label,
                    choices = ReadAloudSpeed.entries.map { it.label },
                ) { index ->
                    speed = ReadAloudSpeed.entries[index]
                    prefs.readAloudSpeed = speed
                }
                Footnote(tr("How fast a reply is read aloud, without changing the voice's pitch. Applies from the next reply read, on this device. Voice conversations always play at normal speed."))
                ChoiceRow(
                    title = tr("Speaking voice"),
                    value = if (hermesVoice) "Hermes" else tr("This phone"),
                    choices = listOf(tr("This phone"), "Hermes"),
                ) { index ->
                    hermesVoice = index == 1
                    prefs.speaksWithHermes = hermesVoice
                }
                Footnote(tr("Classic voice speaks with this voice too."))
            }

            WakePhraseSection(app)

            DictationSection(app)
        }
    }
}

/** iOS `WakePhraseSettingsSection`: listening while Conduit is open, for phrases of two words or more. */
@Composable
private fun WakePhraseSection(app: ConduitApp) {
    val context = LocalContext.current
    val prefs = app.voicePrefs
    val profile = remember { app.connection.savedCredentials()?.profile ?: "default" }
    var phrases by remember { mutableStateOf(prefs.wakePhrases(profile)) }
    var fresh by remember { mutableStateOf(prefs.wakeStartsFresh) }
    var denied by remember { mutableStateOf(false) }

    fun save(updated: List<String>) {
        prefs.setWakePhrases(profile, updated)
        phrases = prefs.wakePhrases(profile)
        app.wake.refresh()
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (granted) save(listOf(WakePhraseMatcher.suggested(ChatViewModel.AGENT_NAME)))
    }

    InfoSection("Wake phrase") {
        ToggleRow(tr("Listen for a wake phrase"), phrases.isNotEmpty()) { enabled ->
            if (!enabled) {
                denied = false
                save(emptyList())
            } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                save(listOf(WakePhraseMatcher.suggested(ChatViewModel.AGENT_NAME)))
            } else {
                permission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
        Footnote(tr("Say the phrase while Conduit is open to start voice on this profile. Listening runs on this phone, stops during calls and in the background, and the microphone indicator stays on while it listens."))
        if (denied) {
            Text(
                tr("Allow Microphone and Speech Recognition for Conduit in Settings to use a wake phrase."),
                color = ConduitColors.Attention, fontSize = 13.sp, lineHeight = 17.sp,
            )
        }
        if (phrases.isNotEmpty()) {
            WordListEditor(
                title = tr("Wake phrases"),
                purpose = tr("Use at least two words, such as \"%s\". Add a second spelling if Conduit mishears a name.").replace("%s", WakePhraseMatcher.suggested(ChatViewModel.AGENT_NAME)),
                placeholder = tr("Add a word or name"),
                items = phrases,
                maximumCount = 20,
                maximumLength = 60,
                canonical = { it.trim() },
                onChange = ::save,
            )
            if (phrases.any { !WakePhraseMatcher.isUsable(it) }) {
                Text(tr("Phrases with a single word are ignored."), color = ConduitColors.Attention, fontSize = 13.sp)
            }
            ToggleRow(tr("Start a new conversation"), fresh) { fresh = it; prefs.wakeStartsFresh = it }
            Footnote(tr("Off: the phrase continues the chat you were in last, as the chat's voice button does, and the call starts knowing what was said there. On: each phrase starts a new conversation."))
        }
    }
}

/** iOS `DictationSettingsSection`: the engine and the custom words. */
@Composable
private fun DictationSection(app: ConduitApp) {
    val context = LocalContext.current
    val prefs = app.voicePrefs
    var engine by remember { mutableStateOf(prefs.dictationEngine) }
    var words by remember { mutableStateOf(DictationCustomWords.load(context)) }

    InfoSection("Dictation") {
        ChoiceRow(
            title = tr("Engine"),
            value = engine.title,
            choices = DictationEngine.entries.map { it.title },
        ) { index ->
            engine = DictationEngine.entries[index]
            prefs.dictationEngine = engine
        }
        Footnote(tr(engine.summary))
        ChoiceRow(
            title = tr("Voice message"),
            value = prefs.voiceMessageEngineChoice?.title ?: tr("Same as dictation"),
            choices = listOf(tr("Same as dictation")) + DictationEngine.entries.map { it.title },
        ) { index ->
            prefs.voiceMessageEngineChoice = if (index == 0) null else DictationEngine.entries[index - 1]
            // A voice conversation listens with the voice message engine.
            engine = prefs.dictationEngine
        }
        Footnote(tr("The words sent with a voice message, which are what Hermes reads. Choose another engine here to keep dictation on this phone while voice messages use Hermes, or the other way round."))
        WordListEditor(
            title = tr("Custom words"),
            purpose = if (engine == DictationEngine.Hermes) {
                tr("Names and terms dictation should expect, written the way you want them. Hermes uses the words in its own speech to text settings (stt.prompt), not this list.")
            } else {
                tr("Names and terms dictation should expect, written the way you want them: your company, people, products.")
            },
            placeholder = tr("Add a word or name"),
            items = words,
            maximumCount = DictationCustomWords.MAXIMUM_COUNT,
            maximumLength = DictationCustomWords.MAXIMUM_LENGTH,
            canonical = { DictationCustomWords.canonicalized(it) },
            onChange = {
                DictationCustomWords.save(context, it)
                words = DictationCustomWords.load(context)
            },
        )
    }
}

/** The list-with-an-add-field both the wake phrases and the custom words use (iOS `SpokenPhraseListEditor`). */
@Composable
private fun WordListEditor(
    title: String,
    purpose: String,
    placeholder: String,
    items: List<String>,
    maximumCount: Int,
    maximumLength: Int,
    canonical: (String) -> String,
    onChange: (List<String>) -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    // The entry Edit put in the field; saving replaces it in place.
    var editing by remember { mutableStateOf<String?>(null) }

    fun add() {
        val item = canonical(draft)
        if (item.isEmpty()) return
        val current = editing
        if (current != null) {
            val index = items.indexOf(current)
            if (index >= 0) onChange(items.toMutableList().also { it[index] = item })
        } else {
            if (items.size >= maximumCount) return
            onChange(items + item)
        }
        draft = ""
        editing = null
    }

    Text(title, color = ConduitColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    Footnote(purpose)
    items.forEach { item ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(item, color = ConduitColors.TextPrimary, fontSize = 15.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { draft = item; editing = item }) { Text(tr("Edit")) }
            TextButton(onClick = {
                if (editing == item) { editing = null; draft = "" }
                onChange(items.filter { it != item })
            }) { Text(tr("Delete"), color = ConduitColors.Attention) }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .weight(1f)
                .background(ConduitColors.overlay(0.06f), RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            if (draft.isEmpty()) Text(placeholder, color = ConduitColors.TextSecondary, fontSize = 15.sp)
            BasicTextField(
                value = draft,
                onValueChange = { draft = it.take(maximumLength) },
                singleLine = true,
                textStyle = TextStyle(color = ConduitColors.TextPrimary, fontSize = 15.sp),
                cursorBrush = SolidColor(ConduitColors.Accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Button(
            onClick = ::add,
            enabled = canonical(draft).isNotEmpty() && (editing != null || items.size < maximumCount),
        ) { Text(if (editing == null) tr("Add") else tr("Save")) }
    }
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = ConduitColors.TextPrimary, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled, colors = accentSwitchColors())
    }
}

/** A row that opens a menu of [choices] and reports the index picked. */
@Composable
private fun ChoiceRow(title: String, value: String, choices: List<String>, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { open = true },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, color = ConduitColors.TextSecondary, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text(value, color = ConduitColors.Accent, fontSize = 16.sp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEachIndexed { index, choice ->
                DropdownMenuItem(text = { Text(choice) }, onClick = { open = false; onPick(index) })
            }
        }
    }
}

/** The address field's example: an address on the user's own network, never translated. */
private const val SPEECH_SERVER_URL_PLACEHOLDER = "ws://192.168.1.20:8765/v1/realtime"

/**
 * Settings > Voice > Local Live's "Your speech server": iOS `LocalLiveViews`'s
 * `LocalLiveSettingsSection` (the part that isn't agent mode) with `SpeechServerSettingsView` and
 * `SpeechServerVoiceSettingsView(showsIntro: false)` inside it.
 *
 * The values are the profile's Hermes config (`voice.speech_server`), which the host's relay reads
 * when it dials the server: they are saved to the host, never kept on this phone.
 *
 * Not ported: the known-server presets, the Model/Voice/Transcription model name fields, the drafts
 * kept on the phone (#1533), the server's own-model switch and the fast model (agent mode).
 */
@Composable
private fun SpeechServerSection(app: ConduitApp) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var status by remember { mutableStateOf<SpeechServerStatus?>(null) }
    var localLive by remember { mutableStateOf<LocalLiveStatus?>(null) }
    var answered by remember { mutableStateOf(false) }
    var urlDraft by remember { mutableStateOf("") }
    var urlTouched by remember { mutableStateOf(false) }
    var keyDraft by remember { mutableStateOf("") }
    var driveTurnsDraft by remember { mutableStateOf<Boolean?>(null) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<SpeechServerTestResult?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var rotating by remember { mutableStateOf(false) }
    var rotateError by remember { mutableStateOf<String?>(null) }

    suspend fun readStatus() {
        val loaded = try {
            app.speechServerApi.status()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorMessage = e.message
            null
        }
        if (loaded != null) {
            val first = !answered
            status = loaded
            answered = true
            // The host's address until the field is touched: a kept draft never writes back (#1533).
            if (first || !urlTouched) urlDraft = loaded.url.orEmpty()
        }
        localLive = try {
            app.localLiveClient.status()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LocalLiveStatus.unavailable(e.message ?: tr("Local Live is not available on this Hermes server."))
        }
    }

    fun runTest() {
        scope.launch {
            testing = true
            testResult = app.speechServerApi.test()
            testing = false
        }
    }

    fun save() {
        scope.launch {
            errorMessage = null
            testResult = null
            val url = urlDraft.trim()
            if (url != (status?.url ?: "")) {
                if (!app.speechServerApi.saveUrl(url)) {
                    errorMessage = tr("Could not load voice settings to save this change.")
                    readStatus()
                    return@launch
                }
            }
            val key = keyDraft.trim()
            if (key.isNotEmpty()) {
                if (!app.speechServerApi.saveKey(key)) {
                    errorMessage = tr("Could not load voice settings to save this change.")
                    readStatus()
                    return@launch
                }
                keyDraft = ""
            }
            urlTouched = false
            readStatus()
            // As iOS saveAll: a server the host can now reach is tested straight away.
            if (status?.available == true) runTest()
        }
    }

    fun removeKey() {
        scope.launch {
            errorMessage = null
            testResult = null
            if (!app.speechServerApi.saveKey("")) {
                errorMessage = tr("Could not load voice settings to save this change.")
            }
            readStatus()
        }
    }

    fun rotate() {
        scope.launch {
            rotating = true
            rotateError = null
            try {
                app.localLiveClient.rotateKey()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                rotateError = e.message
            }
            rotating = false
            readStatus()
        }
    }

    LaunchedEffect(Unit) { readStatus() }

    InfoSection(tr("Your speech server")) {
        // Whether Hermes can run a call here, before the settings that make it so.
        Footnote(
            when {
                localLive == null -> tr("Checking with Hermes…")
                localLive!!.available -> tr("Ready on this Hermes server.")
                else -> localLive!!.reason ?: tr("Local Live is not available on this Hermes server.")
            },
        )
        Footnote(tr("A hands-free call through a speech server you run, such as Hugging Face speech-to-speech. Everything you say goes to Hermes as a turn in the call's chat, and Hermes' reply is spoken as it is written."))

        Text(tr("1. Your speech server"), color = ConduitColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Footnote(tr("Your voice is recognized by a server you run, such as Hugging Face speech-to-speech or the one Hermes Live Voice starts. Hermes connects to it for Conduit, so it can run on another machine on your network."))

        val current = status
        if (current != null && current.pluginMissing) {
            Text(
                current.reason ?: tr("Update the Conduit plugin on your Hermes host to use your own speech server."),
                color = ConduitColors.Attention, fontSize = 13.sp, lineHeight = 17.sp,
            )
        } else {
            Text(tr("Server address"), color = ConduitColors.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ConduitColors.overlay(0.06f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                if (urlDraft.isEmpty()) {
                    Text(SPEECH_SERVER_URL_PLACEHOLDER, color = ConduitColors.TextSecondary, fontSize = 15.sp)
                }
                BasicTextField(
                    value = urlDraft,
                    onValueChange = { urlDraft = it; urlTouched = true },
                    singleLine = true,
                    enabled = answered,
                    textStyle = TextStyle(color = ConduitColors.TextPrimary, fontSize = 15.sp),
                    cursorBrush = SolidColor(ConduitColors.Accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Footnote(tr("Plain ws:// works for home network and Tailscale addresses. A server on the internet needs wss://."))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Key"), color = ConduitColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(if (current?.hasKey == true) tr("Set") else tr("None"), color = ConduitColors.TextSecondary, fontSize = 13.sp)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ConduitColors.overlay(0.06f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                if (keyDraft.isEmpty()) {
                    Text(tr("Optional, for a server behind a login"), color = ConduitColors.TextSecondary, fontSize = 15.sp)
                }
                BasicTextField(
                    value = keyDraft,
                    onValueChange = { keyDraft = it },
                    singleLine = true,
                    enabled = answered,
                    visualTransformation = PasswordVisualTransformation(),
                    textStyle = TextStyle(color = ConduitColors.TextPrimary, fontSize = 15.sp),
                    cursorBrush = SolidColor(ConduitColors.Accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (current != null && current.driveTurns != null && current.configured) {
                ToggleRow(tr("Hermes answers"), driveTurnsDraft ?: current.driveTurns == true, enabled = answered) { on ->
                    // The switch saves by itself and then shows what the host has.
                    driveTurnsDraft = on
                    scope.launch {
                        val saved = app.speechServerApi.saveDrivesTurns(on)
                        if (!saved) errorMessage = tr("Could not load voice settings to save this change.")
                        driveTurnsDraft = null
                        readStatus()
                    }
                }
                Footnote(tr("For a server with a model of its own, such as a hosted realtime model: it then only listens and reads Hermes' replies aloud. Leave it off for a server you point at Conduit, such as speech-to-speech."))
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = ::save,
                    enabled = answered && (urlDraft.trim() != (current?.url ?: "") || keyDraft.trim().isNotEmpty()),
                ) { Text(tr("Save")) }
                TextButton(onClick = ::runTest, enabled = current?.configured == true && !testing) {
                    Text(tr("Test connection"))
                }
                if (current?.hasKey == true) {
                    TextButton(onClick = ::removeKey) {
                        Text(tr("Remove key"), color = ConduitColors.Attention, fontSize = 13.sp)
                    }
                }
            }

            errorMessage?.let {
                Text(it, color = ConduitColors.Attention, fontSize = 13.sp, lineHeight = 17.sp)
            }
            val result = testResult
            if (result != null) {
                Text(
                    result.message,
                    color = if (result.connected) ConduitColors.Accent else ConduitColors.Attention,
                    fontSize = 13.sp, lineHeight = 17.sp,
                )
                if (result.connected && result.answersAlone == true && current?.driveTurns == false) {
                    Text(
                        tr("This server has a model of its own. Turn on Hermes answers to have Hermes answer your calls on it."),
                        color = ConduitColors.Attention, fontSize = 13.sp, lineHeight = 17.sp,
                    )
                }
            } else if (current != null && current.configured && !current.available && current.reason != null) {
                Text(current.reason!!, color = ConduitColors.Attention, fontSize = 13.sp, lineHeight = 17.sp)
            }
        }

        Text(tr("2. Point the server at Hermes"), color = ConduitColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        SpeechServerVoicePart(
            status = localLive,
            rotating = rotating,
            rotateError = rotateError,
            onRotate = ::rotate,
            copy = { clipboard.setText(AnnotatedString(it)) },
        )
    }
}

/**
 * iOS `SpeechServerVoiceSettingsView(showsIntro: false)`: the model address, its key and the flags
 * that make the server read Hermes' replies aloud, from the plugin's Local Live status.
 */
@Composable
private fun SpeechServerVoicePart(
    status: LocalLiveStatus?,
    rotating: Boolean,
    rotateError: String?,
    onRotate: () -> Unit,
    copy: (String) -> Unit,
) {
    if (status == null) {
        Footnote(tr("Checking with Hermes…"))
        return
    }
    when {
        status.ownModel == true && status.available -> Footnote(
            tr("This server's own model answers Live calls, and the Conduit plugin runs every other call's turns on it, so there's nothing to set up on it."),
        )
        status.drivesTurns && status.available -> Footnote(
            tr("Hermes answers on this server, so there's nothing to set up on it. The Conduit plugin runs each turn and has the server read the reply aloud."),
        )
        status.modelAddress != null && status.apiKey != null -> {
            val address = status.modelAddress
            val apiKey = status.apiKey
            if (address != null && apiKey != null) {
                Footnote(
                    trf(
                        "On the speech server, set its language model to this address and key, with the model name %s. It then reads Hermes' replies aloud instead of writing its own.",
                        status.modelName,
                    ),
                )
                SpeechServerCopyRow(tr("Model address"), address, copy)
                SpeechServerCopyRow(tr("Key"), apiKey, copy)
                status.serverFlags?.let { flags -> SpeechServerCopyRow(tr("Flags for speech-to-speech"), flags, copy) }
                Footnote(tr("Run it with two pipelines so it can listen and speak at once."))
                if (status.answersAlone) {
                    Text(
                        tr("Your speech server answered a call by itself, so Hermes never got a turn. Turn on Hermes answers under Your speech server."),
                        color = ConduitColors.Attention, fontSize = 13.sp, lineHeight = 17.sp,
                    )
                } else {
                    SpeechServerLastAskedRow(status.lastRequestAtMs)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onRotate, enabled = !rotating) {
                        Text(if (rotating) tr("Making a new key…") else tr("Make a new key"), fontSize = 13.sp)
                    }
                }
                rotateError?.let {
                    Text(it, color = ConduitColors.Attention, fontSize = 13.sp, lineHeight = 17.sp)
                }
                status.agentSetupText?.let { setup ->
                    TextButton(onClick = { copy(setup) }) {
                        Text(tr("Copy setup for your agent"), fontSize = 13.sp)
                    }
                    Footnote(tr("One block with the address, key and flags, written for whoever sets up the server, such as your Hermes agent."))
                }
            }
        }
    }
    if (!status.available || (status.modelAddress == null && !status.drivesTurns)) {
        Text(
            status.reason ?: tr("Your Hermes host didn't send a key."),
            color = ConduitColors.Attention, fontSize = 13.sp, lineHeight = 17.sp,
        )
    }
}

/** A value the user copies to the server: its name, Copy, and the value under it (iOS `copyRow`). */
@Composable
private fun SpeechServerCopyRow(title: String, value: String, copy: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = ConduitColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            TextButton(onClick = { copy(value) }) { Text(tr("Copy"), fontSize = 13.sp) }
        }
        Text(value, color = ConduitColors.TextSecondary, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
    }
}

/**
 * When the server last asked the plugin for words. iOS formats it relative ("5 minutes ago"); the
 * Android port shows the absolute time.
 */
@Composable
private fun SpeechServerLastAskedRow(lastRequestAtMs: Long?) {
    if (lastRequestAtMs != null) {
        val time = SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(lastRequestAtMs))
        Footnote(trf("Your speech server last asked for words at %s. It's pointed here.", time))
    } else {
        Footnote(tr("Your speech server hasn't asked for words yet. Set the address and key on it, then restart it."))
    }
}
