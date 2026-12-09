package app.conduit.android.location

import android.content.Context
import app.conduit.android.push.DashboardRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.time.ZoneId

/** What Settings > Location shows. */
data class LocationUiState(
    val config: LocationSharedConfig = LocationSharedConfig(),
    val sync: LocationSyncState = LocationSyncState(),
    val lastError: String? = null,
    /** The dashboard and profile Conduit is signed in to now; sharing goes only to the one it was bound to. */
    val destination: LocationBinding? = null,
    val hostStatus: LocationHostStatus? = null,
    val hostFailed: Boolean = false,
    val reads: List<LocationRead> = emptyList(),
    val rules: List<LocationRule> = emptyList(),
    val busy: Boolean = false,
    val access: LocationFixProvider.Access = LocationFixProvider.Access.NONE,
) {
    /** Sharing is bound to a dashboard or profile other than the one in use. */
    val boundElsewhere: Boolean
        get() = config.binding != null && destination != null && config.binding != destination &&
            (config.binding.dashboardId != destination.dashboardId || config.binding.profile != destination.profile)
}

/**
 * Location sharing on this phone (iOS `LocationSharingController`): keeps the
 * choices and saved places, takes a fix when a layer allows it, and sends it sealed
 * through [LocationSyncEngine].
 *
 * Android has no background location in this build (that needs the "all the time"
 * permission and a Play declaration), so the background layer sends a fix when Conduit
 * opens; saved-place arrivals and visits are not watched yet (see TODO.md).
 *
 * Written in a cloud sandbox without an Android SDK: not compiled.
 */
class LocationController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val request: DashboardRequest,
    private val destination: () -> LocationBinding?,
    private val deviceName: String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val storage = SharingStorage(context)
    private val provider = LocationFixProvider(context)
    private val mutex = Mutex()
    private val keys = StoredSealedKey(storage, "location.key")

    private val _state = MutableStateFlow(
        LocationUiState(
            config = LocationSharedConfig.fromJson(storage.getJson("location.config")),
            sync = LocationSyncStore.load(storage),
            destination = destination(),
            access = provider.access(),
        ),
    )
    val state: StateFlow<LocationUiState> = _state.asStateFlow()

    private val engine = LocationSyncEngine(
        keys = keys,
        host = HostCall { method, path, query, body ->
            request.request(method, path, _state.value.config.binding?.profile ?: destination()?.profile ?: "default", query, body)
        },
        deviceName = deviceName,
        initial = _state.value.sync,
        onState = { s ->
            LocationSyncStore.save(storage, s)
            _state.update { it.copy(sync = s) }
        },
        now = now,
    )

    /** Call when Settings opens or the app resumes: the permission and the dashboard in use may have changed. */
    fun refreshEnvironment() {
        _state.update { it.copy(destination = destination(), access = provider.access()) }
    }

    private fun change(edit: (LocationSharedConfig) -> LocationSharedConfig) {
        _state.update { s ->
            val next = edit(s.config).let { it.copy(settingsPending = true) }
            storage.putJson("location.config", next.toJson())
            s.copy(config = next)
        }
        scope.launch { flush() }
    }

    // region Choices

    /** Turns a layer on (the caller has the consent and the permission) or off. Binds to the dashboard in use the first time. */
    fun setLayer(talking: Boolean? = null, background: Boolean? = null): Boolean {
        val bound = _state.value.config.binding
        val bindTo = bound ?: destination()
        if ((talking == true || background == true) && bindTo == null) return false
        change { c ->
            val s = c.settings
            c.copy(
                binding = c.binding ?: bindTo,
                settings = s.copy(talking = talking ?: s.talking, background = background ?: s.background),
            )
        }
        return true
    }

    fun setPrecision(talking: LocationPrecision? = null, background: LocationPrecision? = null) = change { c ->
        c.copy(settings = c.settings.copy(talkingPrecision = talking ?: c.settings.talkingPrecision, backgroundPrecision = background ?: c.settings.backgroundPrecision))
    }

    fun setRetention(days: Int) = change { it.copy(settings = it.settings.copy(retentionDays = days)) }

    /** Pauses until [untilMillis] ([LocationSharingSettings.FOREVER] for "until I turn it back on"), or resumes with null. */
    fun pause(untilMillis: Long?) = change { it.copy(settings = it.settings.copy(pausedUntilMillis = untilMillis)) }

    fun setOtherProfiles(on: Boolean) = change { it.copy(settings = it.settings.copy(otherProfiles = on, otherProfilesChosen = true)) }

    fun setMapsHost(on: Boolean) = change { it.copy(settings = it.settings.copy(mapsHost = on)) }

    // endregion

    // region Saved places

    fun savePlace(place: LocationSavedPlace) = change { c ->
        val normalized = place.normalized()
        val places = c.places.filter { it.id != normalized.id } + normalized
        c.copy(places = places.take(LocationSavedPlace.MAX_COUNT))
    }

    fun removePlace(id: String) = change { c -> c.copy(places = c.places.filter { it.id != id }) }

    /** The position the "Use my current location" button fills in; null when there is none. */
    suspend fun currentPosition(): LocationRawFix? = provider.currentFix().also { refreshEnvironment() }

    // endregion

    // region Sending

    /** A message was just sent from Conduit: the talking layer's fix. A fix sent in the last five minutes answers it. */
    fun onMessageSent() {
        scope.launch { takeAndSend(LocationFixSource.MESSAGE, reuseWithinMs = MESSAGE_FIX_REUSE_MS) }
    }

    /** Conduit opened or came back: the background layer's fix, and any choice the host hasn't had yet. */
    fun onAppOpened() {
        scope.launch {
            if (_state.value.config.settingsPending) flush()
            takeAndSend(LocationFixSource.APP, reuseWithinMs = APP_FIX_REUSE_MS)
        }
    }

    private fun mayTalkToHost(): Boolean {
        val s = _state.value
        val bound = s.config.binding ?: return false
        val here = destination() ?: return false
        return bound.dashboardId == here.dashboardId && bound.profile == here.profile
    }

    /** Sends the choices (and saved places the host lacks) with no fix: "off" and "paused" matter most. */
    suspend fun flush() = mutex.withLock {
        val c = _state.value.config
        if (c.binding == null || !c.settingsPending || !mayTalkToHost()) return@withLock
        val batch = LocationBatch(sentAtMillis = now(), settings = c.settings, zone = ZoneId.systemDefault(), approximateOnly = c.approximateOnly, knownPlaces = c.places)
        if (engine.send(batch, c) != SendOutcome.FAILED) markSent()
        _state.update { it.copy(lastError = engine.lastError) }
    }

    private fun markSent() {
        _state.update { s ->
            val next = s.config.copy(settingsPending = false)
            storage.putJson("location.config", next.toJson())
            s.copy(config = next)
        }
    }

    private suspend fun takeAndSend(source: LocationFixSource, reuseWithinMs: Long) = mutex.withLock {
        val c = _state.value.config
        if (c.binding == null || !c.settings.shares(source, now()) || !mayTalkToHost()) return@withLock
        val last = engine.state.lastFixSentMillis
        if (last != null && now() - last in 0 until reuseWithinMs && !c.settingsPending) return@withLock
        val access = provider.access()
        if (access == LocationFixProvider.Access.NONE) {
            _state.update { it.copy(access = access) }
            return@withLock
        }
        val raw = provider.currentFix() ?: return@withLock
        val approximate = access == LocationFixProvider.Access.APPROXIMATE
        val precision = c.settings.precisionFor(source)
        val area = if (precision != LocationPrecision.PLACES) provider.area(raw.latitude, raw.longitude) else null
        val batch = LocationBatch(
            sentAtMillis = now(),
            settings = c.settings,
            zone = ZoneId.systemDefault(),
            approximateOnly = approximate,
            knownPlaces = c.places,
            fix = LocationFixRecord(source = source, raw = raw, area = area),
        )
        if (c.approximateOnly != approximate) {
            val updated = c.copy(approximateOnly = approximate)
            storage.putJson("location.config", updated.toJson())
            _state.update { it.copy(config = updated) }
        }
        val outcome = engine.send(batch, _state.value.config)
        if (outcome == SendOutcome.SENT && c.settingsPending) markSent()
        _state.update { it.copy(lastError = engine.lastError, access = access) }
    }

    // endregion

    // region The host's side

    /** What the host says about this phone's location data: its status, the read log and the place rules. */
    fun refreshHost() {
        val c = _state.value.config
        if (c.binding == null || !mayTalkToHost()) return
        scope.launch {
            _state.update { it.copy(busy = true) }
            try {
                val status = engine.status(c.deviceId)
                val reads = runCatching { engine.reads() }.getOrDefault(emptyList())
                val rules = runCatching { engine.rules() }.getOrDefault(emptyList())
                _state.update { it.copy(hostStatus = status, reads = reads, rules = rules, hostFailed = false, busy = false) }
            } catch (e: IOException) {
                _state.update { it.copy(hostFailed = true, busy = false) }
            }
        }
    }

    fun deleteRule(id: String) {
        scope.launch {
            try {
                engine.deleteRule(id)
                _state.update { s -> s.copy(rules = s.rules.filter { it.id != id }) }
            } catch (e: IOException) {
                _state.update { it.copy(lastError = (e as? app.conduit.android.net.DashboardHttpException)?.userMessage ?: e.message) }
            }
        }
    }

    /**
     * Deletes this phone's location data on the host, or everything the profile has, and
     * ends sharing. [done] gets whether the host confirmed it.
     */
    fun deleteFromHost(everything: Boolean, done: (Boolean) -> Unit = {}) {
        val c = _state.value.config
        scope.launch {
            _state.update { it.copy(busy = true) }
            val ok = try {
                if (c.binding != null && mayTalkToHost()) engine.wipe(c.deviceId, everything)
                true
            } catch (e: IOException) {
                _state.update { it.copy(lastError = (e as? app.conduit.android.net.DashboardHttpException)?.userMessage ?: e.message) }
                false
            }
            if (ok) {
                val next = c.unbound()
                storage.putJson("location.config", next.toJson())
                _state.update { it.copy(config = next, hostStatus = null, reads = emptyList(), rules = emptyList(), busy = false) }
            } else {
                _state.update { it.copy(busy = false) }
            }
            done(ok)
        }
    }

    // endregion

    companion object {
        /** A fix sent this recently answers a message (iOS `messageFixReuseAge`). */
        const val MESSAGE_FIX_REUSE_MS = 5 * 60 * 1000L

        /** Opening Conduit sends a fix at most this often. */
        const val APP_FIX_REUSE_MS = 15 * 60 * 1000L
    }
}

/** The sync state in [SharingStorage]. */
internal object LocationSyncStore {
    fun load(storage: SharingStorage): LocationSyncState {
        val obj = storage.getJson("location.sync") as? kotlinx.serialization.json.JsonObject ?: return LocationSyncState()
        return LocationSyncState(
            generation = obj.string("generation"),
            placesDigest = obj.string("placesDigest"),
            lastSentMillis = obj.long("lastSent"),
            lastFixSentMillis = obj.long("lastFixSent"),
            lastFixSource = LocationFixSource.entries.firstOrNull { it.wire == obj.string("lastFixSource") },
            lastAttemptMillis = obj.long("lastAttempt"),
        )
    }

    /** The pause isn't kept: the next send finds out whether it still holds. */
    fun save(storage: SharingStorage, s: LocationSyncState) {
        val map = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
        s.generation?.let { map["generation"] = kotlinx.serialization.json.JsonPrimitive(it) }
        s.placesDigest?.let { map["placesDigest"] = kotlinx.serialization.json.JsonPrimitive(it) }
        s.lastSentMillis?.let { map["lastSent"] = kotlinx.serialization.json.JsonPrimitive(it) }
        s.lastFixSentMillis?.let { map["lastFixSent"] = kotlinx.serialization.json.JsonPrimitive(it) }
        s.lastFixSource?.let { map["lastFixSource"] = kotlinx.serialization.json.JsonPrimitive(it.wire) }
        s.lastAttemptMillis?.let { map["lastAttempt"] = kotlinx.serialization.json.JsonPrimitive(it) }
        storage.putJson("location.sync", kotlinx.serialization.json.JsonObject(map))
    }
}

/** A hook the chat calls when a message is sent, set by [app.conduit.android.ConduitApp]. */
object LocationHooks {
    @Volatile var messageSent: (() -> Unit)? = null
    @Volatile var appOpened: (() -> Unit)? = null
}
