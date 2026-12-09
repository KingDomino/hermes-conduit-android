package app.conduit.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController
import app.conduit.android.ConduitApp
import app.conduit.android.data.tr
import app.conduit.android.data.trf
import app.conduit.android.health.HealthAvailability
import app.conduit.android.health.HealthCategory
import app.conduit.android.health.HealthConnectSource
import app.conduit.android.health.HealthHistoryDepth
import app.conduit.android.location.SyncPause
import app.conduit.android.ui.theme.ConduitColors
import java.text.DateFormat
import java.util.Date

/** The words Settings > Health uses, from iOS `HealthCategory` and `HealthHistoryDepth`. */
internal object HealthSettingsText {
    fun title(c: HealthCategory) = when (c) {
        HealthCategory.ACTIVITY -> tr("Activity")
        HealthCategory.HEART -> tr("Heart")
        HealthCategory.SLEEP -> tr("Sleep")
        HealthCategory.WORKOUTS -> tr("Workouts")
        HealthCategory.BODY -> tr("Body measurements")
        HealthCategory.VITALS -> tr("Vitals")
        HealthCategory.FITNESS -> tr("Fitness")
        HealthCategory.MOBILITY -> tr("Mobility")
        HealthCategory.CYCLE -> tr("Cycle tracking")
        HealthCategory.SYMPTOMS -> tr("Symptoms")
        HealthCategory.HEARING -> tr("Hearing")
        HealthCategory.NUTRITION -> tr("Nutrition")
        HealthCategory.OTHER -> tr("Other data")
    }

    /** What Android can send for the group: shorter than iOS' list, which names what only HealthKit keeps. */
    fun detail(c: HealthCategory) = when (c) {
        HealthCategory.ACTIVITY -> tr("Steps, distance, active energy, flights climbed")
        HealthCategory.HEART -> tr("Heart rate, resting heart rate, heart rate variability")
        HealthCategory.SLEEP -> tr("Time asleep and in bed, sleep stages")
        HealthCategory.WORKOUTS -> tr("Each workout: type, time, duration, energy, distance, heart rate")
        HealthCategory.BODY -> tr("Weight, body fat, height, lean body mass")
        HealthCategory.VITALS -> tr("Blood oxygen, respiratory rate, blood pressure, body temperature")
        HealthCategory.FITNESS -> tr("Cardio fitness (VO2 max)")
        HealthCategory.CYCLE -> tr("Basal body temperature")
        HealthCategory.NUTRITION -> tr("What you log: energy, water, caffeine, protein, carbohydrates, fat")
        HealthCategory.OTHER -> tr("Blood glucose")
        else -> ""
    }

    /** The groups Health Connect has something for. */
    val shown: List<HealthCategory> = listOf(
        HealthCategory.ACTIVITY, HealthCategory.HEART, HealthCategory.SLEEP, HealthCategory.WORKOUTS, HealthCategory.BODY,
        HealthCategory.VITALS, HealthCategory.FITNESS, HealthCategory.CYCLE, HealthCategory.NUTRITION, HealthCategory.OTHER,
    )

    fun depth(d: HealthHistoryDepth) = when (d) {
        HealthHistoryDepth.DAYS_30 -> tr("30 days")
        HealthHistoryDepth.DAYS_90 -> tr("90 days")
        HealthHistoryDepth.YEAR -> tr("1 year")
        HealthHistoryDepth.ALL -> tr("All history")
    }

    fun pause(p: SyncPause): String = when (p) {
        SyncPause.SignInRequired -> tr("Paused: sign in to this dashboard again. Health data is sent again once you open Conduit.")
        SyncPause.PluginMissing -> tr("Update the Conduit plugin on your Hermes host to share health data.")
        is SyncPause.PluginOff -> trf("Paused: %s", p.remedy)
        is SyncPause.Refused -> trf("Paused: the host refused health data (%s).", p.detail)
    }

    fun consent(profile: String, host: String) =
        trf("Conduit sends the health data you chose to the %s profile on %s, sealed end to end. It never goes through Conduit's notification relay, and Conduit's developer can't see it.", profile, host)
}

/**
 * Settings > Health, after iOS `HealthSettingsViews`: share what Health Connect holds with
 * Hermes, by group, with a history depth. Written in a cloud sandbox without an Android SDK:
 * not compiled.
 */
@Composable
fun HealthSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as ConduitApp
    val controller = remember { app.healthController }
    val ui by controller.state.collectAsState()
    val prefs = ui.preferences

    LaunchedEffect(Unit) { controller.refreshEnvironment() }

    var draft by remember(prefs.categories) { mutableStateOf(prefs.categories) }
    var consent by remember { mutableStateOf(false) }
    var confirmOff by remember { mutableStateOf(false) }

    // Health Connect's own permission screen: what the groups need, in one ask.
    val permissions = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        controller.refreshEnvironment()
        if (granted.isNotEmpty()) {
            if (prefs.isOn) controller.setCategories(draft) else controller.turnOn(draft)
        }
    }
    fun askAndApply() = permissions.launch(HealthConnectSource.permissionsFor(draft))

    val destination = prefs.destination ?: ui.destination
    val profile = destination?.profile ?: "default"
    val host = destination?.host.orEmpty()

    InfoPage(tr("Health data for Hermes"), onBack) {
        if (ui.availability != HealthAvailability.AVAILABLE) {
            InfoSection(tr("Health Connect")) {
                Footnote(
                    if (ui.availability == HealthAvailability.NEEDS_INSTALL_OR_UPDATE) tr("Install or update Health Connect from Google Play to share health data.")
                    else tr("Health Connect isn't available on this phone."),
                )
            }
        }

        if (prefs.isOn) {
            InfoSection(tr("Sharing")) {
                Footnote(trf("Sharing with %s on %s", profile, host))
                ui.sync.lastSyncMillis?.let {
                    Footnote(trf("Last synced %s", DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))))
                }
                ui.pause?.let { Text(HealthSettingsText.pause(it), color = ConduitColors.Attention, fontSize = 13.sp, lineHeight = 17.sp) }
                ui.lastError?.let { Text(it, color = ConduitColors.Attention, fontSize = 13.sp, lineHeight = 17.sp) }
                ui.sync.backfillCursorMillis?.let { cursor ->
                    val target = ui.sync.historyStartMillis
                    if (target != null && cursor > target) {
                        Footnote(trf("Bringing in history: back to %s so far.", DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(cursor))))
                    }
                }
                ActionButton(if (ui.syncing) tr("Syncing…") else tr("Sync now"), ConduitColors.Accent, enabled = !ui.syncing) { controller.sync(force = true) }
            }
        }

        InfoSection(tr("What to share")) {
            HealthSettingsText.shown.forEach { category ->
                SharingSwitchRow(HealthSettingsText.title(category), category in draft, enabled = ui.availability == HealthAvailability.AVAILABLE) { on ->
                    draft = if (on) draft + category else draft - category
                    // Already sharing: a change applies at once (turning every group off stops sharing).
                    if (prefs.isOn) {
                        if (draft.isEmpty()) controller.setCategories(draft) else askAndApply()
                    }
                }
                Footnote(HealthSettingsText.detail(category))
            }
            Footnote(tr("Health Connect has no mobility, symptom or hearing data, and sends no detailed readings, so those groups from the iPhone app aren't here."))
        }

        InfoSection(tr("History")) {
            SharingChoiceRow(tr("History"), HealthSettingsText.depth(prefs.history), HealthHistoryDepth.entries.map { HealthSettingsText.depth(it) }) {
                controller.setHistory(HealthHistoryDepth.entries[it])
            }
            Footnote(tr("How far back Conduit sends. Older than 30 days needs Health Connect's history permission."))
        }

        if (prefs.isOn) {
            InfoSection(tr("Other profiles")) {
                SharingSwitchRow(tr("Other profiles"), prefs.otherProfiles) { controller.setOtherProfiles(it) }
                Footnote(trf("When this is on, other Hermes profiles on %s that are paired with this phone can read your health data.", host.ifBlank { tr("this host") }))
            }
        }

        if (!prefs.isOn) {
            InfoSection(tr("Sharing")) {
                ActionButton(
                    tr("Turn on sharing"), ConduitColors.Accent,
                    enabled = draft.isNotEmpty() && ui.availability == HealthAvailability.AVAILABLE && destination != null,
                ) { consent = true }
                if (ui.deletePending) {
                    Footnote(tr("Sharing is off. The host couldn't be reached, so Conduit deletes the data there the next time it connects."))
                } else {
                    Footnote(tr("Sharing is off."))
                }
            }
        } else {
            InfoSection(tr("Turn off")) {
                ActionButton(tr("Turn off sharing"), ConduitColors.Attention) { confirmOff = true }
            }
        }
    }

    if (consent) {
        AlertDialog(
            onDismissRequest = { consent = false },
            title = { Text(tr("Health data for Hermes")) },
            text = { Text(HealthSettingsText.consent(profile, host.ifBlank { tr("your Hermes host") })) },
            confirmButton = { TextButton(onClick = { consent = false; askAndApply() }) { Text(tr("Turn on")) } },
            dismissButton = { TextButton(onClick = { consent = false }) { Text(tr("Not now")) } },
        )
    }

    if (confirmOff) {
        AlertDialog(
            onDismissRequest = { confirmOff = false },
            title = { Text(tr("Turn off sharing")) },
            text = { Text(tr("Conduit stops sending health data. Delete what the host already has too?")) },
            confirmButton = {
                TextButton(onClick = { confirmOff = false; controller.turnOff(deleteFromHost = true) }) {
                    Text(tr("Turn off and delete"), color = ConduitColors.Attention)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmOff = false; controller.turnOff(deleteFromHost = false) }) { Text(tr("Turn off, keep it")) }
                    TextButton(onClick = { confirmOff = false }) { Text(tr("Cancel")) }
                }
            },
        )
    }
}
