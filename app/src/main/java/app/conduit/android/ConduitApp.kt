package app.conduit.android

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import app.conduit.android.data.AttachmentStaging
import app.conduit.android.data.Connection
import app.conduit.android.data.EncryptedCredentialStore
import app.conduit.android.data.InstallationId
import app.conduit.android.ui.ConduitConnection
import app.conduit.android.ui.ConnectionAdapter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Application: owns one [OkHttpClient] (pingInterval 10s for WebSocket
 * protocol pings, readTimeout 0 for the socket), one [Connection] on an
 * application `CoroutineScope(SupervisorJob() + Dispatchers.Default)`, and
 * [EncryptedCredentialStore].
 */
class ConduitApp : Application() {

    /** Application-lifetime scope. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** One shared OkHttp client. */
    lateinit var httpClient: OkHttpClient
        private set

    /** One Connection. */
    lateinit var connection: Connection
        private set

    /** [ConduitConnection] adapter over [connection]. */
    lateinit var conduitConnection: ConduitConnection
        private set

    /** Encrypted credential persistence. */
    lateinit var credentialStore: EncryptedCredentialStore
        private set

    override fun onCreate() {
        super.onCreate()

        httpClient = OkHttpClient.Builder()
            .pingInterval(10, TimeUnit.SECONDS)   // websocket protocol pings
            .readTimeout(0, TimeUnit.MILLISECONDS)    // no read timeout for the socket
            .build()

        credentialStore = EncryptedCredentialStore(this)

        connection = Connection(
            store = credentialStore,
            http = httpClient,
            scope = appScope,
            log = { android.util.Log.i("Conduit", it) },
            // What Hermes hears this app can draw, as iOS tells it on connect
            // (AppState+PresentedScreens.swift:24): this install's id, the
            // phone's model (iOS sends the user's device name) and the version.
            installationId = InstallationId.of(this),
            deviceName = android.os.Build.MODEL.orEmpty(),
            appVersion = appVersionName(),
        )

        conduitConnection = ConnectionAdapter(connection)

        // Staged files outlive their drafts (a sent bubble previews from
        // them), so the old ones go at launch (iOS `sweepStaleFiles`).
        AttachmentStaging.sweepStaleFiles(this)

        // Whether a path exists now, so the status doesn't claim a reconnect
        // nobody can make (iOS `networkPathUsable`, AppState.swift:257).
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        connection.networkChanged(available = cm.activeNetwork != null)

        // Resume saved credentials once per process (not per Activity/onCreate):
        // marks signed in + starts reconnect; offline at launch still retries.
        val saved = credentialStore.load()
        if (saved != null) {
            connection.resumeSaved(saved)
        }

        // Network change detection: drop the socket so the reconnect loop runs.
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                connection.networkChanged(available = true)
            }

            override fun onLost(network: Network) {
                connection.networkChanged(available = false)
            }
        }
        cm.registerDefaultNetworkCallback(callback)
    }

    /**
     * The app's version name (iOS sends `CFBundleShortVersionString`), or ""
     * when the package manager can't say.
     */
    private fun appVersionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (t: Throwable) {
        ""
    }
}