package app.conduit.android

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import app.conduit.android.launch.ShareDraftBus
import app.conduit.android.launch.ShareIntentReader
import app.conduit.android.launch.WidgetLaunchBus
import app.conduit.android.launch.WidgetLaunchLink
import app.conduit.android.push.PushNotifier
import app.conduit.android.push.PushTap
import app.conduit.android.push.PushTapBus
import app.conduit.android.ui.AppLanguageController
import app.conduit.android.ui.AppNav
import app.conduit.android.ui.ConduitTheme
import app.conduit.android.ui.ConnectLink
import app.conduit.android.ui.ConnectLinkBus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** The app language (Settings > Appearance > App language) decides the words and dates. */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguageController.wrap(newBase))
    }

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

    /** Set by a real stop: only a return from the background arms the quiet window. */
    private var enteredBackground = false

    /**
     * Back on screen: a socket that dropped while away is retried at once
     * instead of at the end of the reconnect backoff (iOS
     * `handleScenePhase(.active)` → `reconnectForRetry`), and the first
     * seconds of that reconnect stay quiet, as iOS `beginQuietReturn`
     * (AppState+ConnectionTimeline.swift:611-620). A dip that never left the
     * screen (a dialog, the notification shade) isn't a return.
     */
    override fun onResume() {
        super.onResume()
        val connection = (application as ConduitApp).connection
        if (enteredBackground) {
            enteredBackground = false
            connection.returnedFromBackground()
        }
        connection.foregrounded()
    }

    override fun onStop() {
        super.onStop()
        enteredBackground = true
        // Off screen, nothing keeps quiet (iOS `endQuietReturn`,
        // AppState+ConnectionTimeline.swift:466).
        (application as ConduitApp).connection.enteredBackground()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        intent.data?.toString()?.let { uri ->
            ConnectLink.parse(uri)?.let { ConnectLinkBus.set(it) }
            // The widget, a launcher shortcut or a link: open, resume, New Chat, Talk.
            WidgetLaunchLink.parse(uri)?.let { WidgetLaunchBus.set(it) }
        }
        // The share sheet: the files are copied now, while the sender's read permission lasts.
        if (ShareIntentReader.isShare(intent)) {
            val shared = intent
            val context = applicationContext
            (application as ConduitApp).appScope.launch(Dispatchers.IO) {
                ShareIntentReader.read(context, shared)?.let { ShareDraftBus.set(it) }
            }
            // A handled share is not read again when the activity is recreated.
            intent.action = Intent.ACTION_MAIN
        }
        // Answering a ringing call takes its notification down once the app opens.
        if (intent.hasExtra(app.conduit.android.calls.IncomingCalls.EXTRA_ANSWERED_CALL_NOTIFICATION)) {
            androidx.core.app.NotificationManagerCompat.from(this)
                .cancel(intent.getIntExtra(app.conduit.android.calls.IncomingCalls.EXTRA_ANSWERED_CALL_NOTIFICATION, 0))
        }
        // A notification's tap names the chat it opens (iOS routes it to the
        // same conversation); AppNav opens it once signed in.
        val session = intent.getStringExtra(PushNotifier.EXTRA_SESSION_ID)
        if (!session.isNullOrBlank()) {
            PushTapBus.set(PushTap(sessionId = session, profile = intent.getStringExtra(PushNotifier.EXTRA_PROFILE)))
        }
    }
}