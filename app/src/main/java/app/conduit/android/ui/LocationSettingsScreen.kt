package app.conduit.android.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.sp
import app.conduit.android.ConduitApp
import app.conduit.android.data.tr
import app.conduit.android.data.trf
import app.conduit.android.location.LocationFixProvider
import app.conduit.android.location.LocationPlaceKind
import app.conduit.android.location.LocationPrecision
import app.conduit.android.location.LocationSavedPlace
import app.conduit.android.location.LocationSharingSettings
import app.conduit.android.location.SyncPause
import app.conduit.android.ui.theme.ConduitColors
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** The words Settings > Location uses, after iOS `LocationSettingsText`. */
internal object LocationSettingsText {
    fun precisionTitle(p: LocationPrecision) = when (p) {
        LocationPrecision.PLACES -> tr("Places only")
        LocationPrecision.AREA -> tr("Area")
        LocationPrecision.PRECISE -> tr("Precise")
    }

    fun precisionDetail(p: LocationPrecision) = when (p) {
        LocationPrecision.PLACES -> tr("Hermes hears only which of your saved places you're at, and your phone's time zone.")
        LocationPrecision.AREA -> tr("Your neighbourhood and city, a position to about 1 km, and distances to your saved places.")
        LocationPrecision.PRECISE -> tr("Your position as your phone measures it, and distances to your saved places.")
    }

    fun kindTitle(k: LocationPlaceKind) = when (k) {
        LocationPlaceKind.HOME -> tr("Home")
        LocationPlaceKind.WORK -> tr("Work")
        LocationPlaceKind.GYM -> tr("Gym")
        LocationPlaceKind.SCHOOL -> tr("School")
        LocationPlaceKind.OTHER -> tr("Other")
    }

    fun retention(days: Int) = when (days) {
        0 -> tr("Latest only")
        1 -> tr("24 hours")
        7 -> tr("7 days")
        30 -> tr("30 days")
        else -> tr("1 year")
    }

    fun pause(p: SyncPause): String = when (p) {
        SyncPause.SignInRequired -> tr("Paused: sign in to this dashboard again. Location is sent again once you open Conduit.")
        SyncPause.PluginMissing -> tr("Paused: update the Conduit plugin on this host to share your location.")
        is SyncPause.PluginOff -> trf("Paused: %s", p.remedy)
        is SyncPause.Refused -> trf("Paused: the host refused location data (%s).", p.detail)
    }

    fun consent(profile: String, host: String) =
        trf("Conduit sends your location, at the detail you choose, to the %s profile on %s, sealed end to end. It never goes through Conduit's notification relay, and Conduit's developer can't see it.", profile, host)
}

/**
 * Settings > Location, after iOS `LocationSettingsViews`: share your position with
 * Hermes while you talk to it, or when Conduit opens, at the detail you choose, with
 * saved places, a pause, the host's history length, the log of when Hermes read it, and
 * the place rules Hermes made. Written in a cloud sandbox without an Android SDK: not compiled.
 */
@Composable
fun LocationSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as ConduitApp
    val controller = remember { app.locationController }
    val ui by controller.state.collectAsState()
    val scope = rememberCoroutineScope()
    val config = ui.config
    val settings = config.settings

    LaunchedEffect(Unit) {
        controller.refreshEnvironment()
        controller.refreshHost()
    }

    // Coming back from this app's Settings page (the all-the-time permission lives there): permissions may have changed.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) controller.refreshEnvironment()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var consentFor by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<LocationSavedPlace?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    // Turning a layer on shows the consent first, then asks for the phone's permission.
    var wantedLayer by remember { mutableStateOf<String?>(null) }
    fun enable(layer: String) {
        if (layer == "talking") controller.setLayer(talking = true)
        if (layer == "background") controller.setLayer(background = true)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        controller.refreshEnvironment()
        val layer = wantedLayer
        wantedLayer = null
        if (layer != null && result.values.any { it }) enable(layer)
    }
    fun requestLayer(layer: String) {
        wantedLayer = layer
        consentFor = layer
    }

    // "All the time" location: Android 10 shows a dialog for it; from Android 11 the
    // system won't, so the row below sends the person to this app's Settings page.
    val backgroundPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        controller.refreshEnvironment()
    }
    fun openAppSettings() {
        context.startActivity(
            android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(android.net.Uri.fromParts("package", context.packageName, null))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    val destination = config.binding ?: ui.destination
    val profile = destination?.profile ?: "default"
    val host = destination?.host.orEmpty()

    InfoPage(tr("Location for Hermes"), onBack) {
        InfoSection(tr("Sharing")) {
            config.binding?.let {
                Footnote(trf("Sharing with %s on %s", it.profile, it.host))
            }
            if (ui.boundElsewhere) {
                Text(
                    tr("Sharing is bound to another dashboard or profile than the one you're signed in to, so nothing is sent from here. Open that one, or delete the location data below to start over."),
                    color = ConduitColors.Attention, fontSize = 13.sp, lineHeight = 17.sp,
                )
            }
            ui.sync.pause?.let { Text(LocationSettingsText.pause(it), color = ConduitColors.Attention, fontSize = 13.sp, lineHeight = 17.sp) }
            ui.lastError?.let { Text(it, color = ConduitColors.Attention, fontSize = 13.sp, lineHeight = 17.sp) }
            ui.sync.lastSentMillis?.let {
                Footnote(trf("Last sent %s", DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))))
            }
            if (ui.access == LocationFixProvider.Access.NONE && settings.isOn) {
                Text(tr("Location is off for Conduit on this phone."), color = ConduitColors.Attention, fontSize = 13.sp)
                ActionButton(tr("Open Settings"), ConduitColors.Accent) {
                    context.startActivity(
                        android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                            .setData(android.net.Uri.fromParts("package", context.packageName, null))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
            if (settings.isPaused(System.currentTimeMillis())) {
                Footnote(
                    if (settings.pausedUntilMillis == LocationSharingSettings.FOREVER) tr("Paused until you turn it back on.")
                    else trf("Paused until %s.", DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(settings.pausedUntilMillis ?: 0))),
                )
                ActionButton(tr("Resume"), ConduitColors.Accent) { controller.pause(null) }
            }
        }

        InfoSection(tr("While I'm talking to Hermes")) {
            SharingSwitchRow(tr("While I'm talking to Hermes"), settings.talking) { on ->
                if (on) requestLayer("talking") else controller.setLayer(talking = false)
            }
            if (settings.talking) {
                PrecisionPicker(settings.talkingPrecision) { controller.setPrecision(talking = it) }
            }
            Footnote(tr("A position when you send a message or start a call."))
        }

        InfoSection(tr("In the background")) {
            SharingSwitchRow(tr("In the background"), settings.background) { on ->
                if (on) requestLayer("background") else controller.setLayer(background = false)
            }
            if (settings.background) {
                PrecisionPicker(settings.backgroundPrecision) { controller.setPrecision(background = it) }
            }
            if (settings.background && settings.backgroundPrecision == LocationPrecision.PRECISE && !ui.backgroundGranted) {
                Text(
                    tr("Walking past notices shops near you only when Android lets Conduit use your location all the time. On the next screen, choose “Allow all the time” for location."),
                    color = ConduitColors.Attention, fontSize = 13.sp, lineHeight = 17.sp,
                )
                ActionButton(tr("Allow location all the time"), ConduitColors.Accent) {
                    if (Build.VERSION.SDK_INT >= 30) {
                        openAppSettings()
                    } else {
                        backgroundPermission.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    }
                }
            }
            Footnote(tr("On Android this sends a position when you open Conduit. It doesn't follow you in the background or notice saved places yet; with location allowed all the time, Walking past can notice shops near you."))
        }

        InfoSection(tr("Saved places")) {
            config.places.forEach { place ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { editing = place },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(if (place.isPrivate) tr("Private place") else place.name, color = ConduitColors.TextPrimary, fontSize = 16.sp)
                        Text(LocationSettingsText.kindTitle(place.kind), color = ConduitColors.TextSecondary, fontSize = 13.sp)
                    }
                }
            }
            if (config.places.size < LocationSavedPlace.MAX_COUNT) {
                ActionButton(tr("Add a place"), ConduitColors.Accent) {
                    editing = LocationSavedPlace(name = "", kind = LocationPlaceKind.HOME, latitude = Double.NaN, longitude = Double.NaN)
                }
            }
            Footnote(tr("Hermes learns the names and which one you're at. Where a place is never leaves this phone. A private place is only ever heard as \"a private place\"."))
        }

        InfoSection(tr("Pause")) {
            val hour = 60 * 60 * 1000L
            ActionButton(tr("Pause for an hour"), ConduitColors.Accent) { controller.pause(System.currentTimeMillis() + hour) }
            ActionButton(tr("Pause until tomorrow"), ConduitColors.Accent) { controller.pause(System.currentTimeMillis() + 24 * hour) }
            ActionButton(tr("Pause until I turn it back on"), ConduitColors.Accent) { controller.pause(LocationSharingSettings.FOREVER) }
        }

        InfoSection(tr("History on the host")) {
            SharingChoiceRow(tr("History on the host"), LocationSettingsText.retention(settings.retentionDays), LocationSharingSettings.RETENTION_CHOICES.map { LocationSettingsText.retention(it) }) {
                controller.setRetention(LocationSharingSettings.RETENTION_CHOICES[it])
            }
        }

        InfoSection(tr("Other profiles")) {
            SharingSwitchRow(tr("Other profiles"), settings.otherProfiles) { controller.setOtherProfiles(it) }
            Footnote(trf("When this is on, other Hermes profiles on %s that are paired with this phone can read your location and ask for a fresh one. Place rules stay with %s.", host.ifBlank { tr("this host") }, profile))
        }

        InfoSection(tr("When Hermes read your location")) {
            ui.hostStatus?.let { Footnote(trf("Reads in the last 24 hours: %s", it.readsToday)) }
            if (ui.hostFailed) Footnote(tr("Couldn't reach the host."))
            ui.reads.take(10).forEach { read ->
                Column {
                    Text(read.action.ifBlank { tr("Checked where you are") }, color = ConduitColors.TextPrimary, fontSize = 15.sp)
                    Text(listOfNotNull(read.sessionTitle, read.platform, read.at).joinToString(" · "), color = ConduitColors.TextSecondary, fontSize = 12.sp)
                }
            }
        }

        if (ui.rules.isNotEmpty()) {
            InfoSection(tr("Place rules")) {
                ui.rules.forEach { rule ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(rule.what, color = ConduitColors.TextPrimary, fontSize = 15.sp)
                        val where = if (rule.isAnySavedPlace) tr("Any saved place") else rule.placeName ?: tr("A saved place")
                        val event = when (rule.event) { "arrive" -> tr("arrive"); "leave" -> tr("leave"); else -> tr("arrive or leave") }
                        Footnote(listOfNotNull(where, event, rule.days, rule.hours).joinToString(" · ") + if (rule.calls) " · " + tr("Calls you") else "")
                        TextButton(onClick = { controller.deleteRule(rule.id) }) { Text(tr("Delete rule"), color = ConduitColors.Attention) }
                    }
                }
            }
        }

        InfoSection(tr("Delete location data")) {
            ActionButton(trf("Delete location data on %s", host.ifBlank { tr("the host") }), ConduitColors.Attention, enabled = config.binding != null && !ui.busy) {
                confirmDelete = true
            }
            Footnote(tr("Deletes what the host kept from this phone and turns sharing off."))
        }
    }

    consentFor?.let {
        AlertDialog(
            onDismissRequest = { consentFor = null; wantedLayer = null },
            title = { Text(tr("Location for Hermes")) },
            text = { Text(LocationSettingsText.consent(profile, host.ifBlank { tr("your Hermes host") })) },
            confirmButton = {
                TextButton(onClick = {
                    consentFor = null
                    val l = wantedLayer
                    if (l != null) {
                        if (ui.access == LocationFixProvider.Access.NONE) {
                            permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                        } else {
                            wantedLayer = null
                            enable(l)
                        }
                    }
                }) { Text(tr("Turn on")) }
            },
            dismissButton = { TextButton(onClick = { consentFor = null; wantedLayer = null }) { Text(tr("Not now")) } },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(trf("Delete location data on %s", host.ifBlank { tr("the host") })) },
            text = { Text(tr("This phone's location history on the host is deleted and sharing turns off.")) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; controller.deleteFromHost(everything = false) }) {
                    Text(tr("Delete"), color = ConduitColors.Attention)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(tr("Cancel")) } },
        )
    }

    editing?.let { place ->
        PlaceEditor(
            initial = place,
            canLocate = ui.access != LocationFixProvider.Access.NONE,
            onLocate = { controller.currentPosition() },
            onSave = { controller.savePlace(it); editing = null },
            onDelete = { controller.removePlace(it); editing = null },
            onCancel = { editing = null },
            isNew = config.places.none { it.id == place.id },
        )
    }
}

@Composable
private fun PrecisionPicker(current: LocationPrecision, onPick: (LocationPrecision) -> Unit) {
    SharingChoiceRow(tr("Precision"), LocationSettingsText.precisionTitle(current), LocationPrecision.entries.map { LocationSettingsText.precisionTitle(it) }) {
        onPick(LocationPrecision.entries[it])
    }
    Footnote(LocationSettingsText.precisionDetail(current))
}

@Composable
private fun PlaceEditor(
    initial: LocationSavedPlace,
    isNew: Boolean,
    canLocate: Boolean,
    onLocate: suspend () -> app.conduit.android.location.LocationRawFix?,
    onSave: (LocationSavedPlace) -> Unit,
    onDelete: (String) -> Unit,
    onCancel: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial.name) }
    var kind by remember { mutableStateOf(initial.kind) }
    var private by remember { mutableStateOf(initial.isPrivate) }
    var radius by remember { mutableStateOf(initial.radius) }
    var lat by remember { mutableStateOf(initial.latitude) }
    var lon by remember { mutableStateOf(initial.longitude) }
    var finding by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val located = !lat.isNaN() && !lon.isNaN()
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(if (isNew) tr("Add a place") else tr("Edit place")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it.take(LocationSavedPlace.MAX_NAME_LENGTH) }, label = { Text(tr("Name")) }, singleLine = true)
                SharingChoiceRow(tr("Kind"), LocationSettingsText.kindTitle(kind), LocationPlaceKind.entries.map { LocationSettingsText.kindTitle(it) }) { kind = LocationPlaceKind.entries[it] }
                SharingSwitchRow(tr("Private place"), private) { private = it }
                Text(trf("Radius: %s m", radius.toInt()), color = ConduitColors.TextSecondary, fontSize = 14.sp)
                Row {
                    TextButton(onClick = { radius = (radius - 50).coerceAtLeast(LocationSavedPlace.MIN_RADIUS) }) { Text("−") }
                    TextButton(onClick = { radius = (radius + 50).coerceAtMost(LocationSavedPlace.MAX_RADIUS) }) { Text("+") }
                }
                Text(tr("Where"), color = ConduitColors.TextSecondary, fontSize = 14.sp)
                TextButton(enabled = canLocate && !finding, onClick = {
                    finding = true; failed = false
                    scope.launch {
                        val fix = onLocate()
                        finding = false
                        if (fix == null) failed = true else { lat = fix.latitude; lon = fix.longitude }
                    }
                }) { Text(if (finding) tr("Finding you…") else tr("Use my current location")) }
                if (located) Text("%.4f, %.4f".format(lat, lon), color = ConduitColors.TextSecondary, fontSize = 13.sp)
                if (failed) Text(tr("Couldn't find your position."), color = ConduitColors.Attention, fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = located && name.isNotBlank(), onClick = {
                onSave(initial.copy(name = name.trim(), kind = kind, isPrivate = private, radius = radius, latitude = lat, longitude = lon))
            }) { Text(tr("Save")) }
        },
        dismissButton = {
            Row {
                if (!isNew) TextButton(onClick = { onDelete(initial.id) }) { Text(tr("Delete"), color = ConduitColors.Attention) }
                TextButton(onClick = onCancel) { Text(tr("Cancel")) }
            }
        },
    )
}

@Composable
internal fun SharingSwitchRow(title: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = ConduitColors.TextPrimary, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled, colors = accentSwitchColors())
    }
}

/** A row that opens a menu of [choices] and reports the index picked. */
@Composable
internal fun SharingChoiceRow(title: String, value: String, choices: List<String>, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { open = true }, verticalAlignment = Alignment.CenterVertically) {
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
