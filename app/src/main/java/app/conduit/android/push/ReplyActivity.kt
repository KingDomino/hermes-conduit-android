package app.conduit.android.push

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import app.conduit.android.ConduitApp
import app.conduit.android.MainActivity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Reply on a finished reply's push (iOS issue 3607): takes the words typed in
 * the notification (or dictated to it), opens the push's chat, and hands them
 * to it through [PushTapBus] once it is on screen.
 *
 * No UI: the notification's Reply action starts this activity only to read the
 * RemoteInput and start MainActivity. The payload is checked again here, as
 * every pushed one is before it routes (and before its words may send).
 */
class ReplyActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Finish this no-UI activity however the work below goes.
        try {
            handOff()
        } finally {
            finish()
        }
    }

    private fun handOff() {
        // The notification goes with the reply: the words are the answer.
        if (intent.hasExtra(PushNotifier.EXTRA_NOTIFICATION_ID)) {
            NotificationManagerCompat.from(this)
                .cancel(intent.getIntExtra(PushNotifier.EXTRA_NOTIFICATION_ID, 0))
        }
        val payload = intent.getStringExtra(PushNotifier.EXTRA_PAYLOAD)?.let(::parsePayload)
        val app = application as? ConduitApp
        val words = if (payload != null && app != null) replyWords(app, payload) else null

        val routing = if (payload != null && app != null) verifiedReply(app, payload)?.routingPayload() else null
        val chat = routing?.let { it.text("stored_session_id") ?: it.text("session_id") }
        if (chat != null) {
            PushTapBus.set(PushTap(sessionId = chat, profile = routing.text("profile"), reply = words))
        }
        // MainActivity gets no extra: a reply's words must never be accepted
        // from an intent anyone could send to an exported activity.
        startActivity(
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
        )
    }

    /**
     * The typed words, when this push still verifies as a finished reply that
     * may take a one-line answer from outside the app: its chat, no room, and
     * the dashboard signed in here. Anything else sends nothing (the chat
     * still opens, as a tap would).
     */
    private fun replyWords(app: ConduitApp, payload: JsonObject): String? {
        val text = NotificationActions.replyText(
            RemoteInput.getResultsFromIntent(intent)?.getCharSequence(RESULT_KEY)?.toString(),
        ) ?: return null
        val verified = verifiedReply(app, payload) ?: return null
        val routing = verified.routingPayload()
        if (!NotificationActions.offersReply(
                type = verified.type,
                sessionId = routing.text("session_id"),
                roomId = NotificationActions.roomId(routing),
            )
        ) {
            return null
        }
        // Another dashboard's push is not this phone's to send for.
        val dashboard = routing.text("dashboard_id")
        if (dashboard != null && dashboard != app.pushService.signedInDashboardId()) return null
        return text
    }

    /** The push when it verifies as a finished reply; null for anything else. */
    private fun verifiedReply(app: ConduitApp, payload: JsonObject): NotificationE2E.Evaluation.Verified? = try {
        val evaluation = NotificationE2E.evaluate(
            userInfo = payload,
            records = app.pushStore.keyRecords(),
            knownGatewayIds = app.pushStore.knownGatewayIds,
            keysProvisioned = app.pushStore.keysProvisioned,
        )
        (evaluation as? NotificationE2E.Evaluation.Verified)
            ?.takeIf { it.type == "response.ready" }
    } catch (t: Throwable) {
        null
    }

    private fun parsePayload(text: String): JsonObject? = try {
        Json.parseToJsonElement(text) as? JsonObject
    } catch (e: IllegalArgumentException) {
        null
    }

    private fun JsonObject.text(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    companion object {
        /** The RemoteInput's key: the action's text is read back under it. */
        const val RESULT_KEY = "app.conduit.android.push.reply_text"
    }
}
