package app.conduit.android.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.conduit.android.data.CronApi
import app.conduit.android.data.CronDeliveryTarget
import app.conduit.android.data.CronJob
import app.conduit.android.data.CronJobAction
import app.conduit.android.data.CronJobDraft
import app.conduit.android.data.CronRun
import app.conduit.android.data.CronScheduleDraft
import app.conduit.android.data.CronScheduleText
import app.conduit.android.net.DashboardHttpException
import app.conduit.android.ui.theme.ConduitColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

private val ScheduledDestructive = Color(0xFFFF453A)

/** The scheduled jobs' reads and writes, one write at a time (iOS `AppState+ScheduledJobs`). */
private class ScheduledController(private val api: CronApi?, private val profile: String) {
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
        val api = api ?: run { error = "Connect to Hermes to check."; loaded = true; return }
        loading = true
        try {
            jobs = api.jobs(profile)
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            error = "Could not load scheduled jobs: ${describe(e)}"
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
        } catch (e: IOException) {
            // One whole sentence per action, as iOS words them.
            val reason = describe(e)
            error = when (action) {
                CronJobAction.PAUSE -> "Could not pause scheduled job: $reason"
                CronJobAction.RESUME -> "Could not resume scheduled job: $reason"
                CronJobAction.TRIGGER -> "Could not run scheduled job: $reason"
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
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            error = "Could not delete scheduled job: ${describe(e)}"
            false
        } finally {
            actingId = null
        }
    }

    /** Throws Hermes' reason for the editor to show (a schedule it can't read, a missing prompt). */
    suspend fun create(draft: CronJobDraft) {
        val api = api ?: throw IOException("Connect to Hermes to check.")
        val body = draft.createBody() ?: return
        val created = api.create(body, profile)
        if (created != null) {
            jobs = (jobs.filterNot { it.id == created.id } + created).sortedBy { it.displayName.lowercase() }
        } else {
            load()
        }
    }

    suspend fun update(job: CronJob, draft: CronJobDraft) {
        val api = api ?: throw IOException("Connect to Hermes to check.")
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
        } catch (e: IOException) {
            emptyList()
        }
    }

    suspend fun loadRuns(job: CronJob) {
        val api = api ?: run { runsFailure = "Connect to Hermes to check."; return }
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
        } catch (e: IOException) {
            runsFailure = "Could not load scheduled-job runs: ${describe(e)}"
        }
    }

    private fun replace(updated: CronJob) {
        jobs = jobs.map { if (it.id == updated.id) updated else it }
    }

    private fun describe(e: IOException): String = when (e) {
        is DashboardHttpException -> e.userMessage
        else -> e.message ?: DashboardHttpException.NETWORK_MESSAGE
    }
}

/**
 * The Tasks tab's Scheduled page, copied from iOS `V2ScheduledList`
 * (`Conduit/Views/V2/V2TasksView.swift`) and `CronJobDetailSheet`: each job's
 * schedule, next run and an on/off switch; a job's details with Run now,
 * Pause or Resume, Edit, Delete and its run history; New job.
 *
 * Not ported yet: From a blueprint, pinning, per-job model/reasoning/skills/
 * script/monitor editing, the notify and "let the bot act" switches, and
 * the profile-zone label on a wall-clock schedule.
 */
@Composable
fun ScheduledJobsScreen(connection: ConduitConnection) {
    val api = remember(connection) { connection.cronApi() }
    val profile = remember(connection) { connection.savedCredentials()?.profile ?: "default" }
    val controller = remember(api, profile) { ScheduledController(api, profile) }
    val scope = rememberCoroutineScope()
    var openJob by remember { mutableStateOf<CronJob?>(null) }
    var deleteTarget by remember { mutableStateOf<CronJob?>(null) }
    var editor by remember { mutableStateOf<EditorTarget?>(null) }

    LaunchedEffect(controller) { controller.load() }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.weight(1f))
            TextButton(enabled = api != null, onClick = { editor = EditorTarget.Create }) { Text("New job") }
        }
        controller.error?.let {
            Text(
                it,
                color = ScheduledDestructive,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        when {
            !controller.loaded && controller.loading ->
                Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            controller.jobs.isEmpty() -> EmptyState(
                "No scheduled jobs yet. Create one with New job.",
            )
            else -> LazyColumn(
                modifier = Modifier.navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(9.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            ) {
                items(controller.jobs, key = { it.id }) { job ->
                    JobRow(
                        job = job,
                        busy = controller.actingId != null,
                        onOpen = { openJob = job },
                        onToggle = { on ->
                            scope.launch { controller.perform(if (on) CronJobAction.RESUME else CronJobAction.PAUSE, job) }
                        },
                    )
                }
                item {
                    Text(
                        "Each run is saved as its own conversation. Chats lists them under the Scheduled filter. Ask Hermes to add or change a schedule.",
                        color = ConduitColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                    )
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
            title = { Text("Delete scheduled job?") },
            text = { Text("This removes ${job.displayName} from Hermes, so it won't run again. Chats from its past runs are kept.") },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    scope.launch { if (controller.delete(job)) openJob = null }
                }) { Text("Delete", color = ScheduledDestructive) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
        )
    }
    editor?.let { target ->
        JobEditorDialog(
            controller = controller,
            target = target,
            onDismiss = { editor = null },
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
    val date = CronScheduleText.parseDate(raw) ?: return "Next run $raw"
    return "Next run ${CronScheduleText.runTimeText(date)}"
}

@Composable
private fun JobRow(job: CronJob, busy: Boolean, onOpen: () -> Unit, onToggle: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ConduitColors.Surface, RoundedCornerShape(14.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(job.displayName, color = ConduitColors.TextPrimary, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                CronScheduleText.describe(job) ?: "No schedule",
                color = ConduitColors.TextSecondary,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                nextRunLine(job),
                color = if (job.isActive) ConduitColors.Accent else ConduitColors.TextTertiary,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!job.isFinished) {
            Switch(checked = job.enabled, enabled = !busy, onCheckedChange = onToggle)
        }
    }
}

@Composable
private fun MetricRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = ConduitColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.padding(4.dp))
        Text(value, color = ConduitColors.TextPrimary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f, fill = false))
    }
}

@Composable
private fun ScheduledSectionLabel(text: String) {
    Text(text, color = ConduitColors.TextSecondary, style = MaterialTheme.typography.labelMedium)
}

private fun runTime(raw: String?): String {
    if (raw.isNullOrEmpty()) return "—"
    val date = CronScheduleText.parseDate(raw) ?: return raw
    return CronScheduleText.absoluteDateText(date)
}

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
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Scheduled job", color = ConduitColors.TextSecondary, style = MaterialTheme.typography.labelMedium)
            Text(job.displayName, color = ConduitColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            MetricRow("Status", job.statusLabel)
            MetricRow("Schedule", CronScheduleText.describe(job) ?: "—")
            MetricRow("Next run", if (job.isFinished) "—" else runTime(job.nextRunAt))
            MetricRow("Last run", runTime(job.lastRunAt))
            MetricRow("Delivery", job.deliver ?: "Local")
            job.lastError?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = ScheduledDestructive, style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!job.isFinished) {
                    TextButton(
                        enabled = !acting,
                        onClick = {
                            scope.launch { controller.perform(if (job.enabled) CronJobAction.PAUSE else CronJobAction.RESUME, job) }
                        },
                    ) { Text(if (job.enabled) "Pause" else "Resume") }
                    TextButton(
                        enabled = !acting,
                        onClick = {
                            scope.launch {
                                if (controller.perform(CronJobAction.TRIGGER, job)) controller.loadRuns(job)
                            }
                        },
                    ) { Text(if (controller.actingId == job.id) "Working…" else "Run now") }
                }
                TextButton(onClick = onEdit) { Text("Edit job") }
            }
            TextButton(enabled = !acting, onClick = onDelete) { Text("Delete job", color = ScheduledDestructive) }
            job.prompt?.takeIf { it.isNotBlank() }?.let {
                ScheduledSectionLabel("Prompt")
                Text(it, color = ConduitColors.TextPrimary, style = MaterialTheme.typography.bodyMedium)
            }
            ScheduledSectionLabel("Run history")
            when {
                controller.runsFailure != null && !controller.runsLoaded ->
                    Text(controller.runsFailure.orEmpty(), color = ConduitColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                !controller.runsLoaded -> CircularProgressIndicator()
                controller.runs.isEmpty() ->
                    Text("This job has not run yet.", color = ConduitColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                else -> controller.runs.forEach { run ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(run.displayName, color = ConduitColors.TextPrimary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(run.model ?: "Hermes", color = ConduitColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
                        }
                        Text(run.timeLabel(), color = ConduitColors.TextTertiary, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

private val DAY_LABELS = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
private val ONCE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/** New and Edit for a scheduled job (iOS `CronJobEditorSheet`, name, prompt, schedule and delivery). */
@Composable
private fun JobEditorDialog(controller: ScheduledController, target: EditorTarget, onDismiss: () -> Unit) {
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
    LaunchedEffect(controller) { controller.loadTargets() }

    fun setSchedule(change: (CronScheduleDraft) -> CronScheduleDraft) {
        draft = draft.copy(schedule = change(draft.schedule))
    }

    val schedule = draft.schedule
    val preview = schedule.scheduleString?.let {
        schedule.previewSchedule?.let { p -> CronScheduleText.describe(p) } ?: it
    } ?: if (schedule.mode == CronScheduleDraft.Mode.TIME) "Pick at least one day." else "Not a schedule yet."

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(if (edited == null) "New scheduled job" else "Edit scheduled job") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = { draft = draft.copy(name = it) },
                    label = { Text("Name") },
                    placeholder = { Text("Name, like Morning brief") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = draft.prompt,
                    onValueChange = { draft = draft.copy(prompt = it) },
                    label = { Text("Prompt") },
                    placeholder = { Text("What Hermes should do each time") },
                    modifier = Modifier.fillMaxWidth(),
                )
                ScheduledSectionLabel("Schedule")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        CronScheduleDraft.Mode.TIME to "At a time",
                        CronScheduleDraft.Mode.INTERVAL to "Every…",
                        CronScheduleDraft.Mode.ONCE to "Once",
                        CronScheduleDraft.Mode.CUSTOM to "Custom",
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = schedule.mode == mode,
                            onClick = { setSchedule { it.copy(mode = mode) } },
                            label = { Text(label) },
                        )
                    }
                }
                when (schedule.mode) {
                    CronScheduleDraft.Mode.TIME -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = hourText,
                                onValueChange = { v ->
                                    hourText = v.filter(Char::isDigit).take(2)
                                    hourText.toIntOrNull()?.takeIf { it in 0..23 }?.let { h -> setSchedule { it.copy(hour = h) } }
                                },
                                label = { Text("Hour") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = minuteText,
                                onValueChange = { v ->
                                    minuteText = v.filter(Char::isDigit).take(2)
                                    minuteText.toIntOrNull()?.takeIf { it in 0..59 }?.let { m -> setSchedule { it.copy(minute = m) } }
                                },
                                label = { Text("Minute") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { setSchedule { it.copy(days = CronScheduleDraft.EVERY_DAY) } }) { Text("Every day") }
                            TextButton(onClick = { setSchedule { it.copy(days = CronScheduleDraft.WEEKDAYS) } }) { Text("Weekdays") }
                            TextButton(onClick = { setSchedule { it.copy(days = CronScheduleDraft.WEEKENDS) } }) { Text("Weekends") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            DAY_LABELS.forEachIndexed { index, label ->
                                FilterChip(
                                    selected = index in schedule.days,
                                    onClick = {
                                        setSchedule { it.copy(days = if (index in it.days) it.days - index else it.days + index) }
                                    },
                                    label = { Text(label.take(1)) },
                                )
                            }
                        }
                    }
                    CronScheduleDraft.Mode.INTERVAL -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = schedule.intervalValue.toString(),
                                onValueChange = { v ->
                                    CronScheduleDraft.typedInterval(v)?.let { n -> setSchedule { it.copy(intervalValue = n) } }
                                },
                                label = { Text("Every…") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                CronScheduleDraft.IntervalUnit.MINUTES to "Minutes",
                                CronScheduleDraft.IntervalUnit.HOURS to "Hours",
                                CronScheduleDraft.IntervalUnit.DAYS to "Days",
                            ).forEach { (unit, label) ->
                                FilterChip(
                                    selected = schedule.intervalUnit == unit,
                                    onClick = { setSchedule { it.copy(intervalUnit = unit) } },
                                    label = { Text(label) },
                                )
                            }
                        }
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
                        label = { Text("Runs at") },
                        placeholder = { Text("2026-12-31 09:00") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    CronScheduleDraft.Mode.CUSTOM -> {
                        OutlinedTextField(
                            value = schedule.custom,
                            onValueChange = { v -> setSchedule { it.copy(custom = v) } },
                            placeholder = { Text("0 9 * * 1 or every monday 9am") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "A cron expression, or a phrase Hermes reads, like every 2h or weekdays at 9am.",
                            color = ConduitColors.TextSecondary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Text(preview, color = ConduitColors.TextPrimary, style = MaterialTheme.typography.bodyMedium)
                ScheduledSectionLabel("Delivery")
                val choices = CronDeliveryTarget.choices(controller.targets, draft.deliver)
                val current = choices.firstOrNull { it.id == draft.deliver }
                Box {
                    TextButton(onClick = { deliveryOpen = true }) {
                        Text("Deliver to: ${CronDeliveryTarget.title(draft.deliver, current?.name)}")
                    }
                    DropdownMenu(expanded = deliveryOpen, onDismissRequest = { deliveryOpen = false }) {
                        choices.forEach { t ->
                            DropdownMenuItem(
                                text = { Text(CronDeliveryTarget.title(t.id, t.name)) },
                                onClick = { draft = draft.copy(deliver = t.id); deliveryOpen = false },
                            )
                        }
                    }
                }
                if (current != null && !current.homeTargetSet) {
                    Text(
                        "This platform has no home channel yet. Set one in Hermes, or the run is only saved.",
                        color = ConduitColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    Text(
                        "Each run is also saved as its own conversation.",
                        color = ConduitColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                failure?.let { Text(it, color = ScheduledDestructive, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = draft.canSave && !saving,
                onClick = {
                    saving = true
                    failure = null
                    scope.launch {
                        try {
                            if (edited == null) controller.create(draft) else controller.update(edited, draft)
                            onDismiss()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: IOException) {
                            failure = (e as? DashboardHttpException)?.userMessage ?: e.message
                        } finally {
                            saving = false
                        }
                    }
                },
            ) { Text(if (edited == null) "Create" else "Save") }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text("Cancel") } },
    )
}
