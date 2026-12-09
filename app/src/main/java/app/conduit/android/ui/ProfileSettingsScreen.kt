package app.conduit.android.ui

import app.conduit.android.data.tr
import app.conduit.android.data.trf
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.conduit.android.data.ProfileConfigOptions
import app.conduit.android.data.ProfileConfigSchema
import app.conduit.android.data.ProfileSettingControl
import app.conduit.android.data.ProfileSettingField
import app.conduit.android.data.ProfileSettingValue
import app.conduit.android.data.ProfileSettings
import app.conduit.android.data.ProfileSettingsPage
import app.conduit.android.data.ReplySpeedSetting
import app.conduit.android.ui.theme.ConduitColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * One of Settings' config-driven pages, ported from iOS
 * `ProfileConfigSettingsPage` (AuxiliaryViews.swift:3418-3840): a title and
 * subtitle, then a card per section, each row a setting's name over what it
 * does and its control. Saves are one at a time, a failed save shows under
 * its row and puts the old value back, and a text or number field is saved
 * on commit (Done or Save), as iOS does.
 */
@Composable
fun ProfileSettingsScreen(
    connection: ConduitConnection,
    page: ProfileSettingsPage,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    val scope = rememberCoroutineScope()
    val state = remember(page) { SettingsPageState(connection, scope) }

    LaunchedEffect(page) { state.load(page) }
    LaunchedEffect(state.savedKey) {
        val key = state.savedKey ?: return@LaunchedEffect
        delay(SAVED_CONFIRMATION_MS)
        if (state.savedKey == key) state.savedKey = null
    }

    val cards = buildList {
        if (page.fields.isNotEmpty()) add(page.fieldsHeader?.let { tr(it) } to page.fields)
        page.sections.forEach { add(tr(it.title) to it.fields) }
    }.mapNotNull { (title, fields) ->
        val shown = fields.mapNotNull { state.schema.resolve(it) }
        if (shown.isEmpty()) null else title to shown
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                Icon(
                    ConduitIcons.ChevronBack,
                    contentDescription = tr("Back"),
                    tint = ConduitColors.TextPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = tr(page.title),
                color = ConduitColors.TextPrimary,
                fontSize = 24.sp,
                lineHeight = 29.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        if (page.subtitle.isNotEmpty()) {
            Text(
                text = tr(page.subtitle),
                color = ConduitColors.TextSecondary,
                fontSize = 13.sp,
                lineHeight = 17.sp,
            )
        }

        // The default model comes first, then the page's own fields (iOS `leadingSection`).
        if (page == ProfileSettingsPage.MODEL) {
            ModelDefaultsSection(connection)
            FallbackModelsSection(connection)
            HelperModelsSection(connection)
        }

        if (state.loading) {
            Column(
                modifier = Modifier.fillMaxWidth().height(180.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                CircularProgressIndicator(color = ConduitColors.Accent, strokeWidth = 2.dp)
                Text(tr("Loading profile settings…"), color = ConduitColors.TextSecondary, fontSize = 14.sp)
            }
        } else {
            state.loadError?.let { message ->
                Text(tr(message), color = ConduitColors.Attention, fontSize = 13.sp)
            }
            cards.forEach { (title, fields) -> SettingsFieldCard(title, fields, state) }
        }
        // Kept on this device, so it shows without Hermes' answer (iOS `ReplySpeedSettings`).
        if (page == ProfileSettingsPage.CHAT) {
            ReplySpeedCard()
            ChatDeviceSettingsCards()
        }
    }
}

/**
 * Show reply speed (iOS `ReplySpeedSettings`, AuxiliaryViews.swift:2115-2135):
 * each reply's tokens per second beside its time, as the plugin measured it.
 * Kept on this device, off by default.
 */
@Composable
private fun ReplySpeedCard() {
    val context = LocalContext.current
    val enabled by ReplySpeedSetting.enabled.collectAsStateWithLifecycle()
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            Box(Modifier.size(6.dp).background(ConduitColors.Aura, CircleShape))
            Spacer(Modifier.width(7.dp))
            Text(
                text = tr("Reply speed"),
                color = ConduitColors.TextSecondary,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(8.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(ConduitColors.overlay(0.05f), RoundedCornerShape(20.dp))
                .border(0.5.dp, ConduitColors.overlay(0.07f), RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Shows how fast each reply was written, in tokens per second, at the start of its row. " +
                    "The Conduit plugin measures it from your provider's token counts and the time the model " +
                    "spent writing, so replies from before plugin 0.204.0 show none.",
                color = ConduitColors.TextSecondary,
                fontSize = 13.sp,
                lineHeight = 17.sp,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = tr("Show reply speed"),
                    color = ConduitColors.TextPrimary,
                    fontSize = 16.sp,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = enabled,
                    onCheckedChange = { ReplySpeedSetting.set(context, it) },
                    colors = accentSwitchColors(),
                )
            }
        }
    }
}

/** The page's state: the values Hermes gave, the schema, the dynamic choices, and each row's save status. */
private class SettingsPageState(
    private val connection: ConduitConnection,
    private val scope: CoroutineScope,
) {
    var values by mutableStateOf<Map<String, ProfileSettingValue>>(emptyMap())
    var drafts by mutableStateOf<Map<String, String>>(emptyMap())
    var schema by mutableStateOf(ProfileConfigSchema())
    var options by mutableStateOf(ProfileConfigOptions())
    var loading by mutableStateOf(true)
    var loadError by mutableStateOf<String?>(null)
    var savingKey by mutableStateOf<String?>(null)
    var savedKey by mutableStateOf<String?>(null)
    var fieldErrors by mutableStateOf<Map<String, String>>(emptyMap())

    suspend fun load(page: ProfileSettingsPage) {
        loading = true
        loadError = null
        schema = try {
            connection.profileConfigSchema()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ProfileConfigSchema()
        }
        options = try {
            connection.profileConfigOptions()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ProfileConfigOptions()
        }
        val loaded = try {
            connection.profileSettings(page.keys)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = "Could not load profile settings."
            emptyMap()
        }
        values = loaded
        drafts = loaded.mapValues { it.value.textValue ?: "" }
        loading = false
    }

    fun value(field: ProfileSettingField): ProfileSettingValue? = values[field.key]

    fun boolValue(field: ProfileSettingField, defaultValue: Boolean): Boolean =
        value(field)?.boolValue ?: defaultValue

    fun textValue(field: ProfileSettingField, defaultValue: String): String =
        value(field)?.textValue ?: defaultValue

    /** What a text field shows: what was typed here, else the saved value, else the control's default. */
    fun draft(field: ProfileSettingField): String =
        drafts[field.key] ?: defaultValueText(field)

    fun editDraft(field: ProfileSettingField, text: String) {
        drafts = drafts + (field.key to text)
        fieldErrors = fieldErrors - field.key
    }

    /** Saves the typed value of a text, number, list or time-zone field (iOS `saveDraft`). */
    fun commitDraft(field: ProfileSettingField) {
        if (savingKey != null) return
        val raw = draft(field)
        when (val control = field.control) {
            is ProfileSettingControl.Number -> {
                val number = ProfileSettingValue.parseNumber(raw)
                if (number == null) {
                    fieldErrors = fieldErrors + (field.key to trf("Enter a valid number for %s.", field.label))
                    return
                }
                commit(field, ProfileSettingValue.Number(number))
            }
            ProfileSettingControl.TimeZone -> {
                val zone = resolveTimeZone(raw)
                if (zone == null) {
                    fieldErrors = fieldErrors + (
                        field.key to tr("That isn't a time zone name. Use one like America/Toronto or Europe/Paris, or leave it blank for the server's local time.")
                        )
                    return
                }
                drafts = drafts + (field.key to zone)
                commit(field, ProfileSettingValue.Text(zone))
            }
            ProfileSettingControl.StringList -> {
                commit(field, ProfileSettingValue.StringList(listEntries(raw)))
            }
            else -> {
                // A `Text` field; any other control's draft is its text.
                commit(field, ProfileSettingValue.Text(raw))
            }
        }
    }

    /** Saves one value, one save at a time; a failure shows and puts the old value back. */
    fun commit(field: ProfileSettingField, value: ProfileSettingValue) {
        if (savingKey != null) return
        val previous = values[field.key]
        values = values + (field.key to value)
        fieldErrors = fieldErrors - field.key
        if (savedKey == field.key) savedKey = null
        savingKey = field.key
        scope.launch {
            val ok = try {
                connection.setProfileSetting(field.key, value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (ok) {
                when (field.control) {
                    is ProfileSettingControl.Text,
                    is ProfileSettingControl.Number,
                    ProfileSettingControl.StringList,
                    ProfileSettingControl.TimeZone -> drafts = drafts + (field.key to (value.textValue ?: ""))
                    else -> Unit
                }
                if (savingKey == field.key) savingKey = null
                savedKey = field.key
            } else {
                values = if (previous == null) values - field.key else values + (field.key to previous)
                fieldErrors = fieldErrors + (field.key to trf("Could not save %s.", field.label))
                if (savingKey == field.key) savingKey = null
            }
        }
    }

    private fun defaultValueText(field: ProfileSettingField): String = when (val control = field.control) {
        is ProfileSettingControl.Text -> control.defaultValue
        is ProfileSettingControl.Number -> ProfileSettingValue.numberText(control.defaultValue)
        is ProfileSettingControl.Options -> control.defaultValue
        is ProfileSettingControl.LabeledOptions -> control.defaultValue
        else -> ""
    }
}

@Composable
private fun SettingsFieldCard(
    title: String?,
    fields: List<ProfileSettingField>,
    state: SettingsPageState,
) {
    Column {
        if (title != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                Box(Modifier.size(6.dp).background(ConduitColors.Aura, CircleShape))
                Spacer(Modifier.width(7.dp))
                Text(
                    text = tr(title),
                    color = ConduitColors.TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(ConduitColors.overlay(0.05f), RoundedCornerShape(20.dp))
                .border(0.5.dp, ConduitColors.overlay(0.07f), RoundedCornerShape(20.dp)),
        ) {
            fields.forEachIndexed { index, field ->
                if (index > 0) {
                    Box(
                        modifier = Modifier
                            .padding(start = 16.dp)
                            .fillMaxWidth()
                            .height(0.5.dp)
                            .background(ConduitColors.TextPrimary.copy(alpha = 0.14f)),
                    )
                }
                ProfileFieldRow(field, state)
            }
        }
    }
}

@Composable
private fun ProfileFieldRow(field: ProfileSettingField, state: SettingsPageState) {
    val enabled = state.savingKey == null
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        when (val control = field.control) {
            is ProfileSettingControl.Toggle -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) { FieldLabel(field) }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.boolValue(field, control.defaultValue),
                        onCheckedChange = { state.commit(field, ProfileSettingValue.Bool(it)) },
                        enabled = enabled,
                        colors = accentSwitchColors(),
                    )
                }
            }
            is ProfileSettingControl.TextToggle -> {
                val offValue = control.offValue
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) { FieldLabel(field) }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.textValue(
                            field,
                            if (control.defaultValue) control.onValue else control.offValue,
                        ) != offValue,
                        onCheckedChange = { on ->
                            state.commit(
                                field,
                                ProfileSettingValue.Text(if (on) control.onValue else control.offValue),
                            )
                        },
                        enabled = enabled,
                        colors = accentSwitchColors(),
                    )
                }
            }
            is ProfileSettingControl.Options,
            is ProfileSettingControl.LabeledOptions -> {
                FieldLabel(field)
                Spacer(Modifier.height(10.dp))
                ChoiceMenu(field, state, enabled)
            }
            is ProfileSettingControl.Text -> {
                FieldLabel(field)
                Spacer(Modifier.height(10.dp))
                TextFieldControl(field, state, enabled, KeyboardType.Text)
            }
            is ProfileSettingControl.Number -> {
                FieldLabel(field)
                Spacer(Modifier.height(10.dp))
                TextFieldControl(field, state, enabled, KeyboardType.Decimal)
            }
            ProfileSettingControl.StringList -> {
                FieldLabel(field)
                Spacer(Modifier.height(10.dp))
                ListFieldControl(field, state, enabled)
            }
            ProfileSettingControl.TimeZone -> {
                FieldLabel(field)
                Spacer(Modifier.height(10.dp))
                TextFieldControl(field, state, enabled, KeyboardType.Text, placeholder = tr("Server's local time"))
                TimeZoneShortcuts(field, state, enabled)
            }
        }
        SaveStatus(field, state)
    }
}

@Composable
private fun FieldLabel(field: ProfileSettingField) {
    Text(
        text = tr(field.label),
        color = ConduitColors.TextPrimary,
        fontSize = 15.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.SemiBold,
    )
    Text(
        text = tr(field.help),
        color = ConduitColors.TextSecondary,
        fontSize = 13.sp,
        lineHeight = 17.sp,
    )
}

@Composable
private fun ChoiceMenu(field: ProfileSettingField, state: SettingsPageState, enabled: Boolean) {
    var expanded by remember(field.key) { mutableStateOf(false) }
    val choices: List<Pair<String, String>> = when (val control = field.control) {
        is ProfileSettingControl.Options -> ProfileSettings.choices(field, state.options).map { option ->
            option to tr(ProfileSettings.labelFor(field.key, ProfileSettings.shownValue(field.key, option)))
        }
        is ProfileSettingControl.LabeledOptions -> control.options.map { it.value to tr(it.label) }
        else -> emptyList()
    }
    val current = state.textValue(field, defaultChoice(field))
    val shown = when (val control = field.control) {
        is ProfileSettingControl.Options ->
            tr(ProfileSettings.labelFor(field.key, ProfileSettings.shownValue(field.key, current)))
        is ProfileSettingControl.LabeledOptions ->
            control.options.firstOrNull { it.value == current }?.label?.let { tr(it) } ?: current
        else -> current
    }
    Column {
        Box {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ConduitColors.overlay(0.06f))
                    .border(0.5.dp, ConduitColors.overlay(0.08f), RoundedCornerShape(14.dp))
                    .clickable(enabled = enabled && choices.isNotEmpty()) { expanded = true }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(
                    text = shown,
                    color = ConduitColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Icon(
                    ConduitIcons.ChevronDown,
                    contentDescription = null,
                    tint = ConduitColors.TextSecondary,
                    modifier = Modifier.size(14.dp),
                )
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                choices.forEach { (value, label) ->
                    DropdownMenuItem(
                        text = { Text(tr(label), color = ConduitColors.TextPrimary) },
                        onClick = {
                            expanded = false
                            state.commit(field, ProfileSettingValue.Text(value))
                        },
                    )
                }
            }
        }
        if (choices.isEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(tr("No configured choices are available."), color = ConduitColors.TextSecondary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun TextFieldControl(
    field: ProfileSettingField,
    state: SettingsPageState,
    enabled: Boolean,
    keyboardType: KeyboardType,
    placeholder: String? = null,
) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = state.draft(field),
        onValueChange = { state.editDraft(field, it) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        placeholder = { Text(placeholder ?: tr(field.label), color = ConduitColors.TextSecondary) },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(
            onDone = {
                state.commitDraft(field)
                focus.clearFocus()
            },
        ),
    )
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(enabled = enabled, onClick = { state.commitDraft(field) }) { Text(tr("Save")) }
    }
}

@Composable
private fun ListFieldControl(field: ProfileSettingField, state: SettingsPageState, enabled: Boolean) {
    OutlinedTextField(
        value = state.draft(field),
        onValueChange = { state.editDraft(field, it) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        minLines = 3,
        maxLines = 8,
        placeholder = { Text(tr(field.label), color = ConduitColors.TextSecondary) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Default),
    )
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(enabled = enabled, onClick = { state.commitDraft(field) }) { Text(tr("Save")) }
    }
}

@Composable
private fun TimeZoneShortcuts(field: ProfileSettingField, state: SettingsPageState, enabled: Boolean) {
    val saved = state.textValue(field, "")
    val device = ZoneId.systemDefault().id
    if (!saved.trim().equals(device, ignoreCase = true)) {
        TextButton(
            enabled = enabled,
            onClick = {
                state.editDraft(field, device)
                state.commit(field, ProfileSettingValue.Text(device))
            },
        ) {
            Text("Use this phone's time zone ($device)", fontSize = 13.sp)
        }
    }
    if (saved.trim().isNotEmpty()) {
        TextButton(
            enabled = enabled,
            onClick = {
                state.editDraft(field, "")
                state.commit(field, ProfileSettingValue.Text(""))
            },
        ) {
            Text(tr("Use the server's local time"), fontSize = 13.sp)
        }
    }
}

@Composable
private fun SaveStatus(field: ProfileSettingField, state: SettingsPageState) {
    when {
        state.savingKey == field.key -> {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                CircularProgressIndicator(color = ConduitColors.TextSecondary, strokeWidth = 1.5.dp, modifier = Modifier.size(12.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("Saving…"), color = ConduitColors.TextSecondary, fontSize = 12.sp)
            }
        }
        state.fieldErrors[field.key] != null -> {
            Text(
                text = state.fieldErrors[field.key].orEmpty(),
                color = ConduitColors.Attention,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        state.savedKey == field.key -> {
            Text(
                text = tr("Saved"),
                color = ConduitColors.Success,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
internal fun accentSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = ConduitColors.Background,
    checkedTrackColor = ConduitColors.Accent,
    uncheckedThumbColor = ConduitColors.TextSecondary,
    uncheckedTrackColor = ConduitColors.SurfaceVariant,
)

/** The value a choice field shows before Hermes answers. */
private fun defaultChoice(field: ProfileSettingField): String = when (val control = field.control) {
    is ProfileSettingControl.Options -> control.defaultValue
    is ProfileSettingControl.LabeledOptions -> control.defaultValue
    else -> ""
}

/** One entry per line, trimmed, blank lines dropped (iOS `listEntries`). */
private fun listEntries(text: String): List<String> =
    text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }

private val zoneNames: Map<String, String> = buildMap {
    for (id in ZoneId.getAvailableZoneIds() + "UTC") {
        val key = id.lowercase()
        if (!containsKey(key)) put(key, id)
    }
}

/** A blank value is the server's local time; a known IANA name keeps its canonical spelling. */
private fun resolveTimeZone(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    return zoneNames[trimmed.lowercase()]
        ?: zoneNames[trimmed.lowercase().replace(' ', '_')]
}

private const val SAVED_CONFIRMATION_MS = 2_000L
