package app.conduit.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.conduit.android.ui.theme.ConduitColors
import androidx.lifecycle.compose.collectAsStateWithLifecycle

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

    LaunchedEffect(state.signedIn) {
        if (state.signedIn) onSignedIn()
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
            Text("Conduit", style = MaterialTheme.typography.headlineMedium, color = ConduitColors.TextPrimary)
            Text("Sign in to your Hermes dashboard", style = MaterialTheme.typography.bodyMedium, color = ConduitColors.TextSecondary)
            Spacer(Modifier.height(24.dp))

            // dashboard URL
            OutlinedTextField(
                value = state.url,
                onValueChange = viewModel::onUrlChange,
                label = { Text("Dashboard URL") },
                placeholder = { Text("http://100.x.x.x:9119 or https://…") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
                enabled = state.step == SignInStep.Url,
            )

            if (state.insecureWarning) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Insecure connection: this http:// address isn't on a private or Tailscale network.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            state.confirmHost?.let { host ->
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Sign in to $host?",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = viewModel::connectConfirmed,
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Connect")
                }
            }

            when (state.step) {
                SignInStep.Url -> {
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = viewModel::checkUrl, enabled = state.url.isNotBlank() && !state.busy, modifier = Modifier.fillMaxWidth()) {
                        Text("Connect")
                    }
                }

                SignInStep.Password -> {
                    Spacer(Modifier.height(16.dp))
                    OutlinedTextField(
                        value = state.username,
                        onValueChange = viewModel::onUsernameChange,
                        label = { Text("Username") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = state.password,
                        onValueChange = viewModel::onPasswordChange,
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = viewModel::signInWithPassword, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                        Text("Sign in")
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = viewModel::backToUrl, modifier = Modifier.fillMaxWidth()) { Text("Back") }
                }

                SignInStep.Token -> {
                    Spacer(Modifier.height(16.dp))
                    OutlinedTextField(
                        value = state.token,
                        onValueChange = viewModel::onTokenChange,
                        label = { Text("Session token") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = viewModel::signInWithToken, enabled = !state.busy && state.token.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                        Text("Sign in")
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = viewModel::backToUrl, modifier = Modifier.fillMaxWidth()) { Text("Back") }
                }
            }

            state.error?.let { err ->
                Spacer(Modifier.height(16.dp))
                Text(text = err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
