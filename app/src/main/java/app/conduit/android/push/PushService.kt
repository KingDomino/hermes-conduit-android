package app.conduit.android.push

import app.conduit.android.data.tr
import app.conduit.android.net.DashboardHttpException
import app.conduit.android.net.DashboardUrl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * A JSON request to the signed-in dashboard's plugin routes, over the same
 * REST client the app uses (iOS `dashboardRequest`, which every pairing and
 * key-provisioning call goes through).
 */
fun interface DashboardRequest {
    /**
     * @param path the route below the dashboard's base URL.
     * @param profile the profile the plugin should act for (`null` for the dashboard's own).
     * @param query extra query parameters; the caller adds `profile` itself.
     */
    suspend fun request(
        method: String,
        path: String,
        profile: String,
        query: List<Pair<String, String>>,
        body: JsonObject?,
    ): JsonObject
}

/**
 * The push pairing client: relay registration, the dashboard's pairing and
 * key-provisioning routes, and the state the settings screen shows.
 *
 * The flow is the one iOS `PushNotificationService` runs: the relay issues
 * this phone an installation id and a credential; the phone asks the relay
 * for a one-time pairing code bound to the saved dashboard, hands that code
 * to the plugin over the dashboard connection, and then gives the pairing an
 * end-to-end encryption key the relay never sees.
 */
class PushService(
    private val store: PushStore,
    private val relay: RelayClient,
    private val tokens: MessagingToken,
    private val dashboard: DashboardRequest,
    private val deviceName: String,
    /** The signed-in dashboard's base URL, or null when signed out. */
    private val baseUrl: () -> String?,
    private val now: () -> Long = System::currentTimeMillis,
    /** Runs after a successful pairing; the app reports its presented screens then. */
    private val onPaired: suspend () -> Unit = {},
) : PushPairingClient {

    private val _relayUrl = MutableStateFlow(store.relayUrl)
    override val relayUrl: StateFlow<String> = _relayUrl.asStateFlow()

    private val _isRegistered = MutableStateFlow(store.registration != null)
    override val isRegistered: StateFlow<Boolean> = _isRegistered.asStateFlow()

    private val _detail = MutableStateFlow(detailOf(store.registration?.preferences ?: NotificationPreferences()))
    override val detail: StateFlow<NotificationDetail> = _detail.asStateFlow()

    override suspend fun setDetail(detail: NotificationDetail) {
        val registration = store.registration ?: return
        val updated = registration.copy(
            preferences = registration.preferences.copy(
                showPreviews = detail == NotificationDetail.Previews,
                showChatNames = detail != NotificationDetail.Generic,
            ),
        )
        // This phone draws the push, so the choice holds even if the relay can't be told now:
        // the next enable() sends it again.
        store.registration = updated
        _detail.value = detail
        updated.deviceToken?.let { update(updated, it) }
    }

    private fun detailOf(preferences: NotificationPreferences) = when {
        preferences.showPreviews -> NotificationDetail.Previews
        preferences.showChatNames -> NotificationDetail.ChatNames
        else -> NotificationDetail.Generic
    }

    override fun setRelayUrl(url: String) {
        val trimmed = url.trim().trimEnd('/')
        store.relayUrl = trimmed
        _relayUrl.value = trimmed
    }

    /**
     * Turns notifications on: gets this phone's push token and registers it
     * with the configured relay. A registration already at that relay is
     * updated (a new token, the current preferences) instead of remade.
     */
    override suspend fun enable() {
        val configured = store.relayUrl.trim().trimEnd('/')
        if (configured.isEmpty()) throw PushException("Set the push relay's address first.")
        val token = tokens.token()
        val existing = store.registration
        if (existing != null && existing.relayUrl == configured) {
            update(existing, token)
            _isRegistered.value = true
            return
        }
        // Registering at another relay, or the first time: the previous
        // registration is this phone's too, so it is retired rather than left
        // pushing to a token nobody reads.
        if (existing != null) {
            try {
                relay.delete(existing.relayUrl, existing.installationId, existing.credential)
            } catch (e: PushException) {
                // A relay that already forgot it (or can't be reached) has
                // nothing left to remove that this phone needs.
            }
        }
        val preferences = existing?.preferences ?: NotificationPreferences()
        register(configured, token, preferences)
        _isRegistered.value = true
    }

    /** Turns notifications off: removes the relay registration and forgets the token. */
    override suspend fun disable() {
        val existing = store.registration
        store.registration = null
        _isRegistered.value = false
        if (existing != null) {
            try {
                relay.delete(existing.relayUrl, existing.installationId, existing.credential)
            } catch (e: PushException) {
                // The token goes next, which makes the relay's registration
                // inert either way; a failure here must not keep
                // notifications on for the person who turned them off.
            }
        }
        try {
            tokens.delete()
        } catch (e: PushException) {
            // Same.
        }
    }

    /**
     * The plugin's `GET /e2e` for [profile], answered for this phone, and the
     * key work it implies: a pairing that needs a key gets one, and one the
     * host asks to rotate gets a new one.
     */
    override suspend fun status(profile: String): PairingStatus {
        val registration = store.registration
        val status = readStatus(profile, registration)
        if (!status.boolean("paired")) return PairingStatus(ProfilePairing.Unpaired)
        val ours = registration != null && status.string("installation_id") == registration.installationId
        val devices = devices(status)
        if (ours) {
            rememberListedGateways(status)
            provisionKeyIfNeeded(profile, registration, status)
        }
        return PairingStatus(
            pairing = if (ours) ProfilePairing.ThisDevice else ProfilePairing.OtherDevice,
            devices = devices,
        )
    }

    /**
     * Pairs [profile] with this phone and gives the pairing an encryption key.
     * Needs [isRegistered] and a live dashboard connection.
     */
    override suspend fun pair(profile: String) {
        val registration = store.registration
            ?: throw PushException("Turn on notifications on this device before pairing.")
        val base = baseUrl()?.takeIf { it.isNotBlank() }
            ?: throw PushException("Sign in to your dashboard before pairing.")
        val dashboardId = store.dashboardId(normalizedDashboard(base)) { UUID.randomUUID().toString() }
        val pairing = relay.createPairing(
            relayUrl = registration.relayUrl,
            installationId = registration.installationId,
            credential = registration.credential,
            dashboardId = dashboardId,
        )
        val body = buildJsonObject {
            put("pairing_code", pairing.code)
            put("relay_url", registration.relayUrl)
            put("also", true)
            put("auto", false)
            put("installation_id", registration.installationId)
            put("device_name", deviceName)
        }
        val response = dashboardCall("POST", PAIR_PATH, profile, emptyList(), body)
        if (!response.boolean("ok") || response.string("installation_id") != registration.installationId) {
            throw PushException(tr("The plugin didn't confirm the pairing."))
        }
        val gatewayId = response.string("gateway_id")
            ?: throw PushException("The plugin didn't say which pairing it made.")
        // The pairing is made; the key it seals with comes next, from the
        // pairing's own answer so it can't be another device's.
        provisionKeyIfNeeded(profile, registration, readStatus(profile, registration), gatewayId)
        onPaired()
    }

    /**
     * A push token that changed ([ConduitMessagingService.onNewToken]): the
     * relay is told, since its old one no longer reaches this phone.
     */
    suspend fun tokenRefreshed(token: String) {
        val registration = store.registration ?: return
        if (registration.deviceToken == token) return
        if (relay.update(registration.relayUrl, registration.installationId, registration.credential, token, registration.preferences)) {
            store.registration = registration.copy(deviceToken = token)
        } else {
            // The relay no longer knows this installation: nothing to update,
            // and turning notifications on again registers afresh.
            store.registration = null
            _isRegistered.value = false
        }
    }

    /**
     * The relay id of the dashboard signed in now (the same normalized-URL
     * mapping [pair] stamps a pairing with), or null when signed out. A push
     * naming another dashboard is not this phone's to answer from its
     * notification (iOS fails closed the same way).
     */
    fun signedInDashboardId(): String? {
        val base = baseUrl()?.takeIf { it.isNotBlank() } ?: return null
        return store.dashboardId(normalizedDashboard(base)) { UUID.randomUUID().toString() }
    }

    private suspend fun register(relayUrl: String, token: String, preferences: NotificationPreferences) {
        val created = relay.register(relayUrl, token, preferences)
        store.registration = RelayRegistration(
            relayUrl = relayUrl,
            installationId = created.installationId,
            credential = created.credential,
            deviceToken = token,
            preferences = preferences,
        )
    }

    /** Sends this registration's current token and preferences, remaking it when the relay forgot it. */
    private suspend fun update(registration: RelayRegistration, token: String) {
        if (relay.update(registration.relayUrl, registration.installationId, registration.credential, token, registration.preferences)) {
            store.registration = registration.copy(deviceToken = token)
            return
        }
        store.registration = null
        register(registration.relayUrl, token, registration.preferences)
    }

    private suspend fun readStatus(profile: String, registration: RelayRegistration?): JsonObject {
        val query = registration?.let { listOf("installation_id" to it.installationId) } ?: emptyList()
        return dashboardCall("GET", E2E_PATH, profile, query, null)
    }

    private suspend fun dashboardCall(
        method: String,
        path: String,
        profile: String,
        query: List<Pair<String, String>>,
        body: JsonObject?,
    ): JsonObject = try {
        dashboard.request(method, path, profile, query, body)
    } catch (e: DashboardHttpException) {
        throw PushException(e.userMessage, e)
    }

    /**
     * Keys a pairing that needs one, the Android port of iOS
     * `provisionEncryption` for one profile: a pairing the host already seals
     * with a key this phone holds is left alone (unless the host asks to
     * rotate), and one whose key the host lacks, or holds a key this phone
     * doesn't, gets a new key.
     *
     * @param gatewayId the pairing the key is for, when the caller just made
     *   it; otherwise the status names it.
     */
    private suspend fun provisionKeyIfNeeded(
        profile: String,
        registration: RelayRegistration,
        status: JsonObject,
        gatewayId: String? = null,
    ) {
        if (!status.boolean("paired")) return
        // A host without the crypto package can't seal anything: pairing still
        // works, its pushes just come in plaintext.
        if (status["crypto"] is JsonPrimitive && status.boolean("crypto") == false) return
        if (status.string("installation_id") != registration.installationId) return
        val pairingId = gatewayId ?: status.string("gateway_id")?.takeIf { it.isNotEmpty() } ?: return
        val records = pruneExpiredKeys()
        val held = NotificationE2E.currentRecord(pairingId, registration.installationId, records)
        val hostKid = (status["e2e"] as? JsonObject)?.string("kid")
        val hostHasOurKey = hostKid != null && records.any {
            it.kid == hostKid && it.gatewayId == pairingId && it.installationId == registration.installationId
        }
        if (hostHasOurKey) {
            // The host asks for a new key (its own rotation, or the key's age).
            if (status.boolean("rotate") && held != null) {
                provisionKey(profile, registration, pairingId)
            }
            return
        }
        provisionKey(profile, registration, pairingId)
    }

    /**
     * A new key handed over the dashboard connection, saved only once the host
     * confirms it took that key: an unconfirmed key is never relied on. The
     * key it replaces is kept for the grace period, as the host keeps it.
     */
    private suspend fun provisionKey(profile: String, registration: RelayRegistration, gatewayId: String) {
        val dashboardId = baseUrl()?.takeIf { it.isNotBlank() }?.let { base ->
            store.dashboardId(normalizedDashboard(base)) { UUID.randomUUID().toString() }
        }
        val record = NotificationE2E.newRecord(
            installationId = registration.installationId,
            gatewayId = gatewayId,
            dashboardId = dashboardId,
            profile = profile,
            now = now(),
        )
        val body = buildJsonObject {
            put("installation_id", record.installationId)
            put("gateway_id", record.gatewayId)
            put("kid", record.kid)
            put("secret", NotificationE2E.base64Url(record.secret))
        }
        val response = dashboardCall("POST", E2E_PATH, profile, emptyList(), body)
        if (!response.boolean("ok") || response.string("kid") != record.kid) {
            throw PushException("The dashboard didn't take this phone's encryption key.")
        }
        // The marker goes down before the key, so no stored key ever exists
        // without it: a key that can't be read then fails closed.
        store.keysProvisioned = true
        store.saveKey(record)
        for (stale in store.keyRecords()) {
            if (stale.installationId == record.installationId && stale.gatewayId == record.gatewayId &&
                stale.kid != record.kid && stale.retiredAt == null
            ) {
                store.saveKey(stale.retired(now()))
            }
        }
    }

    /** Drops replaced keys past their grace period, which nothing opens with anymore. */
    private fun pruneExpiredKeys(): List<NotificationE2E.KeyRecord> {
        val records = store.keyRecords()
        val expired = NotificationE2E.expiredRecords(records, now())
        for (record in expired) store.removeKey(record.kid)
        return records.filterNot { expired.any { stale -> stale.kid == it.kid } }
    }

    /**
     * Keeps the pairings plaintext may still be trusted from, as the relay
     * lists them. Before the first key that's the whole list; after it, only
     * what it already named, so a pairing first listed once encryption is on
     * never joins (iOS `knownGatewayIDs`).
     */
    private fun rememberListedGateways(status: JsonObject) {
        // A push carries its pairing's relay gateway id, so those are the
        // entries the trust rule reads.
        val listed = buildSet {
            status.string("gateway_id")?.takeIf { it.isNotEmpty() }?.let { add(it) }
            (status["devices"] as? JsonArray)?.forEach { entry ->
                ((entry as? JsonObject)?.get("gateway_id") as? JsonPrimitive)?.contentOrNull
                    ?.takeIf { it.isNotEmpty() }?.let { add(it) }
            }
        }
        store.knownGatewayIds = NotificationE2E.knownGatewayIds(
            listed = if (listed.isEmpty()) store.knownGatewayIds else listed,
            previous = store.knownGatewayIds,
            holdsKeys = store.keysProvisioned,
        )
    }

    private fun devices(status: JsonObject): List<PairedDevice> =
        (status["devices"] as? JsonArray).orEmpty().mapNotNull { entry ->
            val device = entry as? JsonObject ?: return@mapNotNull null
            val installationId = device.string("installation_id")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            PairedDevice(
                installationId = installationId,
                name = device.string("device_name")?.takeIf { it.isNotEmpty() },
                isMain = device.boolean("main"),
                relayRejected = device.boolean("relay_rejected"),
            )
        }

    private fun normalizedDashboard(base: String): String = try {
        DashboardUrl.normalize(base)
    } catch (e: IllegalArgumentException) {
        base.trim()
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }

    private fun JsonObject.boolean(key: String): Boolean =
        (this[key] as? JsonPrimitive)?.booleanOrNull ?: false

    private companion object {
        const val E2E_PATH = "/api/plugins/conduit_push/e2e"
        const val PAIR_PATH = "/api/plugins/conduit_push/pair"
    }
}
