package app.conduit.android.ui

import app.conduit.android.data.tr
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.conduit.android.push.NotificationDetail
import app.conduit.android.push.PairedDevice
import app.conduit.android.push.ProfilePairing
import app.conduit.android.push.PushException
import app.conduit.android.push.PushPairingClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.URI
import java.net.URISyntaxException

/**
 * What Settings > Notifications shows, ported from iOS
 * `NotificationsSettingsDetail` (AuxiliaryViews.swift:4436-4980): the
 * notifications switch, the one-tap Pair button, the devices a profile
 * notifies (read-only) and the push relay URL.
 */
data class PairingUiState(
    /** [PushPairingClient.isRegistered]: notifications are on. */
    val isRegistered: Boolean = false,
    /** Turning notifications on or off is in flight. */
    val working: Boolean = false,
    val notificationsError: String? = null,
    val detail: NotificationDetail = NotificationDetail.ChatNames,
    /** The relay the client holds. */
    val relayUrl: String = "",
    /** What the field holds: a draft until saved. */
    val relayDraft: String = "",
    val relayDraftInvalid: Boolean = false,
    /** iOS `pairing`: a Pair tap is in flight. */
    val pairing: Boolean = false,
    /** The profile the last Pair tap was for: what it did shows for that profile only. */
    val pairTapProfile: String? = null,
    val pairingError: String? = null,
    val pairingStatus: ProfilePairing = ProfilePairing.Unpaired,
    val devices: List<PairedDevice> = emptyList(),
    /** A status read is in flight: Try Again waits for it. */
    val readingStatus: Boolean = false,
    val statusError: String? = null,
) {
    /** iOS holds the Pair button while pairing, while the service works, and with notifications off. */
    val pairDisabled: Boolean
        get() = pairing || working || !isRegistered

    val relayDraftUnsaved: Boolean
        get() = relayDraft.trim() != relayUrl.trim()

    /**
     * The green line after a pairing, for the profile the tap was for and
     * not while it runs; the error takes its place when there is one.
     */
    fun outcomeShownFor(profile: String): Boolean = pairTapProfile == profile && !pairing
}

/**
 * Settings > Notifications, against a [PushPairingClient]. No Android
 * Context: the screen asks for POST_NOTIFICATIONS and calls [enable] once
 * it is granted, or [onPermissionDenied].
 */
class PairingViewModel(
    private val client: PushPairingClient,
    private val profile: String,
) : ViewModel() {

    private val _state = MutableStateFlow(
        PairingUiState(
            isRegistered = client.isRegistered.value,
            relayUrl = client.relayUrl.value,
            relayDraft = client.relayUrl.value,
        ),
    )
    val state: StateFlow<PairingUiState> = _state.asStateFlow()

    /** Bumped by each read, so only the newest one lands. */
    private var readToken = 0

    init {
        viewModelScope.launch {
            client.detail.collect { detail -> _state.update { it.copy(detail = detail) } }
        }
        viewModelScope.launch {
            client.isRegistered.collect { registered ->
                _state.update { it.copy(isRegistered = registered) }
                if (registered) {
                    loadStatus()
                } else {
                    readToken += 1
                    _state.update {
                        it.copy(
                            pairingStatus = ProfilePairing.Unpaired,
                            devices = emptyList(),
                            readingStatus = false,
                            statusError = null,
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            client.relayUrl.collect { url -> _state.update { it.copy(relayUrl = url) } }
        }
    }

    /** The screen has POST_NOTIFICATIONS (or needs none): turn notifications on. */
    fun enable() = switchNotifications { client.enable() }

    fun disable() = switchNotifications { client.disable() }

    fun setDetail(detail: NotificationDetail) {
        if (detail == _state.value.detail) return
        _state.update { it.copy(notificationsError = null) }
        viewModelScope.launch {
            try {
                client.setDetail(detail)
            } catch (e: PushException) {
                _state.update { it.copy(notificationsError = e.message) }
            }
        }
    }

    /** The user refused POST_NOTIFICATIONS. */
    fun onPermissionDenied() {
        _state.update { it.copy(notificationsError = tr("Notifications denied")) }
    }

    private fun switchNotifications(run: suspend () -> Unit) {
        if (_state.value.working) return
        _state.update { it.copy(working = true, notificationsError = null) }
        viewModelScope.launch {
            try {
                run()
                _state.update { it.copy(working = false) }
            } catch (e: PushException) {
                _state.update { it.copy(working = false, notificationsError = e.message) }
            }
        }
    }

    /** iOS `oneTapPairing`'s Pair button: pair, then read the status again. */
    fun pair() {
        if (_state.value.pairDisabled) return
        _state.update { it.copy(pairing = true, pairTapProfile = profile, pairingError = null) }
        viewModelScope.launch {
            try {
                client.pair(profile)
                _state.update { it.copy(pairing = false) }
                loadStatus()
            } catch (e: PushException) {
                _state.update { it.copy(pairing = false, pairingError = e.message) }
            }
        }
    }

    /** Reads the profile's pairing and devices (also Try Again). */
    fun loadStatus() {
        readToken += 1
        val token = readToken
        _state.update { it.copy(readingStatus = true) }
        viewModelScope.launch {
            try {
                val status = client.status(profile)
                if (token != readToken) return@launch
                _state.update {
                    it.copy(
                        readingStatus = false,
                        pairingStatus = status.pairing,
                        devices = status.devices,
                        statusError = null,
                    )
                }
            } catch (e: PushException) {
                if (token != readToken) return@launch
                _state.update { it.copy(readingStatus = false, statusError = e.message) }
            }
        }
    }

    fun setRelayDraft(text: String) {
        _state.update { it.copy(relayDraft = text, relayDraftInvalid = false) }
    }

    /** iOS `saveRelay`: only a valid value becomes the relay. */
    fun saveRelay() {
        if (_state.value.working) return
        val value = _state.value.relayDraft.trim()
        if (!isValidRelayInput(value)) {
            _state.update { it.copy(relayDraftInvalid = true) }
            return
        }
        _state.update { it.copy(relayDraft = value, relayDraftInvalid = false) }
        client.setRelayUrl(value)
    }
}

/**
 * iOS `PushNotificationService.isValidRelayInput`: blank, or a URL with a
 * host that is HTTPS, or HTTP to a loopback host.
 */
internal fun isValidRelayInput(value: String): Boolean {
    val trimmed = value.trim()
    if (trimmed.isEmpty()) return true
    val uri = try {
        URI(trimmed)
    } catch (e: URISyntaxException) {
        return false
    }
    val host = uri.host?.lowercase()?.removeSurrounding("[", "]")
    if (host.isNullOrEmpty()) return false
    return when (uri.scheme?.lowercase()) {
        "https" -> true
        "http" -> host == "localhost" || host == "127.0.0.1" || host == "::1"
        else -> false
    }
}
