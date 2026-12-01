package app.conduit.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import app.conduit.android.ui.AppNav
import app.conduit.android.ui.ConduitTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // edge-to-edge; insets handled in Compose
        enableEdgeToEdge()

        val app = application as ConduitApp

        // resume-saved happens once in ConduitApp.onCreate; here only choose start route
        val startSignedIn = app.conduitConnection.savedCredentials() != null

        setContent {
            ConduitTheme {
                AppNav(app = app, startSignedIn = startSignedIn)
            }
        }
    }
}
