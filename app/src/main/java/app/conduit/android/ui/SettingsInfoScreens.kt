package app.conduit.android.ui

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

private const val PRIVACY_URL = "https://kaishi00.github.io/hermes-conduit-notifier/privacy/"
private const val SUPPORT_URL = "https://kaishi00.github.io/hermes-conduit-notifier/support/"
private const val GITHUB_URL = "https://github.com/kaishi00/hermes-conduit-notifier"

/** A settings page's frame: back arrow and title over a scrolling column of cards. */
@Composable
private fun InfoPage(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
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
                    contentDescription = "Back",
                    tint = ConduitColors.TextPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = title,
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
private fun InfoSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            Box(Modifier.size(6.dp).background(ConduitColors.Aura, CircleShape))
            Spacer(Modifier.width(7.dp))
            Text(
                text = title,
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
                .background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(20.dp))
                .border(0.5.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}

@Composable
private fun Footnote(text: String) {
    Text(text, color = ConduitColors.TextSecondary, fontSize = 13.sp, lineHeight = 17.sp)
}

/** `SettingsMetricRow`: a label with its value on the right. */
@Composable
private fun MetricRow(label: String, value: String, valueColor: Color = ConduitColors.TextPrimary, dot: Color? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = ConduitColors.TextSecondary, fontSize = 15.sp, modifier = Modifier.width(110.dp))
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
        Text(title, color = ConduitColors.Accent, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Text("↗", color = ConduitColors.TextSecondary, fontSize = 14.sp)
    }
}

@Composable
private fun ActionButton(label: String, tint: Color, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .background(tint.copy(alpha = if (enabled) 0.16f else 0.06f), RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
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
    InfoPage("Help & privacy", onBack) {
        InfoSection("Hermes Conduit") {
            Footnote("A touch-first native client for your Hermes gateway.")
            MetricRow("Active profile", profileName)
            MetricRow("Version", appVersion(context))
        }
        InfoSection("Data handling") {
            Footnote("Conduit connects to the dashboard and gateway you configure. Conversations and attachments are handled by that Hermes installation.")
            Footnote("Conduit keeps your Chats lists, recent conversations and what each screen last showed on this device, so it opens straight to them while it connects. Each dashboard keeps its own until you sign out of it or remove it.")
            ActionButton(
                label = if (deleted) "Saved Chats Deleted" else "Delete Saved Chats",
                tint = ConduitColors.Attention,
                enabled = !deleted,
            ) { confirming = true }
        }
        InfoSection("Links") {
            LinkRow("Privacy policy", PRIVACY_URL)
            LinkRow("Support", SUPPORT_URL)
            LinkRow("GitHub", GITHUB_URL)
        }
        InfoSection("Disclaimer") {
            Footnote("Hermes Conduit is an independent client and is not affiliated with or endorsed by Nous Research. © 2026 Milim.")
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Delete the chats saved on this device?") },
            text = {
                Text(
                    "This deletes the saved Chats lists, conversation copies, pictures, command notes and what each screen last showed, for every dashboard. Nothing changes on Hermes, and Conduit saves them again as you use it, except the command notes, which Hermes doesn't keep.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    onDeleteSavedChats()
                    deleted = true
                }) { Text("Delete Saved Chats", color = ConduitColors.Attention) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
        )
    }
}

private fun statusOf(state: SocketState): Pair<String, Color> = when (state) {
    SocketState.Open -> "Connected" to ConduitColors.Success
    SocketState.Connecting -> "Connecting…" to ConduitColors.Attention
    SocketState.Closed -> "Disconnected" to Color(0xFFFF453A)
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
) {
    val (statusText, statusColor) = statusOf(socketState)
    InfoPage("Connection", onBack) {
        InfoSection("Connection") {
            MetricRow("Server", server.ifBlank { "—" })
            MetricRow("Status", statusText, valueColor = statusColor, dot = statusColor)
            ActionButton(
                label = if (socketState == SocketState.Connecting) "Reconnecting…" else "Reconnect",
                tint = ConduitColors.Aura,
                enabled = socketState != SocketState.Connecting && server.isNotBlank(),
                onClick = onReconnect,
            )
            Footnote("Reconnect only reconnects Conduit.")
        }
        ActionButton("Sign Out of This Dashboard", Color(0xFFFF453A), onClick = onSignOut)
    }
}

/**
 * Settings > Saved Dashboards (iOS `SavedDashboardsSettingsDetail`). This
 * build keeps the one dashboard that last signed in, so the page lists it
 * with its status and Remove Dashboard; switching, renaming and combining
 * several are not built.
 */
@Composable
fun SavedDashboardsScreen(
    dashboardUrl: String,
    username: String,
    socketState: SocketState,
    onRemove: () -> Unit,
    onBack: () -> Unit,
) {
    var confirming by remember { mutableStateOf(false) }
    val (statusText, statusColor) = statusOf(socketState)
    InfoPage("Saved Dashboards", onBack) {
        Footnote("Each dashboard keeps its own sign-in and cookies on this device.")
        if (dashboardUrl.isBlank()) {
            InfoSection("Dashboards") { Footnote("Add your first Hermes dashboard") }
        } else {
            InfoSection("Dashboards") {
                MetricRow("Address", dashboardUrl)
                if (username.isNotBlank()) MetricRow("Signed in as", username)
                MetricRow("Status", statusText, valueColor = statusColor, dot = statusColor)
                ActionButton("Remove Dashboard", Color(0xFFFF453A)) { confirming = true }
            }
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Remove Dashboard") },
            text = {
                Text(
                    "This dashboard's saved sign-in and cookies will be deleted from this device, and location, health and phone sharing with it stops. Its notifications stop coming to this device. Other dashboards are not affected.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    onRemove()
                }) { Text("Remove Dashboard", color = Color(0xFFFF453A)) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
        )
    }
}
