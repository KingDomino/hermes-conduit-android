package app.conduit.android.calls

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import app.conduit.android.ConduitApp
import app.conduit.android.data.HermesCallsApi
import app.conduit.android.proto.HermesCallOutcome
import app.conduit.android.proto.HermesCallOutcomeReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The buttons and timers of a ringing call: Decline, the 45 seconds that make it
 * missed, "Answer automatically", and the quiet Answer of a test call. A decline
 * or a miss is told to the host, so Hermes hears it in that chat's next turn
 * (iOS `HermesCallOutcome`, plugin 0.15+).
 */
class CallActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val ring = IncomingCalls.Ring.fromIntent(intent)
        val calls = IncomingCalls(context)
        when (intent.action) {
            ACTION_DECLINE -> {
                NotificationManagerCompat.from(context).cancel(ring.notificationId)
                report(context, ring, HermesCallOutcome.Declined)
            }
            ACTION_TIMEOUT -> {
                // Answered or declined already: its notification is gone and nothing is left to do.
                if (!isRinging(context, ring.notificationId)) return
                NotificationManagerCompat.from(context).cancel(ring.notificationId)
                calls.postMissed(ring)
                report(context, ring, HermesCallOutcome.Missed)
            }
            ACTION_AUTO_ANSWER -> {
                if (!isRinging(context, ring.notificationId)) return
                if (ring.isTest) {
                    testAnswered(context, ring)
                } else {
                    // Android may refuse to open an app from the background; the call
                    // then keeps ringing until it is answered by hand.
                    try {
                        context.startActivity(calls.answerIntent(ring))
                    } catch (t: Throwable) {
                        Log.w("ConduitCalls", "couldn't answer a call automatically", t)
                    }
                }
            }
            ACTION_TEST_ANSWER -> testAnswered(context, ring)
        }
    }

    /** "Answered, the call says calls work and hangs up" (iOS test call). */
    private fun testAnswered(context: Context, ring: IncomingCalls.Ring) {
        NotificationManagerCompat.from(context).cancel(ring.notificationId)
        Toast.makeText(context, "Calls work. Hermes can ring this phone.", Toast.LENGTH_LONG).show()
    }

    companion object {
        const val ACTION_DECLINE = "app.conduit.android.call.DECLINE"
        const val ACTION_TIMEOUT = "app.conduit.android.call.TIMEOUT"
        const val ACTION_AUTO_ANSWER = "app.conduit.android.call.AUTO_ANSWER"
        const val ACTION_TEST_ANSWER = "app.conduit.android.call.TEST_ANSWER"

        private const val REPORT_TIMEOUT_MS = 20_000L

        private fun isRinging(context: Context, notificationId: Int): Boolean {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            return manager.activeNotifications.any { it.id == notificationId }
        }

        /**
         * Tells the host a call was [outcome]. Only the dashboard signed in on
         * this phone is told (a push from another one has no connection here),
         * and a test call is never told.
         */
        fun report(context: Context, ring: IncomingCalls.Ring, outcome: HermesCallOutcome) {
            if (ring.isTest) return
            val app = context.applicationContext as? ConduitApp ?: return
            val signedIn = app.pushService.signedInDashboardId()
            if (ring.dashboardId != null && ring.dashboardId != signedIn) return
            val report = HermesCallOutcomeReport.of(
                outcome = outcome,
                call = ring.call,
                fallbackSession = ring.sessionId,
                profile = ring.profile,
                atMillis = System.currentTimeMillis(),
            ) ?: return
            app.appScope.launch {
                try {
                    withTimeoutOrNull(REPORT_TIMEOUT_MS) {
                        HermesCallsApi { method, path, profile, query, body ->
                            app.connection.dashboardPluginRequest(method, path, profile, query, body)
                        }.reportOutcome(report, ring.profile ?: "default")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    // An older plugin has no outcomes route; Hermes just doesn't hear of it.
                    Log.w("ConduitCalls", "couldn't tell the host a call was ${outcome.wire}", t)
                }
            }
        }
    }
}
