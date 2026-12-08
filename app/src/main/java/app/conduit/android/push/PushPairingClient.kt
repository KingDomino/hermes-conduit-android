package app.conduit.android.push

import kotlinx.coroutines.flow.StateFlow

/** Who a profile's notifications go to (iOS `ProfilePairing`). */
enum class ProfilePairing { Unpaired, ThisDevice, OtherDevice }

/** One device a profile's notifications go to (iOS `PairedDevice`). */
data class PairedDevice(
    val installationId: String,
    val name: String?,
    val isMain: Boolean,
    val relayRejected: Boolean,
)

data class PairingStatus(val pairing: ProfilePairing, val devices: List<PairedDevice> = emptyList())

/** A failure whose message can be shown to the user as is. */
class PushException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * What the notification and pairing screens call. Every suspend function
 * throws [PushException] on failure.
 */
interface PushPairingClient {
    /** The push relay this phone registers with; empty until one is set. */
    val relayUrl: StateFlow<String>

    /** Whether this phone has a relay registration (notifications are on). */
    val isRegistered: StateFlow<Boolean>

    fun setRelayUrl(url: String)

    /** Turns notifications on: gets the push token and registers with the relay.
     *  The caller asks for POST_NOTIFICATIONS first. */
    suspend fun enable()

    /** Turns notifications off and removes the relay registration. */
    suspend fun disable()

    /** The plugin's `GET /e2e` for [profile], answered for this phone. */
    suspend fun status(profile: String): PairingStatus

    /** Pairs [profile] with this phone, then hands it the encryption key.
     *  Needs [isRegistered] and a live dashboard connection. */
    suspend fun pair(profile: String)
}
