package app.conduit.android

import android.app.Application
import app.conduit.android.data.Connection
import app.conduit.android.data.EncryptedCredentialStore
import app.conduit.android.ui.ConduitConnection
import app.conduit.android.ui.ConnectionAdapter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Application: owns one [OkHttpClient] (`pingInterval 0`, `readTimeout 0` for
 * the socket), one [Connection] on an application
 * `CoroutineScope(SupervisorJob() + Dispatchers.Default)`, and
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
            .pingInterval(0, TimeUnit.MILLISECONDS)   // no websocket ping
            .readTimeout(0, TimeUnit.MILLISECONDS)    // no read timeout for the socket
            .build()

        credentialStore = EncryptedCredentialStore(this)

        connection = Connection(
            store = credentialStore,
            http = httpClient,
            scope = appScope,
        )

        conduitConnection = ConnectionAdapter(connection)

        // Resume saved credentials once per process (not per Activity/onCreate):
        // marks signed in + starts reconnect; offline at launch still retries.
        val saved = credentialStore.load()
        if (saved != null) {
            connection.resumeSaved(saved)
        }
    }
}
