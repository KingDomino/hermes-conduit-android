package app.conduit.android.push

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import app.conduit.android.ConduitApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Approve or Reject on an approval's notification (iOS issue 3548), answered
 * in the background through the host's plugin (`POST /waiting/approval`) on
 * the dashboard the push came from, and the notification Conduit posts when
 * the answer didn't go ([NotificationActions.notSent]).
 *
 * The button carries the push's original payload, so nothing here trusts the
 * notification's drawn text: the envelope is checked again, Approve only works
 * on a sealed push whose shown command it can name, and each sealed push
 * answers once.
 */
class ApprovalActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? ConduitApp ?: return
        val approve = intent.getBooleanExtra(EXTRA_APPROVE, false)
        // The notification goes at once, as iOS withdraws the answered one.
        if (intent.hasExtra(PushNotifier.EXTRA_NOTIFICATION_ID)) {
            NotificationManagerCompat.from(context)
                .cancel(intent.getIntExtra(PushNotifier.EXTRA_NOTIFICATION_ID, 0))
        }
        val payload = intent.getStringExtra(PushNotifier.EXTRA_PAYLOAD)?.let(::parsePayload)
        val pending = goAsync()
        app.appScope.launch {
            try {
                answer(app, payload, approve)
            } catch (t: Throwable) {
                // Whatever went wrong, the person hears the answer didn't go
                // in the notification below, and the result is always handed back.
                Log.w("ConduitPush", "couldn't answer an approval from its notification", t)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun answer(app: ConduitApp, payload: JsonObject?, approve: Boolean) {
        val records = app.pushStore.keyRecords()
        val knownGatewayIds = app.pushStore.knownGatewayIds
        val keysProvisioned = app.pushStore.keysProvisioned
        // The push's chat, for the not-sent notification's tap: a push that
        // doesn't verify routes nowhere, as its own tap wouldn't.
        val tap = payload?.let {
            NotificationActions.pushTap(it, records, knownGatewayIds, keysProvisioned)
        }

        var target: ApprovalAnswerTarget? = null
        val outcome = try {
            // A lock screen that refused Approve can't answer it (iOS
            // `.authenticationRequired`): the words wait for the chat instead.
            val keyguard = app.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            val built = if (approve && keyguard?.isDeviceLocked == true) {
                null
            } else {
                payload?.let {
                    NotificationActions.approvalAnswerTarget(
                        payload = it,
                        approve = approve,
                        records = records,
                        knownGatewayIds = knownGatewayIds,
                        keysProvisioned = keysProvisioned,
                        seen = app.pushSeen,
                    )
                }
            }
            target = built
            when {
                built == null -> ApprovalAnswerOutcome.Unavailable
                // The push must be from the dashboard signed in on this phone,
                // as iOS answers only through that dashboard's kept connection.
                built.dashboardId != null && built.dashboardId != app.pushService.signedInDashboardId() ->
                    ApprovalAnswerOutcome.Unavailable
                else -> answerOnDashboard(app, built, approve)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            // Nothing the person pressed may vanish: it reads as an answer
            // that didn't go, and its notification opens the chat to retry.
            Log.w("ConduitPush", "couldn't answer an approval from its notification", t)
            ApprovalAnswerOutcome.Failed
        }

        // One notification per chat: a second failure there replaces the first.
        NotificationActions.notSent(outcome, approve)?.let { copy ->
            app.pushNotifier.postApprovalNotSent(copy, tap, target?.sessionId)
        }
    }

    /**
     * `POST /waiting/approval` on the signed-in dashboard, the host spending
     * the wait for Hermes to take the answer. A timeout or a refused request
     * is a failed answer, never a second one.
     */
    private suspend fun answerOnDashboard(
        app: ConduitApp,
        target: ApprovalAnswerTarget,
        approve: Boolean,
    ): ApprovalAnswerOutcome = withTimeoutOrNull(ANSWER_TIMEOUT_MS) {
        try {
            val response = app.connection.dashboardPluginRequest(
                method = "POST",
                path = NotificationActions.answerPath,
                profile = target.profile ?: "default",
                body = target.body(approve),
            )
            ApprovalAnswerOutcome.from(response)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            ApprovalAnswerOutcome.Failed
        }
    } ?: ApprovalAnswerOutcome.Failed

    private fun parsePayload(text: String): JsonObject? = try {
        Json.parseToJsonElement(text) as? JsonObject
    } catch (e: IllegalArgumentException) {
        null
    }

    companion object {
        /** Approve or Reject (the button's own bool). */
        const val EXTRA_APPROVE = "app.conduit.android.push.approve"

        /** iOS fits the tap's background time: the host waits for Hermes too. */
        private const val ANSWER_TIMEOUT_MS = 20_000L
    }
}
