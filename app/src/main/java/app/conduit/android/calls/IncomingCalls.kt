package app.conduit.android.calls

import app.conduit.android.data.tr
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import app.conduit.android.MainActivity
import app.conduit.android.data.HermesCallPrefs
import app.conduit.android.proto.HermesCallCopy
import app.conduit.android.proto.HermesCallRequest
import app.conduit.android.proto.HermesTestCallResult
import app.conduit.android.push.NotificationCopy
import app.conduit.android.push.PushNotifier

/**
 * Hermes calls you, on Android: an incoming-call notification that rings with
 * the chosen tone, answers into the call's chat, and tells the host when it was
 * declined or missed. After iOS `HermesNativeCalls` (CallKit + PushKit); here
 * the relay's FCM push already reaches the app, so no VoIP token is needed.
 *
 * What differs from iOS, on purpose:
 * - The call is a high-priority `CallStyle` notification with a full-screen
 *   intent, not a Telecom `ConnectionService` call. It rings, answers and
 *   declines like a call, but the system doesn't treat it as one (no car or
 *   Bluetooth hand-off, no call log).
 * - Answering opens the call's chat, as iOS's Talk button does. Live voice is not
 *   ported yet (Plan 4), so there is no voice conversation to start.
 * - Do Not Disturb follows the notification channel, as a Focus does on iOS.
 */
class IncomingCalls(private val context: Context, private val prefs: HermesCallPrefs = HermesCallPrefs(context)) {

    /** One call, as the notification and its buttons carry it. */
    data class Ring(
        val call: HermesCallRequest,
        val botName: String,
        /** The chat the call is about: its stored id, else its session id. */
        val sessionId: String?,
        val profile: String?,
        /** The dashboard the push is from, so only the signed-in one is told of a decline. */
        val dashboardId: String?,
        /** What the notification says under the title; null with previews off. */
        val line: String?,
        val sentAtMillis: Long?,
    ) {
        val isTest: Boolean
            get() = sessionId == HermesTestCallResult.TEST_SESSION_ID || call.sessionIds == listOf(HermesTestCallResult.TEST_SESSION_ID)

        /** The id a call's notification, alarms and buttons share. */
        val notificationId: Int
            get() = ("call|" + call.id.ifEmpty { (sessionId ?: "") + "|" + (sentAtMillis ?: 0L) }).hashCode() and 0x7fffffff

        fun toIntent(intent: Intent): Intent = intent.apply {
            putExtra(X_CALL_ID, call.id)
            putExtra(X_KIND, call.kind?.wire)
            putExtra(X_TITLE, call.title)
            putExtra(X_REASON, call.reason)
            putExtra(X_SESSIONS, call.sessionIds.toTypedArray())
            putExtra(X_BOT, botName)
            putExtra(X_SESSION, sessionId)
            putExtra(X_PROFILE, profile)
            putExtra(X_DASHBOARD, dashboardId)
            putExtra(X_LINE, line)
            putExtra(X_SENT_AT, sentAtMillis ?: -1L)
        }

        companion object {
            private const val X_CALL_ID = "app.conduit.android.call.id"
            private const val X_KIND = "app.conduit.android.call.kind"
            private const val X_TITLE = "app.conduit.android.call.title"
            private const val X_REASON = "app.conduit.android.call.reason"
            private const val X_SESSIONS = "app.conduit.android.call.sessions"
            private const val X_BOT = "app.conduit.android.call.bot"
            private const val X_SESSION = "app.conduit.android.call.session"
            private const val X_PROFILE = "app.conduit.android.call.profile"
            private const val X_DASHBOARD = "app.conduit.android.call.dashboard"
            private const val X_LINE = "app.conduit.android.call.line"
            private const val X_SENT_AT = "app.conduit.android.call.sent_at"

            fun fromIntent(intent: Intent): Ring {
                val kind = intent.getStringExtra(X_KIND)?.let { wire -> HermesCallRequest.Kind.values().firstOrNull { it.wire == wire } }
                return Ring(
                    call = HermesCallRequest(
                        id = intent.getStringExtra(X_CALL_ID).orEmpty(),
                        kind = kind,
                        title = intent.getStringExtra(X_TITLE),
                        sessionIds = intent.getStringArrayExtra(X_SESSIONS)?.toList().orEmpty(),
                        reason = intent.getStringExtra(X_REASON),
                    ),
                    botName = intent.getStringExtra(X_BOT) ?: HermesCallCopy.DEFAULT_NAME,
                    sessionId = intent.getStringExtra(X_SESSION),
                    profile = intent.getStringExtra(X_PROFILE),
                    dashboardId = intent.getStringExtra(X_DASHBOARD),
                    line = intent.getStringExtra(X_LINE),
                    sentAtMillis = intent.getLongExtra(X_SENT_AT, -1L).takeIf { it >= 0 },
                )
            }
        }
    }

    /** Whether the phone is already in a call (any app's, voice or video): a second one doesn't ring over it. */
    fun inCall(): Boolean {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION
    }

    /**
     * Plays a call's push: rings, or posts what stands in for the ring.
     * Returns false when the call should be drawn as the ordinary
     * "wants to talk" notification (ring is off).
     */
    fun handle(ring: Ring, nowMillis: Long = System.currentTimeMillis()): Boolean =
        when (CallPlan.plan(ring.sentAtMillis, nowMillis, prefs.ringsLikeCall, inCall())) {
            CallPlan.Ring -> { ring(ring); true }
            CallPlan.Missed, CallPlan.Busy -> { postMissed(ring); reportMissed(ring); true }
            CallPlan.Notify -> false
        }

    private fun ring(ring: Ring) {
        val channel = ensureRingChannel(prefs.ringtoneFor(ring.profile))
        val id = ring.notificationId
        val caller = Person.Builder().setName(ring.botName).setImportant(true).build()

        // A test call's Answer is a broadcast to `CallActionReceiver`; a real
        // call's Answer opens the chat, so only that one is an activity.
        val answerAction = answerIntent(ring)
        val answer = if (ring.isTest) {
            PendingIntent.getBroadcast(
                context, id + 1, answerAction, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        } else {
            PendingIntent.getActivity(
                context, id + 1, answerAction, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        // A full-screen intent must be an activity, and a CallStyle notification
        // needs one: a test call's Answer is a broadcast, so its full-screen
        // intent is the app itself.
        val fullScreen = if (ring.isTest) {
            PendingIntent.getActivity(
                context, id + 6,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        } else {
            answer
        }
        val decline = PendingIntent.getBroadcast(
            context, id + 2,
            ring.toIntent(Intent(context, CallActionReceiver::class.java).setAction(CallActionReceiver.ACTION_DECLINE)),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(app.conduit.android.R.drawable.ic_stat_conduit)
            .setContentTitle(NotificationCopy.callTitle(ring.botName))
            .setContentText(ring.line ?: "Tap to answer.")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setWhen(System.currentTimeMillis())
            .setContentIntent(answer)
            .setStyle(NotificationCompat.CallStyle.forIncomingCall(caller, decline, answer))
            .addPerson(caller)
            .setFullScreenIntent(fullScreen, true)
        val notification = builder.build().apply { flags = flags or Notification.FLAG_INSISTENT }
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (e: SecurityException) {
            return // POST_NOTIFICATIONS wasn't granted: nothing can ring.
        } catch (e: IllegalArgumentException) {
            Log.w("ConduitCalls", "the system refused a call's notification", e)
            return // A notification the system won't post must not crash the push.
        }
        schedule(ring, CallActionReceiver.ACTION_TIMEOUT, CallPlan.UNANSWERED_AFTER_MILLIS, id + 3)
        prefs.autoAnswer(ring.profile).delayMillis?.let { schedule(ring, CallActionReceiver.ACTION_AUTO_ANSWER, it, id + 4) }
    }

    /** Opens the call's chat; a test call has no chat, so its Answer is a quiet "calls work". */
    fun answerIntent(ring: Ring): Intent =
        if (ring.isTest) {
            ring.toIntent(Intent(context, CallActionReceiver::class.java).setAction(CallActionReceiver.ACTION_TEST_ANSWER))
        } else {
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                ring.sessionId?.let { putExtra(PushNotifier.EXTRA_SESSION_ID, it) }
                ring.profile?.let { putExtra(PushNotifier.EXTRA_PROFILE, it) }
                // MainActivity takes the ringing notification down once it opens the chat.
                putExtra(EXTRA_ANSWERED_CALL_NOTIFICATION, ring.notificationId)
                putExtra(EXTRA_ANSWER_SPEAKER, prefs.startsOnSpeaker)
            }
        }

    /** "Missed call from Hermes", with Call Back and Open Chat (iOS missed-call notification). */
    fun postMissed(ring: Ring) {
        val channel = ensureMissedChannel()
        val id = ring.notificationId
        val open = PendingIntent.getActivity(
            context, id + 5,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                ring.sessionId?.takeIf { !ring.isTest }?.let { putExtra(PushNotifier.EXTRA_SESSION_ID, it) }
                ring.profile?.let { putExtra(PushNotifier.EXTRA_PROFILE, it) }
                putExtra(EXTRA_ANSWERED_CALL_NOTIFICATION, id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(app.conduit.android.R.drawable.ic_stat_conduit)
            .setContentTitle(HermesCallCopy.missedCallTitle(ring.botName))
            .setContentText(ring.line ?: HermesCallCopy.outcome(ring.call.kind, ring.call.title, ring.botName))
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .setAutoCancel(true)
            .setContentIntent(open)
            .setWhen(ring.sentAtMillis ?: System.currentTimeMillis())
        if (!ring.isTest) {
            builder.addAction(0, HermesCallCopy.CALL_BACK_ACTION, open)
            builder.addAction(0, HermesCallCopy.OPEN_CHAT_ACTION, open)
        }
        try {
            NotificationManagerCompat.from(context).notify(id, builder.build())
        } catch (e: SecurityException) {
            // Same as a push without POST_NOTIFICATIONS.
        }
    }

    /** Tells the host a call went unanswered, so Hermes hears it in that chat's next turn. */
    fun reportMissed(ring: Ring) = CallActionReceiver.report(context, ring, app.conduit.android.proto.HermesCallOutcome.Missed)

    private fun schedule(ring: Ring, action: String, afterMillis: Long, requestCode: Int) {
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = PendingIntent.getBroadcast(
            context, requestCode,
            ring.toIntent(Intent(context, CallActionReceiver::class.java).setAction(action)),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + afterMillis, pending)
    }

    /** One ringing channel per tone: a channel's sound can't change once created. */
    private fun ensureRingChannel(tone: String?): String {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val uri: Uri = tone?.let(Uri::parse) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        val id = ringChannelId(tone)
        if (manager.getNotificationChannel(id) == null) {
            val channel = NotificationChannel(id, tr("Calls from Hermes"), NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Rings like a phone call when Hermes calls you."
                setSound(
                    uri,
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 700, 500, 700, 500)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            manager.createNotificationChannel(channel)
        }
        return id
    }

    private fun ensureMissedChannel(): String {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(MISSED_CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(MISSED_CHANNEL, "Missed calls from Hermes", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Calls from Hermes you didn't answer."
                },
            )
        }
        return MISSED_CHANNEL
    }

    companion object {
        const val MISSED_CHANNEL = "calls-missed"

        /** Set on MainActivity's intent: the ringing notification to take down once the chat opens. */
        const val EXTRA_ANSWERED_CALL_NOTIFICATION = "app.conduit.android.call.answered_notification"

        /** Set with it: this phone starts answered calls on the speaker (no voice to route yet). */
        const val EXTRA_ANSWER_SPEAKER = "app.conduit.android.call.answer_speaker"

        /** The ring channel's id for a tone; null (the phone's default) is `calls-default`. */
        fun ringChannelId(tone: String?): String = if (tone == null) "calls-default" else "calls-" + Integer.toHexString(tone.hashCode())

        /** Reads a call's details out of a verified `call.requested` push; null when it carries none to ring with. */
        fun ringFor(
            content: kotlinx.serialization.json.JsonObject,
            routing: kotlinx.serialization.json.JsonObject?,
            payload: kotlinx.serialization.json.JsonObject,
            showPreviews: Boolean,
        ): Ring? {
            val call = HermesCallRequest.parse(content["call"], HermesCallRequest.TYPE) ?: return null
            fun field(o: kotlinx.serialization.json.JsonObject?, key: String) =
                (o?.get(key) as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.isNotEmpty() }
            val name = NotificationCopy.botName(content)
            val callObject = content["call"] as? kotlinx.serialization.json.JsonObject
            return Ring(
                call = call,
                botName = name,
                sessionId = field(routing, "stored_session_id") ?: field(routing, "session_id") ?: call.sessionIds.firstOrNull(),
                profile = field(routing, "profile"),
                dashboardId = field(routing, "dashboard_id"),
                line = if (showPreviews) callObject?.let { NotificationCopy.callLine(it, name) } else null,
                sentAtMillis = CallPlan.sentAtMillis(payload),
            )
        }
    }
}

/** The tone a bot's calls ring with, as Settings names it: the phone's own title for the picked sound. */
fun ringtoneTitle(context: Context, tone: String?): String {
    val uri = tone?.let(Uri::parse) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
    return runCatching { RingtoneManager.getRingtone(context, uri)?.getTitle(context) }.getOrNull()
        ?: if (tone == null) "Default ringtone" else tr("Custom")
}
