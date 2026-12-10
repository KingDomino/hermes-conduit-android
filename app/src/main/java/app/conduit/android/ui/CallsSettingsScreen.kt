package app.conduit.android.ui

import app.conduit.android.data.tr
import app.conduit.android.data.trf
import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.conduit.android.ConduitApp
import app.conduit.android.calls.IncomingCalls
import app.conduit.android.calls.ringtoneTitle
import app.conduit.android.data.CallsSettingsModel
import app.conduit.android.data.HermesAutoAnswer
import app.conduit.android.data.HermesCallPrefs
import app.conduit.android.data.HermesCallsApi
import app.conduit.android.data.InstallationId
import app.conduit.android.proto.HermesCallCopy
import app.conduit.android.proto.HermesCallSettings
import app.conduit.android.ui.theme.ConduitColors
import kotlinx.coroutines.launch

/**
 * Settings > Calls from Hermes, after iOS `HermesCallsSettingsPage`
 * (Views/HermesCallSettingsViews.swift, strings copied): whether Hermes may
 * call, whether "call me when it's done" works, whether Hermes may decide to
 * call and call about approvals and questions, the user's note on what's worth
 * such a call, the profile's limits, a test call, and how to use calls. The
 * settings live with the notifier plugin on the Hermes host, per profile; the
 * ringtone, "Answer automatically" and speaker start are this phone's own.
 *
 * Not built: "Don't call me while I'm at" (saved places need Plan 9's location),
 * "Have Hermes watch for this" (opens a chat with a prefilled request), and the
 * Focus contact row (Android's Do Not Disturb follows the channel instead).
 * Written in a cloud sandbox without an Android SDK: not compiled.
 */
@Composable
fun CallsSettingsScreen(connection: ConduitConnection, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as ConduitApp
    val scope = rememberCoroutineScope()
    val profile = remember(connection) { connection.savedCredentials()?.profile ?: "default" }
    val prefs = remember { HermesCallPrefs(context) }
    val model = remember(profile) {
        CallsSettingsModel(
            scope = app.appScope,
            backend = HermesCallsApi { method, path, p, query, body ->
                app.connection.dashboardPluginRequest(method, path, p, query, body)
            },
            profile = profile,
        )
    }
    LaunchedEffect(model) { model.load() }
    DisposableEffect(model) { onDispose { app.appScope.launch { model.flush() } } }
    val state by model.state.collectAsState()
    val status = state.status
    val draft = state.draft

    var rings by remember { mutableStateOf(prefs.ringsLikeCall) }
    var ringtoneAll by remember { mutableStateOf(prefs.ringtoneForAll) }
    var ringtoneOwn by remember { mutableStateOf(prefs.ownRingtone(profile)) }
    var autoAnswer by remember { mutableStateOf(prefs.autoAnswer(profile)) }
    var speaker by remember { mutableStateOf(prefs.startsOnSpeaker) }
    var rulesText by remember(status?.settings?.rules) { mutableStateOf(status?.settings?.rules.orEmpty()) }

    // The system's own ringtone picker: any sound on the phone, as Android allows.
    var pickingOwn by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val picked: Uri? = result.data?.let {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                it.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION") it.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
        }
        // A silent pick (null) keeps the phone's default rather than ringing nothing.
        if (pickingOwn) {
            ringtoneOwn = picked?.toString()
            prefs.setOwnRingtone(profile, ringtoneOwn)
        } else {
            ringtoneAll = picked?.toString()
            prefs.ringtoneForAll = ringtoneAll
        }
    }
    fun pickRingtone(own: Boolean, current: String?) {
        pickingOwn = own
        picker.launch(
            Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                putExtra(
                    RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                    current?.let(Uri::parse) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                )
            },
        )
    }

    val botName = remember(profile) { if (profile == "default") HermesCallCopy.DEFAULT_NAME else profile.replaceFirstChar { it.uppercase() } }

    InfoPage(tr("Calls from Hermes"), onBack) {
        InfoSection(tr("Try a test call")) {
            Footnote("The host rings the phone calls go to at once, with no chat and no model, and says where it went.")
            ActionButton(
                label = if (state.testing) tr("Ringing…") else tr("Test a call"),
                tint = ConduitColors.Aura,
                enabled = !state.testing && status?.paired == true,
            ) { model.testCall(InstallationId.of(context)) }
            state.testMessage?.let {
                Text(it, color = if (state.testRang) ConduitColors.Success else ConduitColors.Attention, fontSize = 13.sp, lineHeight = 17.sp)
            }
        }

        InfoSection(tr("Calls from Hermes")) {
            when {
                status != null -> {
                    ToggleRow(tr("Hermes can call me"), draft.enabled, enabled = status.paired) { on -> model.change { it.copy(enabled = on) } }
                    Footnote("When a job you asked about is done, Hermes calls you so you can talk it through. Your phone rings like a phone call; where it can't, a “Hermes wants to talk” notification comes instead: tap Talk to answer.")
                    if (!status.paired) {
                        Text(
                            tr("Turn on notifications for this profile first, in Settings under Notifications: Hermes calls you through them."),
                            color = ConduitColors.Attention, fontSize = 13.sp, lineHeight = 17.sp,
                        )
                    }
                    if (draft.enabled) {
                        ToggleRow(tr("Ring like a phone call"), rings) { on -> rings = on; prefs.ringsLikeCall = on }
                        Footnote("On this phone. Off, a “Hermes wants to talk” notification comes instead: tap Talk to answer.")
                        if (rings) {
                            PickerRow(tr("Ringtone"), ringtoneTitle(context, ringtoneAll)) { pickRingtone(own = false, current = ringtoneAll) }
                            if (profile != "default") {
                                PickerRow(
                                    trf("Ringtone for %s", botName),
                                    if (ringtoneOwn == null) tr("Same as other bots") else ringtoneTitle(context, ringtoneOwn),
                                ) { pickRingtone(own = true, current = ringtoneOwn) }
                                if (ringtoneOwn != null) {
                                    ActionButton("Use the same ringtone as other bots", ConduitColors.TextSecondary) {
                                        ringtoneOwn = null
                                        prefs.setOwnRingtone(profile, null)
                                    }
                                }
                            }
                            Footnote("Each bot can ring with its own tone, any sound on this phone.")
                            ChoiceRow(tr("Answer automatically"), autoAnswer.title, HermesAutoAnswer.values().map { it.title }) { index ->
                                autoAnswer = HermesAutoAnswer.values()[index]
                                prefs.setAutoAnswer(profile, autoAnswer)
                            }
                            Footnote("Calls from $botName connect on their own after the wait. Decline while it rings to stop it. A call never answers while you're on another call. Android may keep the call ringing until you tap Answer when the app is closed.")
                            ToggleRow(tr("Start on the speaker"), speaker) { on -> speaker = on; prefs.startsOnSpeaker = on }
                            Footnote("A call you answer starts on the speaker instead of the earpiece, unless headphones or a car are connected. For every bot, on this phone. Takes effect once live voice is added.")
                        }
                        ToggleRow(tr("Call when I ask"), draft.whenAsked) { on -> model.change { it.copy(whenAsked = on) } }
                        Footnote(tr("Say “call me when it's done” during a live call, or ask Hermes in a chat to call you. Hermes calls about that job once the call has ended; if it finishes while you're still talking, you hear about it in the call instead."))
                        if (draft.decides != null) {
                            ToggleRow(tr("Hermes decides when to call"), draft.decides == true) { on -> model.change { it.copy(decides = on) } }
                            Footnote(tr("Hermes may also call on its own when news can't wait, within your limits. It never calls for routine updates."))
                        }
                        if (draft.decides == true && draft.rules != null) {
                            RulesField(rulesText, status.rulesMax) { text ->
                                val limited = HermesCallCopy.limitRules(text, status.rulesMax) ?: text
                                rulesText = limited
                            }
                            ActionButton("Save note", ConduitColors.Accent, enabled = HermesCallCopy.rules(rulesText) != draft.rules) {
                                model.change { it.copy(rules = HermesCallCopy.rules(rulesText)) }
                            }
                        }
                        if (draft.alerts != null) {
                            ToggleRow(tr("Call about approvals and questions"), draft.alerts == true) { on -> model.change { it.copy(alerts = on) } }
                            Footnote(
                                if (draft.alerts == true && draft.quietAtScreen == true) {
                                    tr("Hermes calls when it has waited for your OK or an answer, or when a request fails. In a live call you can answer out loud.")
                                } else {
                                    tr("Hermes calls when it has waited a minute for your OK or an answer, or when a request fails. In a live call you can answer out loud.")
                                },
                            )
                        }
                        if (draft.alerts == true && draft.quietAtScreen != null) {
                            ToggleRow(tr("Wait while I'm at a screen"), draft.quietAtScreen == true) { on -> model.change { it.copy(quietAtScreen = on) } }
                            Footnote(tr("When this is on, Hermes waits longer before calling, up to 10 minutes, while you're talking to it in Hermes Desktop, the dashboard or a terminal, or have the chat open in Conduit, and a failed request there only sends a notification."))
                        }
                        val gaps = HermesCallCopy.gapChoices(status.minGapBounds, draft.minGapSeconds)
                        ChoiceRow(tr("Time between calls"), HermesCallCopy.gap(draft.minGapSeconds), gaps.map(HermesCallCopy::gap)) { index ->
                            model.change { it.copy(minGapSeconds = gaps[index]) }
                        }
                        StepperRow(trf("Calls per hour: %s", draft.perHour), draft.perHour, status.perHourBounds) { v -> model.change { it.copy(perHour = v) } }
                        StepperRow(trf("Calls per day: %s", draft.perDay), draft.perDay, status.perDayBounds) { v -> model.change { it.copy(perDay = v) } }
                        Footnote(tr("Past a limit, a finished job sends its usual notification instead of calling. These settings are this profile's, kept on your Hermes host."))
                    }
                    if (state.saveFailed) {
                        Text(tr("Hermes didn't take that change. The settings are back as the host keeps them."), color = ConduitColors.Attention, fontSize = 13.sp, lineHeight = 17.sp)
                    }
                }
                state.loadFailed -> {
                    Footnote(tr("Couldn't read Hermes' call settings."))
                    ActionButton(tr("Try again"), ConduitColors.Accent) { model.load() }
                }
                else -> Footnote(tr("Loading call settings…"))
            }
        }

        InfoSection(tr("How to use calls")) {
            Footnote("Ask in any chat or voice call: “Call me when the tests finish.” Your phone rings once the job is done, and answering opens that chat.")
            if (draft.decides != null) {
                Footnote(tr("To be called when something happens, ask Hermes to watch for it: “Check my homelab every 5 minutes and call me if it's down for more than 10 minutes.” Hermes sets up a scheduled check that calls you."))
            }
            if (draft.rules != null) {
                Footnote(tr("To let Hermes call on its own, turn on Hermes decides when to call and write what's worth a call. Hermes checks your note before each call it decides to make."))
            } else if (draft.decides != null) {
                Footnote(tr("To let Hermes call on its own when news can't wait, turn on Hermes decides when to call."))
            }
            Footnote(tr("If you decline or miss a call, Hermes knows the next time you write in that chat."))
        }
    }
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(tr(title), color = ConduitColors.TextPrimary, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled, colors = accentSwitchColors())
    }
}

@Composable
private fun PickerRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(tr(title), color = ConduitColors.TextSecondary, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Text(value, color = ConduitColors.Accent, fontSize = 16.sp)
    }
}

/** A row that opens a menu of [choices] and reports the index picked. */
@Composable
private fun ChoiceRow(title: String, value: String, choices: List<String>, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        PickerRow(title, value) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEachIndexed { index, choice ->
                DropdownMenuItem(text = { Text(choice) }, onClick = { open = false; onPick(index) })
            }
        }
    }
}

@Composable
private fun StepperRow(title: String, value: Int, bounds: IntRange, onChange: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(tr(title), color = ConduitColors.TextPrimary, fontSize = 16.sp, modifier = Modifier.weight(1f))
        StepperButton("−", enabled = value > bounds.first) { onChange(value - 1) }
        Spacer(Modifier.size(8.dp))
        StepperButton("+", enabled = value < bounds.last) { onChange(value + 1) }
    }
}

@Composable
private fun StepperButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(tr(label), color = if (enabled) ConduitColors.Accent else ConduitColors.TextSecondary, fontSize = 22.sp)
    }
}

@Composable
private fun RulesField(text: String, max: Int, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tr("What's worth a call"), color = ConduitColors.TextPrimary, fontSize = 16.sp)
        BasicTextField(
            value = text,
            onValueChange = onChange,
            textStyle = TextStyle(color = ConduitColors.TextPrimary, fontSize = 15.sp, lineHeight = 20.sp),
            cursorBrush = SolidColor(ConduitColors.Accent),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 90.dp)
                .padding(vertical = 4.dp),
        )
        Text(
            "${text.codePointCount(0, text.length)} / $max. One line per thing worth a call; Hermes checks it before each call it decides to make.",
            color = ConduitColors.TextSecondary, fontSize = 12.sp,
        )
    }
}
