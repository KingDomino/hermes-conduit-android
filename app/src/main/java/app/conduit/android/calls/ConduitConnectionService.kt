package app.conduit.android.calls

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.telecom.CallAudioState
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.util.Log
import app.conduit.android.data.HermesCallPrefs
import app.conduit.android.proto.HermesCallOutcome

/**
 * Hermes' calls as Telecom connections (iOS `CXProvider`'s calls in
 * `HermesNativeCalls`). Every incoming call is a self-managed [Connection] of
 * [ConduitCallManager]'s account: the phone rings it with the app's own
 * notification ([Connection.onShowIncomingCallUi]), and answering, declining
 * or hanging up reach the app here, which is where the call's voice
 * conversation starts and ends.
 *
 * The connection carries which call it is in the extras [ConduitCallManager]
 * rings it with (`IncomingCalls.Ring.toBundle`), so a decline or a missed call
 * is told to the host exactly as the notification's own buttons tell it.
 */
class ConduitConnectionService : ConnectionService() {

    override fun onCreateIncomingConnection(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?,
    ): Connection? {
        val ring = request?.extras?.let { IncomingCalls.Ring.fromBundle(it) } ?: return null
        return ConduitCallConnection(applicationContext, ring)
    }

    /** The phone couldn't make the connection (a refused account, a busy Telecom): ring as the notification did. */
    override fun onCreateIncomingConnectionFailed(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?,
    ) {
        val ring = request?.extras?.let { IncomingCalls.Ring.fromBundle(it) } ?: return
        Log.w("ConduitCalls", "the phone didn't take Hermes' call, ringing its notification")
        IncomingCalls(this).showRingingUi(ring)
    }

    override fun onCreateOutgoingConnection(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?,
    ): Connection? = null

    override fun onCreateOutgoingConnectionFailed(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?,
    ) {
        // The app never places outgoing calls: Settings' test call is a ring of its own.
    }
}

/**
 * One call from Hermes, ringing as a self-managed Telecom connection.
 * Answering starts the call's voice conversation ([IncomingCalls.answerIntent]
 * with [IncomingCalls.EXTRA_START_VOICE]); the voice screen's close ends it,
 * as ending a CallKit call ends iOS' voice.
 */
class ConduitCallConnection(
    application: Context,
    private val ring: IncomingCalls.Ring,
) : Connection() {

    private val context: Context = application.applicationContext

    /** Whether the user picked it up, so a disconnect that follows isn't a decline. */
    private var answered = false

    /** The ringing notification was posted (or the call ended before it could be). */
    private var shown = false

    /** Ended once: the call's close arrives from the phone's UI and from the voice screen. */
    private var ended = false

    init {
        setConnectionProperties(PROPERTY_SELF_MANAGED)
        setConnectionCapabilities(CAPABILITY_SUPPORT_HOLD or CAPABILITY_HOLD or CAPABILITY_MUTE)
        // Hermes has no phone number: its handle is the bot, so Contacts and the
        // car show who is calling (iOS' remote handle is the bot's, too).
        setAddress(Uri.fromParts(HANDLE_SCHEME, ring.botName, null), TelecomManager.PRESENTATION_ALLOWED)
        setCallerDisplayName(ring.botName, TelecomManager.PRESENTATION_ALLOWED)
        setAudioModeIsVoip(true)
        setRinging()
        ConduitCallManager.register(ring.notificationId, this)
    }

    /** The phone wants the ringing UI drawn: today's call notification, its buttons now on the connection. */
    override fun onShowIncomingCallUi() {
        if (shown || ended) return
        shown = true
        IncomingCalls(context).showRingingUi(ring, viaTelecom = true)
    }

    /** Answer, from the phone's own call UI or the notification's Answer. */
    override fun onAnswer() {
        answerByUser()
    }

    fun answerByUser() {
        if (ended || answered) return
        answered = true
        setActive()
        IncomingCalls(context).cancelRinging(ring)
        if (ring.isTest) {
            // Settings' test call (iOS `HermesTestCall`): it says calls work, then hangs up.
            CallActionReceiver.testAnswered(context, ring)
            finish(DisconnectCause(DisconnectCause.LOCAL))
            return
        }
        startOnSpeaker()
        // Android may refuse to open an app from the background; the call is on
        // with no chat then, and the notification's tap still opens it.
        try {
            context.startActivity(IncomingCalls(context).answerIntent(ring, startVoice = true))
        } catch (t: Throwable) {
            Log.w("ConduitCalls", "couldn't open an answered call's chat", t)
        }
    }

    /** Decline, from the phone's own call UI or the notification's Decline. */
    override fun onReject() {
        declineByUser()
    }

    fun declineByUser() {
        if (ended) return
        CallActionReceiver.report(context, ring, HermesCallOutcome.Declined)
        finish(DisconnectCause(DisconnectCause.REJECTED))
    }

    /** The call was ended from the phone's side, never answered here: a decline. */
    override fun onDisconnect() {
        if (ended) return
        if (!answered) CallActionReceiver.report(context, ring, HermesCallOutcome.Declined)
        finish(DisconnectCause(DisconnectCause.LOCAL))
    }

    /** It was withdrawn before it could ring (a timeout the phone kept, a lost connection). */
    override fun onAbort() {
        if (ended) return
        CallActionReceiver.report(context, ring, HermesCallOutcome.Missed)
        finish(DisconnectCause(DisconnectCause.MISSED))
    }

    /** Its 45 seconds ran out unanswered: missed, as the notification's alarm makes it. */
    fun missedByTimer() {
        if (ended || answered) return
        CallActionReceiver.report(context, ring, HermesCallOutcome.Missed)
        IncomingCalls(context).cancelRinging(ring)
        IncomingCalls(context).postMissed(ring)
        // The missed-call notification shares the id, so this end must not cancel it.
        finish(DisconnectCause(DisconnectCause.MISSED), cancelRinging = false)
    }

    /** The voice conversation it answered ended: the call ends too (LOCAL, as a hang-up by the user). */
    fun endFromVoice() {
        if (ended) return
        finish(DisconnectCause(DisconnectCause.LOCAL))
    }

    /**
     * "Start on the speaker" (iOS moves the answered call's route before its
     * audio starts): the connection's own route where Android 14 lets a
     * connection set it, the phone's speaker below that.
     */
    private fun startOnSpeaker() {
        if (!HermesCallPrefs(context).startsOnSpeaker) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            setAudioRoute(CallAudioState.ROUTE_SPEAKER)
        } else {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            audio.mode = AudioManager.MODE_IN_COMMUNICATION
            @Suppress("DEPRECATION")
            audio.isSpeakerphoneOn = true
        }
    }

    private fun finish(cause: DisconnectCause, cancelRinging: Boolean = true) {
        if (ended) return
        ended = true
        ConduitCallManager.unregister(ring.notificationId)
        setDisconnected(cause)
        destroy()
        if (cancelRinging) IncomingCalls(context).cancelRinging(ring)
    }

    private companion object {
        /** Hermes has no number: its address says the calling bot's name (`hermes://<bot>`). */
        const val HANDLE_SCHEME = "hermes"
    }
}
