package app.conduit.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.conduit.android.data.tr

/**
 * Shown at launch while a saved sign-in waits behind the unlock (iOS asks
 * Face ID / Touch ID before it connects). [unavailable] is a phone whose
 * screen lock was removed: nothing can unlock, so the only way on is a new
 * sign-in (iOS shows the sign-in page for such a dashboard).
 */
@Composable
fun LockScreen(
    unavailable: Boolean,
    onUnlock: () -> Unit,
    onSignOut: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(tr("Conduit"), style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(24.dp))
        if (unavailable) {
            Text(tr("Sign in needed"), style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Sign in"))
            }
        } else {
            Button(onClick = onUnlock, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Unlock Conduit"))
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Sign Out of This Dashboard"))
            }
        }
    }
}
