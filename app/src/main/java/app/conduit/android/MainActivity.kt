package app.conduit.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import app.conduit.android.ui.AppNav
import app.conduit.android.ui.ConduitTheme
import app.conduit.android.ui.ConnectLink
import app.conduit.android.ui.ConnectLinkBus

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // edge-to-edge; insets handled in Compose
        enableEdgeToEdge()

        handleIntent(intent)

        val app = application as ConduitApp

        // resume-saved happens once in ConduitApp.onCreate; here only choose start route
        val startSignedIn = app.conduitConnection.savedCredentials() != null

        setContent {
            ConduitTheme {
                AppNav(app = app, startSignedIn = startSignedIn)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /**
     * Back on screen: a socket that dropped while away is retried at once
     * instead of at the end of the reconnect backoff (iOS
     * `handleScenePhase(.active)` → `reconnectForRetry`).
     */
    override fun onResume() {
        super.onResume()
        (application as ConduitApp).connection.foregrounded()
    }

    private fun handleIntent(intent: Intent?) {
        val uri = intent?.data?.toString() ?: return
        ConnectLink.parse(uri)?.let { ConnectLinkBus.set(it) }
    }
}