package app.conduit.android.ui

import app.conduit.android.data.tr
import app.conduit.android.data.trf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.conduit.android.ui.theme.ConduitColors
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Sign-in screen. URL → `GET /api/status` → three modes:
 * loopback / Password / Session token. Insecure warning on public http.
 */
@Composable
fun SignInScreen(
    viewModel: SignInViewModel,
    onSignedIn: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirmForget by remember { mutableStateOf(false) }
    var showSetup by remember { mutableStateOf(false) }
    var showScanner by remember { mutableStateOf(false) }

    LaunchedEffect(state.signedIn) {
        if (state.signedIn) onSignedIn()
    }

    // First-run onboarding (iOS login screen's "Need help connecting?"): the
    // guided Connection Setup assistant, handing back to the address field.
    if (showSetup) {
        ConnectionSetupAssistant(
            onChangeConnection = { showSetup = false },
            onClose = { showSetup = false },
            fromSignIn = true,
        )
        return
    }

    // A scanned sign-in code (iOS `DashboardCodeScanner`): a connect link
    // applies like a deep link; a plain address fills the field and checks
    // it, as the address step's Connect does.
    if (showScanner) {
        CodeScannerSheet(
            onCode = { text ->
                val link = ConnectLink.parse(text)
                when {
                    link != null -> {
                        viewModel.applyConnectLink(link)
                        showScanner = false
                        true
                    }
                    text.toHttpUrlOrNull() != null -> {
                        viewModel.onUrlChange(text)
                        viewModel.checkUrl()
                        showScanner = false
                        true
                    }
                    else -> false
                }
            },
            onClose = { showScanner = false },
        )
        return
    }

    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text(tr("Remove Dashboard?")) },
            text = { Text(tr("This dashboard's saved sign-in and cookies will be deleted from this device.")) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmForget = false
                        viewModel.forgetDashboard()
                    },
                ) { Text(tr("Remove Dashboard"), color = ConduitColors.Attention) }
            },
            dismissButton = {
                TextButton(onClick = { confirmForget = false }) { Text(tr("Cancel")) }
            },
        )
    }

    Surface(modifier = Modifier.fillMaxSize(), color = ConduitColors.Background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(tr("Conduit"), style = MaterialTheme.typography.headlineMedium, color = ConduitColors.TextPrimary)
            Text(tr("Sign in to your Hermes dashboard"), style = MaterialTheme.typography.bodyMedium, color = ConduitColors.TextSecondary)
            Spacer(Modifier.height(24.dp))

            // dashboard URL
            OutlinedTextField(
                value = state.url,
                onValueChange = viewModel::onUrlChange,
                label = { Text(tr("Dashboard URL")) },
                placeholder = { Text(tr("http://100.x.x.x:9119 or https://…")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
                enabled = state.step == SignInStep.Url,
            )

            // iOS keeps the dashboard (its address and username) through Sign
            // Out, and Remove Dashboard forgets it.
            if (state.hasRememberedDashboard) {
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (state.username.isNotBlank()) trf("Saved dashboard · %s", state.username) else tr("Saved dashboard"),
                        color = ConduitColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { confirmForget = true }) {
                        Text(tr("Remove Dashboard"), color = ConduitColors.Attention)
                    }
                }
            }

            if (state.insecureWarning) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = tr("Insecure connection: this http:// address isn't on a private or Tailscale network."),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            state.confirmHost?.let { host ->
                Spacer(Modifier.height(12.dp))
                Text(
                    text = trf("Sign in to %s?", host),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = viewModel::connectConfirmed,
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(tr("Connect"))
                }
            }

            when (state.step) {
                SignInStep.Url -> {
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = viewModel::checkUrl, enabled = state.url.isNotBlank() && !state.busy, modifier = Modifier.fillMaxWidth()) {
                        Text(tr("Connect"))
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { showScanner = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(tr("Scan Code"))
                    }
                    Spacer(Modifier.height(8.dp))
                    // iOS login screen's help link (LoginHelpLink): the guided
                    // Connection Setup assistant, for a first sign-in that
                    // doesn't know an address yet.
                    TextButton(
                        onClick = { showSetup = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(tr("Need help connecting?"), color = ConduitColors.Accent)
                    }
                }

                SignInStep.Password -> {
                    Spacer(Modifier.height(16.dp))
                    OutlinedTextField(
                        value = state.username,
                        onValueChange = viewModel::onUsernameChange,
                        label = { Text(tr("Username")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = state.password,
                        onValueChange = viewModel::onPasswordChange,
                        label = { Text(tr("Password")) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (viewModel.canUseBiometrics) {
                        Spacer(Modifier.height(8.dp))
                        BiometricRow(state.useBiometrics, viewModel::onUseBiometricsChange)
                    }
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = viewModel::signInWithPassword, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                        Text(tr("Sign in"))
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = viewModel::backToUrl, modifier = Modifier.fillMaxWidth()) { Text(tr("Back")) }
                }

                SignInStep.Token -> {
                    Spacer(Modifier.height(16.dp))
                    OutlinedTextField(
                        value = state.token,
                        onValueChange = viewModel::onTokenChange,
                        label = { Text(tr("Session token")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (viewModel.canUseBiometrics) {
                        Spacer(Modifier.height(8.dp))
                        BiometricRow(state.useBiometrics, viewModel::onUseBiometricsChange)
                    }
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = viewModel::signInWithToken, enabled = !state.busy && state.token.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                        Text(tr("Sign in"))
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = viewModel::backToUrl, modifier = Modifier.fillMaxWidth()) { Text(tr("Back")) }
                }
            }

            state.error?.let { err ->
                Spacer(Modifier.height(16.dp))
                Text(text = err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}


/** "Use biometrics" switch under the sign-in fields (iOS `login.biometric-toggle`). */
@Composable
internal fun BiometricRow(checked: Boolean, onChange: (Boolean) -> Unit) {
    androidx.compose.foundation.layout.Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.layout.Column(modifier = Modifier.weight(1f)) {
            Text(tr("Use biometrics"), style = MaterialTheme.typography.bodyLarge)
            Text(
                tr("Your fingerprint, face or screen lock unlocks the saved sign-in when Conduit opens."),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        androidx.compose.material3.Switch(checked = checked, onCheckedChange = onChange)
    }
}
