package app.conduit.android.push

import app.conduit.android.data.tr
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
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
    /** A Reply's words to send once that chat opens (iOS issue 3607); null for a plain tap. */
    val reply: String? = null,
    /** A call from Hermes this phone answered: open the chat's voice conversation too (iOS' answer opens voice). */
    val startVoice: Boolean = false,
    /** That call's notification id, the connection to end when its voice screen closes; null without one. */
    val callId: Int? = null,
    /** The push's type (`response.ready` for a reply), when routing carried one. */
    val type: String? = null,
    /** The durable conversation id the payload explicitly carried (`stored_session_id`/`session_key`). */
    val durableSessionId: String? = null,
    /** The push carried a structured decision to answer. */
    val hasDecision: Boolean = false,
    /** The push carried a call request. */
    val hasCall: Boolean = false,
) {
    /**
     * Whether this tap could be a Pulse reply push (iOS `opensPulseScreen`,
     * PulseFeed.swift): a plain reply tap — no Reply words, no decision, no
     * call. The caller still checks the tap's chat is Pulse's home chat.
     */
    val mightOpenPulseScreen: Boolean
        get() = type == "response.ready" && reply == null && !startVoice && !hasDecision && !hasCall

    /** Whether this tap is a reply from Pulse's own chat, which opens the Pulse screen where it is a card. */
    fun isPulseHomeReply(homeChatId: String?, homeProfile: String?): Boolean {
        if (!mightOpenPulseScreen) return false
        val home = homeChatId?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        if (sessionId != home && durableSessionId != home) return false
        val tapProfile = profile?.trim()?.takeIf { it.isNotEmpty() } ?: return true
        val homeName = homeProfile?.trim()?.takeIf { it.isNotEmpty() } ?: "default"
        return tapProfile.equals(homeName, ignoreCase = true)
    }
}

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
 * A Reply's words held for the chat they belong to, until that chat's screen
 * takes them exactly once. [PushTapBus.consume] may clear the tap before the
 * chat composes, so the words are copied here by AppNav first (iOS hands them
 * to the chat its route opens, issue 3607).
 */
object ChatReplyHandoff {
    private val lock = Any()
    private val _pending = MutableStateFlow<Map<String, String>>(emptyMap())

    /** The words still waiting, by chat (its stored id). */
    val pending: StateFlow<Map<String, String>> = _pending.asStateFlow()

    fun put(sessionId: String, text: String) {
        if (sessionId.isBlank() || text.isBlank()) return
        synchronized(lock) { _pending.value = _pending.value + (sessionId to text) }
    }

    /** Takes the words held for [sessionId], or null when there are none. */
    fun take(sessionId: String): String? = synchronized(lock) {
        val text = _pending.value[sessionId] ?: return null
        _pending.value = _pending.value - sessionId
        text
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
    /** Rings the phone for a verified call from Hermes (Settings > Calls from Hermes). */
    private val incomingCalls by lazy { app.conduit.android.calls.IncomingCalls(context) }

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
                val routingPayload = NotificationE2E.plaintextRouting(payload)
                val routing = routingPayload.takeIf { it.isNotEmpty() }
                // Reject and Review on an approval: a plaintext push never
                // carries the command Approve would need (iOS
                // `NotificationService.swift:52-58`).
                deliver(
                    type = type,
                    title = alert.first,
                    subtitle = alert.second,
                    body = alert.third,
                    routing = routing,
                    collapseId = collapseId,
                    threadId = threadId(payload),
                    category = NotificationActions.category(
                        type = type,
                        decision = routingPayload["decision"] as? JsonObject,
                        verified = false,
                        showsPreviews = false,
                    ),
                    payload = payload,
                )
            }
            is NotificationE2E.Evaluation.Untrusted -> {
                // Generic text, routing nowhere, and no buttons: the same for a
                // replay and a push that doesn't verify.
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
                    // A second copy: generic and routing nowhere, no buttons.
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
                val routing = evaluation.routingPayload()
                // A call from Hermes rings like a phone call when this phone is set to;
                // with ringing off it falls through to the usual "wants to talk" notification.
                if (evaluation.type == "call.requested") {
                    val ring = app.conduit.android.calls.IncomingCalls.ringFor(content, routing, payload, preferences.showPreviews)
                    if (ring != null && incomingCalls.handle(ring)) return
                }
                val decision = content["decision"] as? JsonObject
                // Approve (with the command under the text) or Reject on an
                // approval, where its plugin takes the answer (iOS issue
                // 3548): Approve only for a command Full previews shows.
                var category = NotificationActions.category(
                    type = evaluation.type,
                    decision = decision,
                    verified = true,
                    showsPreviews = preferences.showPreviews,
                )
                if (category == NotificationActions.approvalCategory) {
                    NotificationActions.shownCommand(decision)?.let {
                        body = NotificationActions.body(description = body, command = it.command)
                    }
                }
                // A chat's reply offers Reply (iOS issue 3607): a verified
                // reply that names its chat, outside a group room.
                if (category == null && NotificationActions.offersReply(
                        type = evaluation.type,
                        sessionId = (routing["session_id"] as? JsonPrimitive)?.contentOrNull,
                        roomId = NotificationActions.roomId(routing),
                    )
                ) {
                    category = NotificationActions.replyCategory
                }
                deliver(
                    type = evaluation.type,
                    title = title,
                    subtitle = subtitle,
                    body = body,
                    routing = routing,
                    collapseId = collapseId,
                    threadId = threadId(payload),
                    category = category,
                    payload = payload,
                )
            }
        }
    }

    /** The relay's alert (title, subtitle, body) for a plaintext push. */
    private fun alert(payload: JsonObject): Triple<String, String?, String> {
        val aps = payload["aps"] as? JsonObject
        val alert = aps?.get("alert") as? JsonObject
        val title = alert?.string("title") ?: tr("Response ready")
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
        category: String? = null,
        payload: JsonObject? = null,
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
                PushTap(
                    sessionId = chat,
                    profile = routed.string("profile"),
                    type = routed.string("type"),
                    durableSessionId = routed.string("stored_session_id") ?: routed.string("session_key"),
                    hasDecision = routed["decision"] is JsonObject,
                    hasCall = routed["call"] is JsonObject,
                )
            }
        }
        val notificationId = (collapseId ?: threadId ?: type ?: "conduit").hashCode() and 0x7fffffff
        val channel = channelFor(type)
        ensureChannels()

        val intent = Intent(context, app.conduit.android.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            tap?.let { putPushTap(it) }
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(app.conduit.android.R.drawable.ic_stat_conduit)
            // The app's own picture, as every iOS notification carries it (iOS `AppIcon`).
            .setLargeIcon(largeIcon)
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
        // The buttons an authenticated push earned (iOS `NotificationCategories`):
        // Review opens the same chat a tap does.
        if (payload != null) {
            when (category) {
                NotificationActions.approvalCategory -> {
                    builder.addAction(approvalAction(payload, notificationId, approve = true))
                    builder.addAction(approvalAction(payload, notificationId, approve = false))
                    builder.addAction(
                        NotificationCompat.Action.Builder(
                            app.conduit.android.R.drawable.ic_stat_conduit,
                            NotificationActions.reviewTitle,
                            pendingIntent,
                        ).build(),
                    )
                }
                NotificationActions.rejectOnlyCategory -> {
                    builder.addAction(approvalAction(payload, notificationId, approve = false))
                    builder.addAction(
                        NotificationCompat.Action.Builder(
                            app.conduit.android.R.drawable.ic_stat_conduit,
                            NotificationActions.reviewTitle,
                            pendingIntent,
                        ).build(),
                    )
                }
                NotificationActions.replyCategory -> builder.addAction(replyAction(payload, notificationId))
            }
        }
        try {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        } catch (e: SecurityException) {
            // POST_NOTIFICATIONS wasn't granted: the UI asks for it before
            // notifications are turned on, so there is nobody to tell here.
        }
    }

    /**
     * Approve or Reject, answered in the background by [ApprovalActionReceiver]
     * on the push it came from (iOS answers these in the app delegate).
     */
    private fun approvalAction(payload: JsonObject, notificationId: Int, approve: Boolean): NotificationCompat.Action {
        val intent = Intent(context, ApprovalActionReceiver::class.java).apply {
            putExtra(EXTRA_PAYLOAD, payload.toString())
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            putExtra(ApprovalActionReceiver.EXTRA_APPROVE, approve)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            actionRequestCode(notificationId, if (approve) 1 else 2),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Action.Builder(
            app.conduit.android.R.drawable.ic_stat_conduit,
            if (approve) NotificationActions.approveTitle else NotificationActions.rejectTitle,
            pending,
        )
            // Approve asks for the phone to be unlocked, as iOS
            // `.authenticationRequired` does; [ApprovalActionReceiver] also
            // refuses it on a locked phone below API 31, where the flag is
            // carried but not enforced.
            .setAuthenticationRequired(approve)
            .build()
    }

    /**
     * Reply, whose no-UI [ReplyActivity] takes the words (and the keyboard's
     * dictation) and opens the push's chat with them. Its intent must be
     * mutable, or the system can't put the typed text in it; it names this
     * app's own activity, so nothing else can.
     */
    private fun replyAction(payload: JsonObject, notificationId: Int): NotificationCompat.Action {
        val intent = Intent(context, ReplyActivity::class.java).apply {
            putExtra(EXTRA_PAYLOAD, payload.toString())
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
        }
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val pending = PendingIntent.getActivity(
            context,
            actionRequestCode(notificationId, 3),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or mutable,
        )
        val remoteInput = RemoteInput.Builder(ReplyActivity.RESULT_KEY)
            .setLabel(NotificationActions.replyPlaceholder)
            .build()
        return NotificationCompat.Action.Builder(
            app.conduit.android.R.drawable.ic_stat_conduit,
            NotificationActions.replyTitle,
            pending,
        )
            .addRemoteInput(remoteInput)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .build()
    }

    /** A request code unique to one notification's action, so its intent isn't shared. */
    private fun actionRequestCode(notificationId: Int, action: Int): Int =
        (notificationId * 31 + action) and 0x7fffffff

    /**
     * The notification saying an answer from a notification didn't go (iOS
     * `ApprovalNotifications.notSentRequest`): on the approvals channel, one
     * per chat, whose tap opens that chat as the push's own tap would.
     */
    fun postApprovalNotSent(copy: NotificationActions.NotSent, tap: PushTap?, sessionId: String?) {
        ensureChannels()
        val notificationId = NotificationActions.notSentId(sessionId ?: tap?.sessionId)
        val intent = Intent(context, app.conduit.android.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            tap?.let { putPushTap(it) }
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_APPROVALS)
            .setSmallIcon(app.conduit.android.R.drawable.ic_stat_conduit)
            // The app's own picture, as every iOS notification carries it (iOS `AppIcon`).
            .setLargeIcon(largeIcon)
            .setContentTitle(copy.title)
            .setContentText(copy.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(copy.body))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setWhen(System.currentTimeMillis())
        try {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        } catch (e: SecurityException) {
            // Same as a push without POST_NOTIFICATIONS.
        }
    }

    private val largeIcon by lazy {
        android.graphics.BitmapFactory.decodeResource(context.resources, app.conduit.android.R.drawable.ic_notification_large)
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

    /** What a tap carries into MainActivity: the chat, and the routing words AppNav needs to open Pulse's screen for a Pulse reply. */
    private fun Intent.putPushTap(tap: PushTap) {
        putExtra(EXTRA_SESSION_ID, tap.sessionId)
        tap.profile?.let { putExtra(EXTRA_PROFILE, it) }
        tap.type?.let { putExtra(EXTRA_TYPE, it) }
        tap.durableSessionId?.let { putExtra(EXTRA_DURABLE_SESSION_ID, it) }
        putExtra(EXTRA_HAS_DECISION, tap.hasDecision)
        putExtra(EXTRA_HAS_CALL, tap.hasCall)
    }

    companion object {
        const val EXTRA_SESSION_ID = "app.conduit.android.push.session_id"
        const val EXTRA_PROFILE = "app.conduit.android.push.profile"
        const val EXTRA_TYPE = "app.conduit.android.push.type"
        const val EXTRA_DURABLE_SESSION_ID = "app.conduit.android.push.durable_session_id"
        const val EXTRA_HAS_DECISION = "app.conduit.android.push.has_decision"
        const val EXTRA_HAS_CALL = "app.conduit.android.push.has_call"

        /** The APNs-shaped payload a notification's button re-evaluates. */
        const val EXTRA_PAYLOAD = "app.conduit.android.push.payload"

        /** The notification the button was pressed on, so it can be cancelled. */
        const val EXTRA_NOTIFICATION_ID = "app.conduit.android.push.notification_id"

        private const val CHANNEL_APPROVALS = "approvals"
        private const val CHANNEL_REPLIES = "replies"
    }
}
