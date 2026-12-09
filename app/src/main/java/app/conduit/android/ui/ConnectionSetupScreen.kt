package app.conduit.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.conduit.android.net.SocketState
import app.conduit.android.ui.theme.ConduitColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Settings > Connection Setup, after iOS `ConnectionSetupView`
 * (Views/ConnectionSetupView.swift): what each way of reaching a self-hosted
 * Hermes dashboard needs (iOS's "Same network as Hermes", "Reach Hermes with
 * Tailscale" and "Use your existing HTTPS domain" pages, strings copied),
 * with a test of the current connection and a way to change it. iOS's
 * step-by-step assistant, its repair plans and Cloudflare Access are not built;
 * Change Connection signs out so the sign-in screen can take a new address.
 */
@Composable
fun ConnectionSetupScreen(
    connection: ConduitConnection,
    dashboardUrl: String,
    socketState: SocketState,
    onChangeConnection: () -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val (statusText, statusColor) = when (socketState) {
        SocketState.Open -> "Connected" to ConduitColors.Success
        SocketState.Connecting -> "Connecting…" to ConduitColors.Attention
        SocketState.Closed -> "Disconnected" to ConduitColors.Attention
    }
    InfoPage("Connection Setup", onBack) {
        InfoSection("Your connection") {
            MetricRow("Server", dashboardUrl.ifBlank { "—" })
            MetricRow("Status", statusText, valueColor = statusColor, dot = statusColor)
            ActionButton(
                label = if (testing) "Testing…" else "Test Connection",
                tint = ConduitColors.Aura,
                enabled = !testing && dashboardUrl.isNotBlank(),
            ) {
                testing = true
                result = null
                scope.launch {
                    result = try {
                        if (socketState == SocketState.Closed) connection.savedCredentials()?.let { connection.resumeSaved(it) }
                        connection.profiles()
                        true to "Reconnected to Hermes."
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        false to "Couldn't reach Hermes: ${e.message.orEmpty().ifBlank { "no answer" }}"
                    } finally {
                        testing = false
                    }
                }
            }
            result?.let { (ok, message) ->
                Text(message, color = if (ok) ConduitColors.Success else ConduitColors.Attention, fontSize = 13.sp, lineHeight = 17.sp)
            }
        }

        InfoSection("How will this phone reach Hermes?") {
            Footnote("Pick how Conduit should reach your self-hosted Hermes dashboard. You can change this later.")
        }
        InfoSection("Same network as Hermes") {
            Footnote("Use this when Conduit and the Hermes machine are on the same home or local network.")
            Footnote("Here is what you will need to connect Conduit over your local network:")
            Checklist(
                "The Hermes dashboard is running.",
                "You can sign in to the Hermes dashboard.",
                "You know the Hermes machine’s local IP address.",
                "You know the dashboard port.",
                "This device is on the same reachable network.",
            )
        }
        InfoSection("Reach Hermes with Tailscale") {
            Footnote("Use Tailscale when you want to reach Hermes securely while away from home.")
            Footnote("Tailscale gives you secure access from anywhere, including the recommended Tailscale Serve path:")
            Checklist(
                "1. Tailscale is installed on the Hermes machine.",
                "2. Tailscale is installed on this phone.",
                "3. Both are signed in to the same tailnet.",
                "4. The Hermes dashboard is running.",
                "5. Hermes configures Tailscale Serve for the dashboard.",
                "6. Hermes tells you the address to enter into Conduit.",
            )
            Footnote("Conduit never installs or configures Tailscale, and it doesn’t assume an address or port — Hermes tells you what to use.")
        }
        InfoSection("Use your existing HTTPS domain") {
            Footnote("Use this if you already access Hermes through an HTTPS hostname you manage.")
            Footnote("This branch is only for HTTPS infrastructure you already operate — Conduit does not guide you through creating one.")
            Footnote("You will need:")
            Checklist(
                "Your existing HTTPS Hermes dashboard URL — for example https://hermes.example.com, https://hermes.example.com:9443, or https://example.com/hermes.",
                "Any custom port.",
                "Any path prefix your proxy uses.",
                "A way to sign in to the dashboard.",
            )
            Footnote("Conduit will not ask you to expose a raw public port, create firewall rules, or bypass certificate checks.")
        }
        ActionButton("Change Connection", ConduitColors.Accent, onClick = onChangeConnection)
        Footnote("Change Connection signs out of this dashboard so you can enter a different address.")
    }
}

@Composable
private fun Checklist(vararg lines: String) {
    lines.forEach { line ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val numbered = line.firstOrNull()?.isDigit() == true
            if (!numbered) Text("✓", color = ConduitColors.Success, fontSize = 13.sp)
            Text(line, color = ConduitColors.TextPrimary, fontSize = 14.sp, lineHeight = 18.sp)
        }
    }
}
