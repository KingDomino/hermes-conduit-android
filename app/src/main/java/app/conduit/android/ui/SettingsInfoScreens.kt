package app.conduit.android.ui

import app.conduit.android.data.tr
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import app.conduit.android.data.SavedDashboardEntry
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.conduit.android.net.SocketState
import app.conduit.android.ui.theme.ConduitColors

/*
 * Settings pages that need no Hermes call: Help & privacy
 * (iOS `AboutSettingsDetail`, AuxiliaryViews.swift:5243), Connection
 * (iOS `GatewaySettingsDetail`, :3842) and Saved Dashboards
 * (iOS `SavedDashboardsSettingsDetail`, SavedDashboardsView.swift:16).
 * iOS strings are copied; the Android build keeps one dashboard, so Saved
 * Dashboards lists that one.
 */

// The Android app's own policy and support pages (docs/PRIVACY.md in the repo). If the
// policy moves to GitHub Pages or another site, change the URL here and in Play Console.
private const val PRIVACY_URL = "https://github.com/twbluenaxela/conduit-android/blob/master/docs/PRIVACY.md"
private const val SUPPORT_URL = "https://github.com/twbluenaxela/conduit-android/issues"
private const val GITHUB_URL = "https://github.com/twbluenaxela/conduit-android"
private const val IOS_GITHUB_URL = "https://github.com/kaishi00/hermes-conduit"
private const val NOTICE_URL = "https://github.com/twbluenaxela/conduit-android/blob/master/NOTICE.md"

/** A settings page's frame: back arrow and title over a scrolling column of cards. */
@Composable
internal fun InfoPage(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack)
    Column(
        modifier = Modifier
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
                text = tr(title),
                color = ConduitColors.TextPrimary,
                fontSize = 24.sp,
                lineHeight = 29.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        content()
    }
}

/** A titled card, as `ConduitSettingsSection`: the name over a quiet rounded card. */
@Composable
internal fun InfoSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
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

@Composable
internal fun Footnote(text: String) {
    Text(text, color = ConduitColors.TextSecondary, fontSize = 13.sp, lineHeight = 17.sp)
}

/** `SettingsMetricRow`: a label with its value on the right. */
@Composable
internal fun MetricRow(label: String, value: String, valueColor: Color = ConduitColors.TextPrimary, dot: Color? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr(label), color = ConduitColors.TextSecondary, fontSize = 15.sp, modifier = Modifier.width(110.dp))
        Spacer(Modifier.weight(1f))
        if (dot != null) {
            Box(Modifier.size(8.dp).background(dot, CircleShape))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            value,
            color = valueColor,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(2f, fill = false),
        )
    }
}

@Composable
private fun LinkRow(title: String, url: String) {
    val uriHandler = LocalUriHandler.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable { runCatching { uriHandler.openUri(url) } },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(tr(title), color = ConduitColors.Accent, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Text("↗", color = ConduitColors.TextSecondary, fontSize = 14.sp)
    }
}

@Composable
internal fun ActionButton(label: String, tint: Color, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .background(tint.copy(alpha = if (enabled) 0.16f else 0.06f), RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            tr(label),
            color = if (enabled) tint else ConduitColors.TextSecondary,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private fun appVersion(context: android.content.Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName
}.getOrNull().orEmpty().ifBlank { "—" }

/** Settings > Help & privacy (iOS `AboutSettingsDetail`). */
@Composable
fun HelpPrivacyScreen(
    profileName: String,
    onDeleteSavedChats: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var confirming by remember { mutableStateOf(false) }
    var deleted by remember { mutableStateOf(false) }
    InfoPage(tr("Help & privacy"), onBack) {
        InfoSection("Hermes Conduit") {
            Footnote(tr("A touch-first native client for your Hermes gateway."))
            MetricRow(tr("Active profile"), profileName)
            MetricRow(tr("Version"), appVersion(context))
        }
        InfoSection(tr("Data handling")) {
            Footnote(tr("Conduit connects to the dashboard and gateway you configure. Conversations and attachments are handled by that Hermes installation."))
            Footnote(tr("Conduit keeps your Chats lists, recent conversations and what each screen last showed on this device, so it opens straight to them while it connects. Each dashboard keeps its own until you sign out of it or remove it."))
            ActionButton(
                label = if (deleted) tr("Saved Chats Deleted") else tr("Delete Saved Chats"),
                tint = ConduitColors.Attention,
                enabled = !deleted,
            ) { confirming = true }
        }
        InfoSection(tr("Links")) {
            LinkRow(tr("Privacy policy"), PRIVACY_URL)
            LinkRow(tr("Support"), SUPPORT_URL)
            LinkRow("GitHub", GITHUB_URL)
        }
        InfoSection(tr("Open source")) {
            Footnote(tr("Conduit for Android is based on Hermes Conduit for iOS by kaishi00, © 2026 kaishi00, used under the MIT License. The permission notice must stay with copies of it, and it is printed in full in the notice page linked below."))
            Footnote(tr("The line icons follow the Lucide set (ISC License). Conduit also uses open-source libraries, including Jetpack Compose, OkHttp, Coil, Tink and Firebase Cloud Messaging, under the Apache License 2.0."))
            LinkRow(tr("License notices"), NOTICE_URL)
            LinkRow(tr("Hermes Conduit for iOS"), IOS_GITHUB_URL)
        }
        InfoSection(tr("Disclaimer")) {
            Footnote(tr("Hermes Conduit is an independent client and is not affiliated with or endorsed by Nous Research. © 2026 Milim."))
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(tr("Delete the chats saved on this device?")) },
            text = {
                Text(
                    tr("This deletes the saved Chats lists, conversation copies, pictures, command notes and what each screen last showed, for every dashboard. Nothing changes on Hermes, and Conduit saves them again as you use it, except the command notes, which Hermes doesn't keep."),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    onDeleteSavedChats()
                    deleted = true
                }) { Text(tr("Delete Saved Chats"), color = ConduitColors.Attention) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(tr("Cancel")) } },
        )
    }
}

private fun statusOf(state: SocketState): Pair<String, Color> = when (state) {
    SocketState.Open -> tr("Connected") to ConduitColors.Success
    SocketState.Connecting -> tr("Connecting…") to ConduitColors.Attention
    SocketState.Closed -> tr("Disconnected") to Color(0xFFFF453A)
}

/**
 * Settings > Connection (iOS `GatewaySettingsDetail`, the parts that need no
 * Hermes call): the server and live status, Reconnect, and signing out of
 * this dashboard. Restart Gateway, diagnostics, Cloudflare Access and extra
 * headers are not built yet.
 */
@Composable
fun ConnectionSettingsScreen(
    server: String,
    socketState: SocketState,
    onReconnect: () -> Unit,
    onSignOut: () -> Unit,
    onBack: () -> Unit,
    /** Null when the phone has no screen lock or biometric to guard with. */
    useBiometrics: Boolean? = null,
    onUseBiometrics: (Boolean) -> Unit = {},
) {
    val (statusText, statusColor) = statusOf(socketState)
    InfoPage(tr("Connection"), onBack) {
        if (useBiometrics != null) {
            InfoSection(tr("Sign-in")) {
                BiometricRow(useBiometrics, onUseBiometrics)
            }
        }
        InfoSection(tr("Connection")) {
            MetricRow(tr("Server"), server.ifBlank { "—" })
            MetricRow(tr("Status"), statusText, valueColor = statusColor, dot = statusColor)
            ActionButton(
                label = if (socketState == SocketState.Connecting) tr("Reconnecting…") else tr("Reconnect"),
                tint = ConduitColors.Aura,
                enabled = socketState != SocketState.Connecting && server.isNotBlank(),
                onClick = onReconnect,
            )
            Footnote("Reconnect only reconnects Conduit.")
        }
        ActionButton(tr("Sign Out of This Dashboard"), Color(0xFFFF453A), onClick = onSignOut)
    }
}

/**
 * Settings > Saved Dashboards (iOS `SavedDashboardsSettingsDetail`): every
 * dashboard saved on this phone with its status, Open (switch), Rename and
 * Remove, and Add Dashboard. Combined dashboards are not built.
 */
@Composable
fun SavedDashboardsScreen(
    dashboards: List<SavedDashboardEntry>,
    activeId: String?,
    socketState: SocketState,
    onSwitch: (SavedDashboardEntry) -> Unit,
    onRename: (id: String, name: String) -> Unit,
    onRemove: (SavedDashboardEntry) -> Unit,
    onAdd: () -> Unit,
    onBack: () -> Unit,
) {
    var removing by remember { mutableStateOf<SavedDashboardEntry?>(null) }
    var renaming by remember { mutableStateOf<SavedDashboardEntry?>(null) }
    var newName by remember { mutableStateOf("") }
    val (statusText, statusColor) = statusOf(socketState)
    InfoPage(tr("Saved Dashboards"), onBack) {
        Footnote("Each dashboard keeps its own sign-in and cookies on this device.")
        if (dashboards.isEmpty()) {
            InfoSection("Dashboards") { Footnote(tr("Add your first Hermes dashboard")) }
        }
        dashboards.forEach { d ->
            val active = d.id == activeId
            InfoSection(d.displayName) {
                MetricRow(tr("Address"), d.baseUrl)
                if (d.username.isNotBlank()) MetricRow("Signed in as", d.username)
                if (active) {
                    MetricRow(tr("Status"), statusText, valueColor = statusColor, dot = statusColor)
                } else {
                    MetricRow(
                        tr("Status"),
                        if (d.signedIn) tr("Saved sign-in") else tr("Sign in needed"),
                        valueColor = if (d.signedIn) ConduitColors.TextPrimary else Color(0xFFFF9F0A),
                    )
                }
                if (!active) ActionButton(if (d.signedIn) tr("Open") else tr("Sign in"), ConduitColors.Aura) { onSwitch(d) }
                ActionButton(tr("Rename"), ConduitColors.Aura) { newName = d.name; renaming = d }
                ActionButton(tr("Remove Dashboard"), Color(0xFFFF453A)) { removing = d }
            }
        }
        ActionButton(tr("Add Dashboard"), ConduitColors.Aura, onClick = onAdd)
    }
    removing?.let { d ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(tr("Remove Dashboard")) },
            text = {
                Text(
                    tr("This dashboard's saved sign-in and cookies will be deleted from this device, and location, health and phone sharing with it stops. Its notifications stop coming to this device. Other dashboards are not affected."),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    onRemove(d)
                }) { Text(tr("Remove Dashboard"), color = Color(0xFFFF453A)) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(tr("Cancel")) } },
        )
    }
    renaming?.let { d ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(tr("Rename")) },
            text = {
                androidx.compose.material3.OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    placeholder = { Text(SavedDashboardEntry.hostOf(d.baseUrl)) },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    renaming = null
                    onRename(d.id, newName)
                }) { Text(tr("Save")) }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(tr("Cancel")) } },
        )
    }
}
