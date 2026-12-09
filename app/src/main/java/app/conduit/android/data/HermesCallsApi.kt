package app.conduit.android.data

import app.conduit.android.data.tr
import app.conduit.android.push.DashboardRequest
import app.conduit.android.proto.HermesCallOutcomeReport
import app.conduit.android.proto.HermesCallSettings
import app.conduit.android.proto.HermesCallsStatus
import app.conduit.android.proto.HermesTestCallResult
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException

/**
 * The notifier plugin's call routes on the dashboard, ported from iOS
 * `HermesCallsClient` (`Conduit/Voice/HermesCalls.swift`). The request goes over the signed-in
 * dashboard (`Connection.dashboardPluginRequest`), which adds the `profile` query
 * the way iOS `DashboardPath.withProfile` does.
 */
/** The calls routes the settings page needs; a fake stands in for tests. */
interface CallsBackend {
    suspend fun status(profile: String): HermesCallsStatus
    suspend fun save(settings: HermesCallSettings, profile: String): HermesCallSettings
    suspend fun testCall(profile: String): HermesTestCallResult
}

class HermesCallsApi(private val request: DashboardRequest) : CallsBackend {

    /** `GET /calls`: the profile's settings, their bounds, and whether it is paired. */
    override suspend fun status(profile: String): HermesCallsStatus {
        val response = request.request("GET", PATH, profile, emptyList(), null)
        return HermesCallsStatus.parse(response) ?: throw HermesCallsMalformed()
    }

    /** `PUT /calls`: saves every setting and returns them as the host kept them. */
    override suspend fun save(settings: HermesCallSettings, profile: String): HermesCallSettings {
        val body = buildJsonObject { put("settings", settings.payload()) }
        val response = request.request("PUT", PATH, profile, emptyList(), body)
        if ((response["ok"] as? JsonPrimitive)?.booleanOrNull != true) throw HermesCallsMalformed()
        return HermesCallSettings.parse(response["settings"]) ?: throw HermesCallsMalformed()
    }

    /** `POST /calls/test` (plugin 0.239+): rings the device calls go to at once. */
    override suspend fun testCall(profile: String): HermesTestCallResult {
        val response = request.request("POST", TEST_PATH, profile, emptyList(), JsonObject(emptyMap()))
        return HermesTestCallResult.parse(response) ?: throw HermesCallsMalformed()
    }

    /** `PUT /calls/presence`: the user is in a live call for [seconds] more, or not (0); nothing rings meanwhile. */
    suspend fun setPresence(profile: String, seconds: Int) {
        val body = buildJsonObject { put("hold_s", seconds.coerceIn(0, MAX_HOLD_SECONDS)) }
        val response = request.request("PUT", PRESENCE_PATH, profile, emptyList(), body)
        if ((response["ok"] as? JsonPrimitive)?.booleanOrNull != true) throw HermesCallsMalformed()
    }

    /** `POST /calls/outcomes` (plugin 0.15+): the user declined a call or didn't answer; the chat's next turn hears so. */
    suspend fun reportOutcome(report: HermesCallOutcomeReport, profile: String, nowMillis: Long = System.currentTimeMillis()) {
        val response = request.request("POST", OUTCOMES_PATH, profile, emptyList(), report.payload(nowMillis))
        if ((response["ok"] as? JsonPrimitive)?.booleanOrNull != true) throw HermesCallsMalformed()
    }

    companion object {
        const val PATH = "/api/plugins/conduit_push/calls"
        const val TEST_PATH = "$PATH/test"
        const val PRESENCE_PATH = "$PATH/presence"
        const val OUTCOMES_PATH = "$PATH/outcomes"

        /** The plugin's own bound (calls_store.py MAX_HOLD_S). */
        const val MAX_HOLD_SECONDS = 600
    }
}

/** The host answered in a way this build can't read (iOS `HermesCallsError.malformed`). */
class HermesCallsMalformed : IOException(tr("Hermes answered in a way this version of Conduit doesn't understand. Update Conduit and try again."))
