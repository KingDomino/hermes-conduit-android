package app.conduit.android.ui

import app.conduit.android.net.DashboardAuth
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient

/**
 * Probe for `GET /api/status` + `GET /api/auth/providers`, behind an interface
 * so tests pass fakes. The real implementation calls [DashboardAuth].
 */
interface DashboardAuthSource {
    /** `GET /api/status`. Public on Hermes. */
    suspend fun status(baseUrl: String): JsonObject

    /** `GET /api/auth/providers`; true iff any provider supports password. */
    suspend fun needsPassword(baseUrl: String): Boolean
}

/** [DashboardAuthSource] backed by OkHttp + [DashboardAuth]. */
class OkHttpDashboardAuthSource(private val http: OkHttpClient) : DashboardAuthSource {
    override suspend fun status(baseUrl: String): JsonObject = DashboardAuth(baseUrl, http).status()
    override suspend fun needsPassword(baseUrl: String): Boolean = DashboardAuth(baseUrl, http).needsPassword()
}
