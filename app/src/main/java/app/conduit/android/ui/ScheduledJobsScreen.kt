package app.conduit.android.ui

import app.conduit.android.data.tr
import app.conduit.android.data.trf
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.conduit.android.data.CronApi
import app.conduit.android.data.CronBlueprint
import app.conduit.android.data.CronDeliveryTarget
import app.conduit.android.data.CronJob
import app.conduit.android.data.CronJobAction
import app.conduit.android.data.CronJobDraft
import app.conduit.android.data.CronPinLogic
import app.conduit.android.data.CronPins
import app.conduit.android.data.CronRun
import app.conduit.android.data.CronScheduleDraft
import app.conduit.android.data.CronScheduleText
import app.conduit.android.net.dashboardErrorMessage
import app.conduit.android.ui.theme.ConduitColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

private val ScheduledDestructive = Color(0xFFFF453A)

/** The scheduled jobs' reads and writes, one write at a time (iOS `AppState+ScheduledJobs`). */
internal class ScheduledController(
    private val api: CronApi?,
    private val profile: String,
    private val context: android.content.Context,
) {
    var jobs by mutableStateOf<List<CronJob>>(emptyList())
    var loaded by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    /** The job a write is in flight for; while set, other writes are refused (iOS `cronJobActionID`). */
    var actingId by mutableStateOf<String?>(null)

    var runs by mutableStateOf<List<CronRun>>(emptyList())
    var runsJobId by mutableStateOf<String?>(null)
    var runsLoaded by mutableStateOf(false)
    var runsFailure by mutableStateOf<String?>(null)

    var targets by mutableStateOf<List<CronDeliveryTarget>>(emptyList())

    suspend fun load() {
        val api = api ?: run { error = tr("Connect to Hermes to check."); loaded = true; return }
        loading = true
        try {
            jobs = api.jobs(profile)
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = trf("Could not load scheduled jobs: %s", describe(e))
        } finally {
            loading = false
            loaded = true
        }
    }

    suspend fun perform(action: CronJobAction, job: CronJob): Boolean {
        val api = api ?: return false
        if (actingId != null) return false
        actingId = job.id
        return try {
            val updated = api.perform(action, job.id, profile)
            if (updated != null) replace(updated) else load()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // One whole sentence per action, as iOS words them.
            val reason = describe(e)
            error = when (action) {
                CronJobAction.PAUSE -> trf("Could not pause scheduled job: %s", reason)
                CronJobAction.RESUME -> trf("Could not resume scheduled job: %s", reason)
                CronJobAction.TRIGGER -> trf("Could not run scheduled job: %s", reason)
            }
            false
        } finally {
            actingId = null
        }
    }

    suspend fun delete(job: CronJob): Boolean {
        val api = api ?: return false
        if (actingId != null) return false
        actingId = job.id
        return try {
            api.delete(job.id, profile)
            jobs = jobs.filterNot { it.id == job.id }
            // A deleted job's pin goes with it (iOS V2ScheduledList's alert).
            CronPins.forget(context, profile, job.id)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = trf("Could not delete scheduled job: %s", describe(e))
            false
        } finally {
            actingId = null
        }
    }

    /** Throws Hermes' reason for the editor to show (a schedule it can't read, a missing prompt). */
    suspend fun create(draft: CronJobDraft) {
        val api = api ?: throw IOException(tr("Connect to Hermes to check."))
        val body = draft.createBody() ?: return
        // Both from the form as it was asked to save: the Advanced rows stay
        // editable while Hermes answers (iOS CronJobEditorSheet.save).
        val followUp = draft.createFollowUpUpdates()
        val created = api.create(body, profile)
        if (created == null) {
            load()
            return
        }
        jobs = (jobs.filterNot { it.id == created.id } + created).sortedBy { it.displayName.lowercase() }
        // Hermes' create takes no monitor; the new job gets it as one edit.
        if (followUp != null) {
            try {
                api.update(created.id, followUp, profile)?.let { replace(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The job itself is saved; only its advanced settings aren't.
                error = trf("The job is saved, but not its advanced settings: %s", describe(e))
            }
        }
    }

    /** Hermes' blueprint catalog, for the gallery; throws so the sheet can say why. */
    suspend fun loadBlueprints(): List<CronBlueprint> {
        val api = api ?: throw IOException(tr("Connect to Hermes to check."))
        return api.blueprints(profile)
    }

    /** Fills a blueprint's blanks and creates its job (iOS `instantiateCronBlueprint`). */
    suspend fun createFromBlueprint(blueprint: CronBlueprint, values: Map<String, String>): CronJob? {
        val api = api ?: throw IOException(tr("Connect to Hermes to check."))
        val created = api.instantiateBlueprint(
            blueprint.key,
            CronBlueprint.instantiateValues(values, blueprint.fields),
            profile,
        )
        if (created != null) {
            jobs = (jobs.filterNot { it.id == created.id } + created).sortedBy { it.displayName.lowercase() }
        } else {
            load()
        }
        return created
    }

    /** Whether this Hermes keeps change monitors and continuity (0.21.6+). */
    suspend fun supportsAdvancedRun(): Boolean = try {
        api?.supportsAdvancedRun() ?: false
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    suspend fun update(job: CronJob, draft: CronJobDraft) {
        val api = api ?: throw IOException(tr("Connect to Hermes to check."))
        val updates = draft.updates(CronJobDraft.from(job))
        if (updates.isEmpty()) return
        val updated = api.update(job.id, updates, profile)
        if (updated != null) replace(updated) else load()
    }

    suspend fun loadTargets() {
        val api = api ?: return
        targets = try {
            api.deliveryTargets(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    suspend fun loadRuns(job: CronJob) {
        val api = api ?: run { runsFailure = tr("Connect to Hermes to check."); return }
        if (runsJobId != job.id) {
            runs = emptyList()
            runsLoaded = false
            runsJobId = job.id
        }
        runsFailure = null
        try {
            runs = api.runs(job.id, profile)
            runsLoaded = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runsFailure = trf("Could not load scheduled-job runs: %s", describe(e))
        }
    }

    private fun replace(updated: CronJob) {
        jobs = jobs.map { if (it.id == updated.id) updated else it }
    }

    private fun describe(e: Throwable): String = dashboardErrorMessage(e)
}

/**
 * The Tasks tab's Scheduled page, copied from iOS `V2ScheduledList`
 * (`Conduit/Views/V2/V2TasksView.swift`), `CronJobDetailSheet`
 * (`SidebarView.swift:2888-3039`) and `CronJobEditorSheet`: New job and From
 * a blueprint over the list, pinned jobs first, then each job's name,
 * schedule, next run and an on/off switch in one card, the list's footer; a
 * job's details as Settings cards with Pause or Resume, Run now, Edit and
 * Delete as glass buttons, then its prompt and run history; and an editor of
 * Name, Prompt, Schedule, Delivery and Advanced cards.
 *
 * Not ported yet: "Show runs in Chats", the notify and "let the bot act"
 * switches, the per-job Model page, and the profile-zone label on a
 * wall-clock schedule.
 */
@Composable
fun ScheduledJobsScreen(connection: ConduitConnection) {
    val context = LocalContext.current
    val api = remember(connection) { connection.cronApi() }
    val profile = remember(connection) { connection.savedCredentials()?.profile ?: "default" }
    val controller = remember(api, profile, context) { ScheduledController(api, profile, context) }
    val scope = rememberCoroutineScope()
    val pinKeys by CronPins.keys.collectAsStateWithLifecycle()
    var openJob by remember { mutableStateOf<CronJob?>(null) }
    var deleteTarget by remember { mutableStateOf<CronJob?>(null) }
    var editor by remember { mutableStateOf<EditorTarget?>(null) }
    var blueprintsOpen by remember { mutableStateOf(false) }

    LaunchedEffect(controller) { controller.load() }

    Column(modifier = Modifier.fillMaxSize()) {
        controller.error?.let {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    it,
                    color = ScheduledDestructive,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { scope.launch { controller.load() } }) { Text(tr("Try Again")) }
            }
        }
        when {
            !controller.loaded && controller.loading ->
                Box(Modifier.fillMaxWidth().height(140.dp), Alignment.Center) {
                    CircularProgressIndicator(color = ConduitColors.Accent, strokeWidth = 2.dp)
                }
            controller.jobs.isEmpty() -> EmptyScheduledJobs(
                enabled = api != null,
                onCreate = { editor = EditorTarget.Create },
                onBlueprint = { blueprintsOpen = true },
            )
            else -> {
                val (pinned, others) = CronPinLogic.split(controller.jobs, pinKeys, profile)
                LazyColumn(
                    modifier = Modifier.navigationBarsPadding(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item {
                        CreateButtons(
                            enabled = api != null,
                            onCreate = { editor = EditorTarget.Create },
                            onBlueprint = { blueprintsOpen = true },
                        )
                    }
                    if (pinned.isNotEmpty()) {
                        item { JobSectionHeader(tr("Pinned")) }
                        item {
                            JobCards(
                                jobs = pinned,
                                pinnedIds = pinned.mapTo(HashSet()) { it.id },
                                busy = controller.actingId != null,
                                onOpen = { openJob = it },
                                onTogglePin = { job -> CronPins.toggle(context, profile, job.id) },
                                onToggle = { job, on ->
                                    scope.launch {
                                        controller.perform(if (on) CronJobAction.RESUME else CronJobAction.PAUSE, job)
                                    }
                                },
                            )
                        }
                    }
                    if (others.isNotEmpty()) {
                        // A "Jobs" header only when it separates the jobs from pins.
                        if (pinned.isNotEmpty()) item { JobSectionHeader(tr("Jobs")) }
                        item {
                            JobCards(
                                jobs = others,
                                pinnedIds = emptySet(),
                                busy = controller.actingId != null,
                                onOpen = { openJob = it },
                                onTogglePin = { job -> CronPins.toggle(context, profile, job.id) },
                                onToggle = { job, on ->
                                    scope.launch {
                                        controller.perform(if (on) CronJobAction.RESUME else CronJobAction.PAUSE, job)
                                    }
                                },
                            )
                        }
                    }
                    item {
                        Text(
                            tr("Each run is saved as its own conversation. Chats lists them under the Scheduled filter. Ask Hermes to add or change a schedule."),
                            color = ConduitColors.TextSecondary,
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
        }
    }

    openJob?.let { shown ->
        // The list's copy, so a pause or an edit shows in the open sheet.
        val job = controller.jobs.firstOrNull { it.id == shown.id } ?: shown
        JobDetailSheet(
            controller = controller,
            job = job,
            onEdit = { openJob = null; editor = EditorTarget.Edit(job) },
            onDelete = { deleteTarget = job },
            onDismiss = { openJob = null },
        )
    }
    deleteTarget?.let { job ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(tr("Delete scheduled job?")) },
            text = { Text(trf("This removes %s from Hermes, so it won't run again. Chats from its past runs are kept.", job.displayName)) },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    scope.launch { if (controller.delete(job)) openJob = null }
                }) { Text(tr("Delete"), color = ScheduledDestructive) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(tr("Cancel")) } },
        )
    }
    editor?.let { target ->
        JobEditorSheet(
            controller = controller,
            target = target,
            connection = connection,
            onDismiss = { editor = null },
        )
    }
    if (blueprintsOpen) {
        CronBlueprintSheet(
            controller = controller,
            onCreated = { created -> if (created != null) openJob = created },
            onDismiss = { blueprintsOpen = false },
        )
    }
}

private sealed interface EditorTarget {
    object Create : EditorTarget
    data class Edit(val job: CronJob) : EditorTarget
}

private fun nextRunLine(job: CronJob): String {
    if (!job.isActive) return job.statusLabel
    val raw = job.nextRunAt?.takeIf { it.isNotEmpty() } ?: return job.statusLabel
    val date = CronScheduleText.parseDate(raw) ?: return trf("Next run %s", raw)
    return trf("Next run %s", CronScheduleText.runTimeText(date))
}

/**
 * A Settings card, as iOS `ConduitSettingsSection` (`AuxiliaryViews.swift:5356`):
 * a small glyph and its name over a quiet rounded card, the same shape
 * `PairingSection` and [ProfileSettingsScreen] draw.
 */
@Composable
internal fun ScheduledSection(
    title: String,
    icon: ImageVector,
    tint: Color,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = tr(title),
                color = ConduitColors.TextSecondary,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(8.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(ConduitColors.overlay(0.05f), RoundedCornerShape(20.dp))
                .border(0.5.dp, ConduitColors.overlay(0.07f), RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}

/** iOS `SettingsMetricRow`: a name on the left, what it is on the right. */
@Composable
private fun MetricLine(label: String, value: String, valueColor: Color = ConduitColors.TextPrimary) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr(label), color = ConduitColors.TextSecondary, fontSize = 15.sp)
        Spacer(Modifier.width(16.dp))
        Text(
            text = value,
            color = valueColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * iOS `conduitGlassControl` (Theme.swift:830): a full-width glass button with
 * a glyph and its name. A plain one is a quiet overlay, a tinted one washes
 * its tint, and a prominent one is the accent itself with a dark label.
 */
@Composable
private fun GlassAction(
    text: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color? = null,
    prominent: Boolean = false,
    labelColor: Color? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val fill = when {
        prominent -> ConduitColors.Accent.copy(alpha = if (enabled) 0.92f else 0.40f)
        tint != null -> tint.copy(alpha = if (enabled) 0.16f else 0.07f)
        else -> ConduitColors.overlay(if (enabled) 0.06f else 0.03f)
    }
    val content = when {
        !enabled -> ConduitColors.TextSecondary
        prominent -> ConduitColors.Background
        else -> labelColor ?: ConduitColors.Accent
    }
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(fill)
            .border(0.5.dp, ConduitColors.overlay(0.10f), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            color = content,
            fontSize = 15.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** iOS `.settingsPrimary` (AuxiliaryViews.swift:5608): an accent capsule with a glyph. */
@Composable
private fun NewJobButton(enabled: Boolean, onCreate: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .heightIn(min = 38.dp)
            .clip(CircleShape)
            .background(if (enabled) ConduitColors.Accent else ConduitColors.Accent.copy(alpha = 0.45f))
            .clickable(enabled = enabled, onClick = onCreate)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Icon(
            ConduitIcons.Add,
            contentDescription = null,
            tint = ConduitColors.Background,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = tr("New job"),
            color = ConduitColors.Background,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** iOS `.settings`: a quiet capsule with a glyph, beside New job. */
@Composable
private fun BlueprintButton(enabled: Boolean, onBlueprint: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .heightIn(min = 38.dp)
            .clip(CircleShape)
            .background(ConduitColors.overlay(if (enabled) 0.07f else 0.03f))
            .border(0.5.dp, ConduitColors.overlay(0.10f), CircleShape)
            .clickable(enabled = enabled, onClick = onBlueprint)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Icon(
            ConduitIcons.Grid,
            contentDescription = null,
            tint = if (enabled) ConduitColors.Accent else ConduitColors.TextSecondary,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = tr("From a blueprint"),
            color = if (enabled) ConduitColors.Accent else ConduitColors.TextSecondary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** New job and From a blueprint, over the list or in its empty state (iOS `createButtons`). */
@Composable
private fun CreateButtons(enabled: Boolean, onCreate: () -> Unit, onBlueprint: () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        NewJobButton(enabled = enabled, onCreate = onCreate)
        BlueprintButton(enabled = enabled, onBlueprint = onBlueprint)
    }
}

/** The list's section name, as iOS draws Pinned and Jobs (a footnote, not shouty). */
@Composable
private fun JobSectionHeader(title: String) {
    Text(
        text = title,
        color = ConduitColors.TextSecondary,
        fontSize = 13.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

/** iOS `ContentUnavailableView`: the clock, what is missing, and the two ways to start one. */
@Composable
private fun EmptyScheduledJobs(enabled: Boolean, onCreate: () -> Unit, onBlueprint: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(60.dp))
        Icon(
            ConduitIcons.Clock,
            contentDescription = null,
            tint = ConduitColors.TextSecondary,
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = tr("No Scheduled Jobs"),
            color = ConduitColors.TextPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = tr("Scheduled jobs from Hermes appear here."),
            color = ConduitColors.TextSecondary,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        CreateButtons(enabled = enabled, onCreate = onCreate, onBlueprint = onBlueprint)
    }
}

/** The jobs in one rounded group, as iOS's inset-grouped Section holds them. */
@Composable
private fun JobCards(
    jobs: List<CronJob>,
    pinnedIds: Set<String>,
    busy: Boolean,
    onOpen: (CronJob) -> Unit,
    onTogglePin: (CronJob) -> Unit,
    onToggle: (CronJob, Boolean) -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(ConduitColors.overlay(0.05f), shape)
            .border(0.5.dp, ConduitColors.overlay(0.07f), shape),
    ) {
        jobs.forEachIndexed { index, job ->
            if (index > 0) {
                Box(
                    modifier = Modifier
                        .padding(start = 14.dp)
                        .fillMaxWidth()
                        .height(0.5.dp)
                        .background(ConduitColors.overlay(0.07f)),
                )
            }
            JobRow(
                job = job,
                pinned = job.id in pinnedIds,
                busy = busy,
                onOpen = { onOpen(job) },
                onTogglePin = { onTogglePin(job) },
                onToggle = { on -> onToggle(job, on) },
            )
        }
    }
}

/** iOS `V2ScheduledList`'s row: the name (a pin when pinned), its schedule and next run, and a switch. */
@Composable
private fun JobRow(
    job: CronJob,
    pinned: Boolean,
    busy: Boolean,
    onOpen: () -> Unit,
    onTogglePin: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (pinned) {
                    Icon(
                        ConduitIcons.Pin,
                        contentDescription = tr("Pinned"),
                        tint = ConduitColors.Accent,
                        modifier = Modifier.size(11.dp),
                    )
                }
                Text(
                    tr(job.displayName),
                    color = ConduitColors.TextPrimary,
                    fontSize = 16.sp,
                    lineHeight = 21.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                CronScheduleText.describe(job) ?: tr("No schedule"),
                color = ConduitColors.TextSecondary,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val nextColor = if (job.isActive) ConduitColors.Scheduled else ConduitColors.TextPrimary.copy(alpha = 0.45f)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(
                    ConduitIcons.Clock,
                    contentDescription = null,
                    tint = nextColor,
                    modifier = Modifier.size(12.dp),
                )
                Text(
                    text = nextRunLine(job),
                    color = nextColor,
                    fontSize = 13.sp,
                    lineHeight = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!job.isFinished) {
            Switch(
                checked = job.enabled,
                enabled = !busy,
                onCheckedChange = onToggle,
                colors = accentSwitchColors(),
            )
        }
        // iOS's context menu's Pin/Unpin: touch and hold there, the row's
        // menu here, since a Compose row has no swipe actions.
        JobRowMenu(pinned = pinned, onTogglePin = onTogglePin)
    }
}

/** A job row's ⋯ menu: Pin, or Unpin (iOS `V2ScheduledList.actions`' first entry). */
@Composable
private fun JobRowMenu(pinned: Boolean, onTogglePin: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .clickable { open = true },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                ConduitIcons.Ellipsis,
                contentDescription = tr("More"),
                tint = ConduitColors.TextSecondary,
                modifier = Modifier.size(16.dp),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(if (pinned) tr("Unpin") else tr("Pin"), color = ConduitColors.TextPrimary) },
                leadingIcon = {
                    Icon(
                        ConduitIcons.Pin,
                        contentDescription = null,
                        tint = ConduitColors.Accent,
                        modifier = Modifier.size(16.dp),
                    )
                },
                onClick = {
                    open = false
                    onTogglePin()
                },
            )
        }
    }
}

/** A sheet's title bar, as iOS `ConduitSheetHeader`: the name centered, a glass close. */
@Composable
internal fun SheetHeader(title: String, onClose: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
    ) {
        Text(
            text = tr(title),
            color = ConduitColors.TextPrimary,
            fontSize = 17.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 52.dp),
        )
        val shape = RoundedCornerShape(18.dp)
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .size(44.dp)
                .clip(shape)
                .background(ConduitColors.overlay(0.06f))
                .border(0.5.dp, ConduitColors.overlay(0.10f), shape)
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                ConduitIcons.Xmark,
                contentDescription = trf("Close %s", title),
                tint = ConduitColors.TextPrimary,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

@Composable
internal fun SectionFootnote(text: String) {
    Text(text, color = ConduitColors.TextSecondary, fontSize = 13.sp, lineHeight = 17.sp)
}

private fun runTime(raw: String?): String {
    if (raw.isNullOrEmpty()) return "—"
    val date = CronScheduleText.parseDate(raw) ?: return raw
    return CronScheduleText.absoluteDateText(date)
}

/**
 * A job's details (iOS `CronJobDetailSheet`): its name over the Settings card
 * of Status, Schedule, Next run, Last run, Delivery and Model; Pause or Resume
 * and Run now side by side, then Edit job and Delete job; the prompt, which
 * can be selected and copied, and the run history.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JobDetailSheet(
    controller: ScheduledController,
    job: CronJob,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(job.id) { controller.loadRuns(job) }
    val acting = controller.actingId != null
    val working = controller.actingId == job.id

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = ConduitColors.Background,
    ) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            SheetHeader(tr("Scheduled job"), onClose = onDismiss)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ScheduledSection(job.displayName, ConduitIcons.Clock, ConduitColors.Accent) {
                    MetricLine(tr("Status"), job.statusLabel)
                    MetricLine(tr("Schedule"), CronScheduleText.describe(job) ?: "—")
                    MetricLine(tr("Next run"), if (job.isFinished) "—" else runTime(job.nextRunAt))
                    MetricLine(tr("Last run"), runTime(job.lastRunAt))
                    MetricLine(tr("Delivery"), job.deliver ?: tr("Local"))
                    job.model?.takeIf { it.isNotBlank() }?.let { model ->
                        val provider = job.provider?.takeIf { it.isNotBlank() }
                        MetricLine(tr("Model"), listOfNotNull(model, provider).joinToString(" · "))
                    }
                }
                job.lastError?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = ScheduledDestructive, fontSize = 13.sp, lineHeight = 17.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    // A finished one-shot job has nothing left to pause or resume.
                    if (!job.isFinished) {
                        GlassAction(
                            text = if (job.enabled) tr("Pause") else tr("Resume"),
                            icon = if (job.enabled) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            tint = ConduitColors.Attention,
                            enabled = !acting,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                scope.launch {
                                    controller.perform(
                                        if (job.enabled) CronJobAction.PAUSE else CronJobAction.RESUME,
                                        job,
                                    )
                                }
                            },
                        )
                    }
                    GlassAction(
                        text = if (working) tr("Working…") else tr("Run now"),
                        icon = Icons.Outlined.PlayArrow,
                        prominent = true,
                        enabled = !acting,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            scope.launch {
                                if (controller.perform(CronJobAction.TRIGGER, job)) controller.loadRuns(job)
                            }
                        },
                    )
                }
                GlassAction(tr("Edit job"), ConduitIcons.Pencil, onClick = onEdit)
                GlassAction(
                    text = tr("Delete job"),
                    icon = Icons.Outlined.Delete,
                    tint = ScheduledDestructive,
                    labelColor = ScheduledDestructive,
                    enabled = !acting,
                    onClick = onDelete,
                )
                job.prompt?.takeIf { it.isNotBlank() }?.let { prompt ->
                    ScheduledSection(tr("Prompt"), ConduitIcons.TextQuote, ConduitColors.Aura) {
                        SelectionContainer {
                            Text(
                                text = prompt,
                                color = ConduitColors.TextPrimary,
                                fontSize = 16.sp,
                                lineHeight = 21.sp,
                            )
                        }
                    }
                }
                ScheduledSection(tr("Run history"), Icons.Outlined.History, ConduitColors.Aura) {
                    when {
                        controller.runsFailure != null && !controller.runsLoaded -> {
                            SectionFootnote(controller.runsFailure.orEmpty())
                            TextButton(onClick = { scope.launch { controller.loadRuns(job) } }) {
                                Text(tr("Try Again"))
                            }
                        }
                        !controller.runsLoaded ->
                            CircularProgressIndicator(
                                color = ConduitColors.TextSecondary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                        controller.runs.isEmpty() -> SectionFootnote(tr("This job has not run yet."))
                        else -> controller.runs.forEach { run ->
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        tr(run.displayName),
                                        color = ConduitColors.TextPrimary,
                                        fontSize = 15.sp,
                                        lineHeight = 19.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        run.model ?: "Hermes",
                                        color = ConduitColors.TextSecondary,
                                        fontSize = 12.sp,
                                        lineHeight = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    run.timeLabel(),
                                    color = ConduitColors.TextTertiary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private val DAY_LABELS = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
private val ONCE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/**
 * New and Edit for a scheduled job (iOS `CronJobEditorSheet`): a card per
 * part of the form — Name, Prompt, Schedule, Delivery and the Advanced fold
 * (run mode, script, change monitor, skills, continuity) — and Cancel and
 * Create or Save at its foot.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JobEditorSheet(
    controller: ScheduledController,
    target: EditorTarget,
    connection: ConduitConnection,
    onDismiss: () -> Unit,
) {
    val edited = (target as? EditorTarget.Edit)?.job
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf(edited?.let(CronJobDraft::from) ?: CronJobDraft()) }
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var onceText by remember {
        mutableStateOf(ONCE_FORMAT.format(draft.schedule.runAt.atZone(draft.schedule.zone)))
    }
    var hourText by remember { mutableStateOf(draft.schedule.hour.toString()) }
    var minuteText by remember { mutableStateOf(draft.schedule.minute.toString().padStart(2, '0')) }
    var deliveryOpen by remember { mutableStateOf(false) }
    /** Whether this Hermes keeps change monitors and continuity (0.21.6+). */
    var supportsAdvancedRun by remember { mutableStateOf(false) }
    /** The profile's installed skills; null until the first read answers. */
    var installedSkills by remember { mutableStateOf<List<String>?>(null) }
    var skillsFailed by remember { mutableStateOf(false) }

    // The profile's installed skills for the Advanced card's picker (iOS `CronSkillsPicker`).
    val loadSkills: () -> Unit = {
        scope.launch {
            try {
                installedSkills = connection.skills().map { it.name }
                skillsFailed = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                skillsFailed = true
            }
        }
    }

    LaunchedEffect(controller) {
        controller.loadTargets()
        supportsAdvancedRun = controller.supportsAdvancedRun()
        loadSkills()
    }

    fun setSchedule(change: (CronScheduleDraft) -> CronScheduleDraft) {
        draft = draft.copy(schedule = change(draft.schedule))
    }

    val schedule = draft.schedule
    val preview = schedule.scheduleString?.let {
        schedule.previewSchedule?.let { p -> CronScheduleText.describe(p) } ?: it
    } ?: if (schedule.mode == CronScheduleDraft.Mode.TIME) tr("Pick at least one day.") else tr("Not a schedule yet.")
    val canCreate = draft.canSave && !saving

    ModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = ConduitColors.Background,
    ) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            SheetHeader(
                title = if (edited == null) tr("New scheduled job") else tr("Edit scheduled job"),
                onClose = { if (!saving) onDismiss() },
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                failure?.let {
                    Text(it, color = ScheduledDestructive, fontSize = 13.sp, lineHeight = 17.sp)
                }
                ScheduledSection(tr("Name"), Icons.Outlined.TextFields, ConduitColors.Accent) {
                    OutlinedTextField(
                        value = draft.name,
                        onValueChange = { draft = draft.copy(name = it) },
                        placeholder = { Text(tr("Name, like Morning brief")) },
                        singleLine = true,
                        enabled = !saving,
                        colors = editorFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                ScheduledSection(tr("Prompt"), ConduitIcons.TextBubble, ConduitColors.Aura) {
                    OutlinedTextField(
                        value = draft.prompt,
                        onValueChange = { draft = draft.copy(prompt = it) },
                        placeholder = { Text(tr("What Hermes should do each time")) },
                        minLines = 3,
                        maxLines = 10,
                        enabled = !saving,
                        colors = editorFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                ScheduledSection(tr("Schedule"), Icons.Outlined.CalendarMonth, ConduitColors.Attention) {
                    SegmentedChoice(
                        options = listOf(
                            CronScheduleDraft.Mode.TIME to tr("At a time"),
                            CronScheduleDraft.Mode.INTERVAL to tr("Every…"),
                            CronScheduleDraft.Mode.ONCE to tr("Once"),
                            CronScheduleDraft.Mode.CUSTOM to tr("Custom"),
                        ),
                        selected = schedule.mode,
                        enabled = !saving,
                        onSelect = { mode -> setSchedule { it.copy(mode = mode) } },
                    )
                    when (schedule.mode) {
                        CronScheduleDraft.Mode.TIME -> {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedTextField(
                                    value = hourText,
                                    onValueChange = { v ->
                                        hourText = v.filter(Char::isDigit).take(2)
                                        hourText.toIntOrNull()?.takeIf { it in 0..23 }?.let { h ->
                                            setSchedule { it.copy(hour = h) }
                                        }
                                    },
                                    label = { Text("Hour") },
                                    singleLine = true,
                                    enabled = !saving,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    colors = editorFieldColors(),
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedTextField(
                                    value = minuteText,
                                    onValueChange = { v ->
                                        minuteText = v.filter(Char::isDigit).take(2)
                                        minuteText.toIntOrNull()?.takeIf { it in 0..59 }?.let { m ->
                                            setSchedule { it.copy(minute = m) }
                                        }
                                    },
                                    label = { Text("Minute") },
                                    singleLine = true,
                                    enabled = !saving,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    colors = editorFieldColors(),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(
                                    "Every day" to CronScheduleDraft.EVERY_DAY,
                                    "Weekdays" to CronScheduleDraft.WEEKDAYS,
                                    "Weekends" to CronScheduleDraft.WEEKENDS,
                                ).forEach { (label, days) ->
                                    TextButton(
                                        enabled = !saving,
                                        onClick = { setSchedule { it.copy(days = days) } },
                                    ) { Text(tr(label), fontSize = 13.sp) }
                                }
                            }
                            WeekdayCircles(
                                days = schedule.days,
                                enabled = !saving,
                                onToggle = { day ->
                                    setSchedule { it.copy(days = if (day in it.days) it.days - day else it.days + day) }
                                },
                            )
                        }
                        CronScheduleDraft.Mode.INTERVAL -> {
                            OutlinedTextField(
                                value = schedule.intervalValue.toString(),
                                onValueChange = { v ->
                                    CronScheduleDraft.typedInterval(v)?.let { n -> setSchedule { it.copy(intervalValue = n) } }
                                },
                                label = { Text(tr("Every…")) },
                                singleLine = true,
                                enabled = !saving,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                colors = editorFieldColors(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            SegmentedChoice(
                                options = listOf(
                                    CronScheduleDraft.IntervalUnit.MINUTES to tr("Minutes"),
                                    CronScheduleDraft.IntervalUnit.HOURS to tr("Hours"),
                                    CronScheduleDraft.IntervalUnit.DAYS to tr("Days"),
                                ),
                                selected = schedule.intervalUnit,
                                enabled = !saving,
                                onSelect = { unit -> setSchedule { it.copy(intervalUnit = unit) } },
                            )
                        }
                        CronScheduleDraft.Mode.ONCE -> OutlinedTextField(
                            value = onceText,
                            onValueChange = { text ->
                                onceText = text
                                try {
                                    val at = LocalDateTime.parse(text.trim(), ONCE_FORMAT).atZone(schedule.zone).toInstant()
                                    setSchedule { it.copy(runAt = at) }
                                } catch (e: DateTimeParseException) {
                                    // Kept as typed until it reads as a date and time.
                                }
                            },
                            label = { Text(tr("Runs at")) },
                            placeholder = { Text("2026-12-31 09:00") },
                            singleLine = true,
                            enabled = !saving,
                            colors = editorFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        CronScheduleDraft.Mode.CUSTOM -> OutlinedTextField(
                            value = schedule.custom,
                            onValueChange = { v -> setSchedule { it.copy(custom = v) } },
                            placeholder = { Text(tr("0 9 * * 1 or every monday 9am"), fontFamily = FontFamily.Monospace) },
                            textStyle = androidx.compose.ui.text.TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 15.sp,
                                color = ConduitColors.TextPrimary,
                            ),
                            singleLine = true,
                            enabled = !saving,
                            colors = editorFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = preview,
                            color = if (schedule.scheduleString == null) ScheduledDestructive else ConduitColors.Scheduled,
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (schedule.mode == CronScheduleDraft.Mode.CUSTOM) {
                            SectionFootnote(tr("A cron expression, or a phrase Hermes reads, like every 2h or weekdays at 9am."))
                        }
                    }
                }
                ScheduledSection(tr("Delivery"), ConduitIcons.Paperplane, ConduitColors.Success) {
                    val choices = CronDeliveryTarget.choices(controller.targets, draft.deliver)
                    val current = choices.firstOrNull { it.id == draft.deliver }
                    DeliveryPicker(
                        choices = choices,
                        current = draft.deliver,
                        enabled = !saving,
                        open = deliveryOpen,
                        onOpenChange = { deliveryOpen = it },
                        onSelect = { draft = draft.copy(deliver = it) },
                    )
                    if (current != null && !current.homeTargetSet) {
                        SectionFootnote(tr("This platform has no home channel yet. Set one in Hermes, or the run is only saved."))
                    } else {
                        SectionFootnote(tr("Each run is also saved as its own conversation."))
                    }
                }
                CronAdvancedCard(
                    draft = draft,
                    enabled = !saving,
                    supportsAdvancedRun = supportsAdvancedRun,
                    installedSkills = installedSkills,
                    skillsFailed = skillsFailed,
                    onChange = { draft = it },
                    onLoadSkills = loadSkills,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        enabled = !saving,
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    ) { Text(tr("Cancel"), color = ConduitColors.TextPrimary) }
                    if (saving) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(
                                color = ConduitColors.TextSecondary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        TextButton(
                            enabled = canCreate,
                            onClick = {
                                saving = true
                                failure = null
                                scope.launch {
                                    try {
                                        if (edited == null) controller.create(draft) else controller.update(edited, draft)
                                        onDismiss()
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        failure = dashboardErrorMessage(e)
                                    } finally {
                                        saving = false
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = if (edited == null) tr("Create") else tr("Save"),
                                color = if (canCreate) ConduitColors.Accent else ConduitColors.TextSecondary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** iOS's segmented `Picker`: the choices in one track, the chosen one raised. */
@Composable
private fun <T> SegmentedChoice(
    options: List<Pair<T, String>>,
    selected: T,
    enabled: Boolean,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(ConduitColors.overlay(0.07f))
            .padding(2.dp),
    ) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (on) ConduitColors.SurfaceVariant else Color.Transparent)
                    .clickable(enabled = enabled) { onSelect(value) }
                    .heightIn(min = 32.dp)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tr(label),
                    color = if (on) ConduitColors.TextPrimary else ConduitColors.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** iOS `CronWeekdayPicker`: seven day toggles, the chosen ones in the accent. */
@Composable
private fun WeekdayCircles(days: Set<Int>, enabled: Boolean, onToggle: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        DAY_LABELS.forEachIndexed { index, label ->
            val on = index in days
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp)
                    .clip(CircleShape)
                    .background(if (on) ConduitColors.Accent else ConduitColors.overlay(0.07f))
                    .clickable(enabled = enabled) { onToggle(index) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label.take(1),
                    color = if (on) ConduitColors.Background else ConduitColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/** iOS `ConduitMenuPicker`: "Deliver to", the target's name, and a chevron. */
@Composable
private fun DeliveryPicker(
    choices: List<CronDeliveryTarget>,
    current: String,
    enabled: Boolean,
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    onSelect: (String) -> Unit,
) {
    val selected = choices.firstOrNull { it.id == current }
    val shape = RoundedCornerShape(14.dp)
    Box {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(ConduitColors.overlay(0.06f))
                .border(0.5.dp, ConduitColors.overlay(0.08f), shape)
                .clickable(enabled = enabled && choices.isNotEmpty()) { onOpenChange(true) }
                .padding(horizontal = 12.dp, vertical = 12.dp),
        ) {
            Text(tr("Deliver to"), color = ConduitColors.TextSecondary, fontSize = 15.sp)
            Spacer(Modifier.width(12.dp))
            Text(
                text = CronDeliveryTarget.title(current, selected?.name),
                color = ConduitColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.End,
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
        DropdownMenu(expanded = open, onDismissRequest = { onOpenChange(false) }) {
            choices.forEach { target ->
                DropdownMenuItem(
                    text = { Text(CronDeliveryTarget.title(target.id, target.name), color = ConduitColors.TextPrimary) },
                    onClick = {
                        onOpenChange(false)
                        onSelect(target.id)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun editorFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    disabledContainerColor = Color.Transparent,
    focusedTextColor = ConduitColors.TextPrimary,
    unfocusedTextColor = ConduitColors.TextPrimary,
    disabledTextColor = ConduitColors.TextSecondary,
    focusedIndicatorColor = ConduitColors.Accent,
    unfocusedIndicatorColor = ConduitColors.overlay(0.18f),
    disabledIndicatorColor = ConduitColors.overlay(0.10f),
    focusedPlaceholderColor = ConduitColors.TextSecondary,
    unfocusedPlaceholderColor = ConduitColors.TextSecondary,
    focusedLabelColor = ConduitColors.TextSecondary,
    unfocusedLabelColor = ConduitColors.TextSecondary,
    cursorColor = ConduitColors.Accent,
)
