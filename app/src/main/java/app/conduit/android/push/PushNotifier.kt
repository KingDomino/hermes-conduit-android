package app.conduit.android.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Where a tap on a Conduit notification takes the app. */
data class PushTap(
    /** The chat to open: its stored id when the push names one. */
    val sessionId: String,
    val profile: String?,
)

/** The tap a launched or foregrounded MainActivity handed over, until AppNav routes it. */
object PushTapBus {
    private val _pending = MutableStateFlow<PushTap?>(null)
    val pending: StateFlow<PushTap?> = _pending.asStateFlow()

    fun set(tap: PushTap) {
        _pending.value = tap
    }

    fun consume() {
        _pending.value = null
    }
}

/**
 * The chat on screen, so a push about it never interrupts the person already
 * reading it (iOS keeps every remote push quiet while Conduit is in front,
 * `ConduitApp.swift:294-380`).
 */
object VisibleChat {
    private data class Shown(val live: String?, val stored: String?, val profile: String?)

    @Volatile
    private var shown: Shown? = null

    fun show(live: String?, stored: String?, profile: String?) {
        shown = Shown(live?.takeIf { it.isNotBlank() }, stored?.takeIf { it.isNotBlank() }, profile)
    }

    fun clear() {
        shown = null
    }

    /** Whether a push that names this chat and profile is about the one on screen. */
    fun matches(sessionId: String?, storedSessionId: String?, profile: String?): Boolean {
        val onScreen = shown ?: return false
        if (profile != null && onScreen.profile != null && profile != onScreen.profile) return false
        return listOfNotNull(sessionId, storedSessionId)
            .filter { it.isNotBlank() }
            .any { it == onScreen.live || it == onScreen.stored }
    }
}

/**
 * Draws a delivered push: evaluates its envelope, writes the title and body
 * the way iOS `ConduitNotificationService/NotificationService.swift` does, and
 * posts it on the approvals or replies channel.
 *
 * A push that doesn't verify shows generic text and routes nowhere; one that
 * verifies (or a keyless pairing's plaintext) carries the chat its tap opens.
 */
class PushNotifier(
    private val context: Context,
    private val store: PushStore,
    private val seen: SeenStore,
) {

    /** One `data` push from FCM: `payload` is the APNs-shaped JSON, beside the relay's routing fields. */
    fun handle(payload: JsonObject, collapseId: String?) {
        val preferences = store.registration?.preferences ?: NotificationPreferences()
        if (!preferences.enabled) return
        val stub = NotificationE2E.routingStub(payload)
        val type = stub?.string("type")?.trim()?.takeIf { it.isNotEmpty() }

        val evaluation = try {
            NotificationE2E.evaluate(
                userInfo = payload,
                records = store.keyRecords(),
                knownGatewayIds = store.knownGatewayIds,
                keysProvisioned = store.keysProvisioned,
            )
        } catch (t: Throwable) {
            // A malformed envelope must never crash the delivery: no push is
            // trusted when its check itself fails.
            NotificationE2E.Evaluation.Untrusted(type)
        }

        when (evaluation) {
            is NotificationE2E.Evaluation.Legacy -> {
                // No envelope, from a pairing that never set up encryption:
                // the relay wrote the alert with this phone's preferences.
                val alert = alert(payload)
                val routing = NotificationE2E.plaintextRouting(payload).takeIf { it.isNotEmpty() }
                deliver(
                    type = type,
                    title = alert.first,
                    subtitle = alert.second,
                    body = alert.third,
                    routing = routing,
                    collapseId = collapseId,
                    threadId = threadId(payload),
                )
            }
            is NotificationE2E.Evaluation.Untrusted -> {
                val generic = NotificationCopy.generic(type)
                deliver(
                    type = type,
                    title = generic.title.orEmpty(),
                    subtitle = null,
                    body = generic.body.orEmpty(),
                    routing = null,
                    collapseId = collapseId,
                    threadId = null,
                )
            }
            is NotificationE2E.Evaluation.Verified -> {
                if (!seen.insert(evaluation.envelope.replayKey, "delivered")) {
                    // A second copy: generic and routing nowhere.
                    val generic = NotificationCopy.generic(evaluation.type)
                    deliver(
                        type = evaluation.type,
                        title = generic.title.orEmpty(),
                        subtitle = null,
                        body = generic.body.orEmpty(),
                        routing = null,
                        collapseId = collapseId,
                        threadId = null,
                    )
                    return
                }
                val content = evaluation.content
                val named = NotificationCopy.preview(content)
                val generic = NotificationCopy.generic(evaluation.type, NotificationCopy.botName(content))
                var title = generic.title.orEmpty()
                var subtitle: String? = null
                var body = generic.body.orEmpty()
                if (preferences.showPreviews) {
                    named.title?.let { title = it }
                    named.subtitle?.let { subtitle = it }
                    named.body?.let { body = it }
                } else if (preferences.showChatNames) {
                    val names = NotificationCopy.chatNames(content)
                    names.title?.let { title = it }
                    names.subtitle?.let { subtitle = it }
                }
                deliver(
                    type = evaluation.type,
                    title = title,
                    subtitle = subtitle,
                    body = body,
                    routing = evaluation.routingPayload(),
                    collapseId = collapseId,
                    threadId = threadId(payload),
                )
            }
        }
    }

    /** The relay's alert (title, subtitle, body) for a plaintext push. */
    private fun alert(payload: JsonObject): Triple<String, String?, String> {
        val aps = payload["aps"] as? JsonObject
        val alert = aps?.get("alert") as? JsonObject
        val title = alert?.string("title") ?: "Response ready"
        val subtitle = alert?.string("subtitle")
        val body = alert?.string("body") ?: ""
        return Triple(title, subtitle, body)
    }

    /** The relay's thread token, which stacks and replaces a chat's pushes (`aps.thread-id`). */
    private fun threadId(payload: JsonObject): String? =
        ((payload["aps"] as? JsonObject)?.get("thread-id") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }

    private fun deliver(
        type: String?,
        title: String,
        subtitle: String?,
        body: String,
        routing: JsonObject?,
        collapseId: String?,
        threadId: String?,
    ) {
        // The chat's own push never interrupts the chat already on screen.
        if (routing != null && VisibleChat.matches(
                sessionId = routing.string("session_id"),
                storedSessionId = routing.string("stored_session_id"),
                profile = routing.string("profile"),
            )
        ) {
            return
        }
        val tap = routing?.let { routed ->
            (routed.string("stored_session_id") ?: routed.string("session_id"))?.let { chat ->
                PushTap(sessionId = chat, profile = routed.string("profile"))
            }
        }
        val notificationId = (collapseId ?: threadId ?: type ?: "conduit").hashCode() and 0x7fffffff
        val channel = channelFor(type)
        ensureChannels()

        val intent = Intent(context, app.conduit.android.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            tap?.let {
                putExtra(EXTRA_SESSION_ID, it.sessionId)
                it.profile?.let { profile -> putExtra(EXTRA_PROFILE, profile) }
            }
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(app.conduit.android.R.drawable.ic_stat_conduit)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setWhen(System.currentTimeMillis())
        subtitle?.takeIf { it.isNotBlank() }?.let { builder.setSubText(it) }
        // A chat's pushes stack together and replace each other by the relay's
        // own thread, as iOS threads them by `thread-id`.
        threadId?.let { builder.setGroup(it) }
        try {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        } catch (e: SecurityException) {
            // POST_NOTIFICATIONS wasn't granted: the UI asks for it before
            // notifications are turned on, so there is nobody to tell here.
        }
    }

    /** The channel a push belongs on: what waits on the user interrupts, a reply doesn't. */
    private fun channelFor(type: String?): String = when (type) {
        "approval.needed", "input.needed", "call.requested", "phone.changes", "room.invite" -> CHANNEL_APPROVALS
        else -> CHANNEL_REPLIES
    }

    /** Creates the two channels once; an existing one keeps the person's own settings. */
    private fun ensureChannels() {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_APPROVALS) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_APPROVALS, "Approvals and questions", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Approvals and questions from Hermes wait on you, so they interrupt."
                },
            )
        }
        if (manager.getNotificationChannel(CHANNEL_REPLIES) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_REPLIES, "Replies", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Replies, failures and finished tasks from Hermes."
                },
            )
        }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }

    companion object {
        const val EXTRA_SESSION_ID = "app.conduit.android.push.session_id"
        const val EXTRA_PROFILE = "app.conduit.android.push.profile"

        private const val CHANNEL_APPROVALS = "approvals"
        private const val CHANNEL_REPLIES = "replies"
    }
}
