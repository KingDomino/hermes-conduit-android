package app.conduit.android.push

import app.conduit.android.data.tr
import app.conduit.android.data.trf
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * The words on a Conduit notification, the Android port of iOS
 * `Shared/Notifications/NotificationCopy.swift`.
 *
 * The phone writes the chrome and the host sends the content: the title names
 * what happened ("Approval needed"), from the event type or the host's
 * `title_label`, and the host's own body, chat title (`session_title`) and
 * call details fill in the rest. Strings are the English ones iOS compiles,
 * verbatim.
 */
object NotificationCopy {

    /** What a notification's alert shows; a null part keeps the generic one. */
    data class Preview(val title: String? = null, val subtitle: String? = null, val body: String? = null)

    /** The bot an unnamed main profile is called (iOS `mainBotName`). */
    const val mainBotName = "Hermes"

    /**
     * The private fallback for a notification that shows no content: Show
     * previews off, or a push this phone can't verify. Kept message for
     * message with the relay's generic copy (`genericCopy` in
     * `relay/src/server.mjs`): a change there belongs here too.
     */
    fun generic(type: String?, name: String = mainBotName): Preview {
        val named = name != mainBotName
        return when (type) {
            "approval.needed" -> Preview(
                title = tr("Approval needed"),
                body = if (named) trf("%s is waiting for your approval.", name) else tr("Hermes is waiting for your approval."),
            )
            "input.needed" -> Preview(
                title = tr("Input needed"),
                body = if (named) trf("%s needs your response before it can continue.", name) else tr("Hermes needs your response before it can continue."),
            )
            "turn.failed" -> Preview(title = tr("Turn failed"), body = tr("A Hermes turn could not be completed."))
            "background_task.finished" -> Preview(title = tr("Background task finished"), body = tr("A delegated task has finished."))
            "call.requested" -> Preview(
                title = callTitle(name),
                body = if (named) trf("Tap to talk to %s.", name) else tr("Tap to talk to Hermes."),
            )
            "phone.changes" -> Preview(
                title = if (named) trf("%s has a change for you", name) else tr("Hermes has a change for you"),
                body = tr("Tap to review it in Conduit."),
            )
            "room.invite" -> Preview(title = tr("Room invite"), body = tr("Someone you've linked with invited you to a room."))
            else -> Preview(
                title = tr("Response ready"),
                body = if (named) trf("%s has finished responding.", name) else tr("Hermes has finished responding."),
            )
        }
    }

    /** A call's title, from the bot that calls: "Cortana wants to talk". */
    fun callTitle(name: String): String =
        if (name == mainBotName) tr("Hermes wants to talk") else trf("%s wants to talk", name)

    /**
     * The bot a push is from: its given name, else its profile id capitalized,
     * and Hermes for an unnamed main bot or a push that names no profile.
     */
    fun botName(content: JsonObject): String {
        val id = oneLine(content["profile"])
        if (id.isEmpty()) return mainBotName
        // A name that is only the profile id says nothing more than the id.
        val given = oneLine(content["profile_name"])
        val name = if (given.lowercase() == id.lowercase()) "" else given
        if (name.isNotEmpty()) return name
        return if (id.lowercase() == "default") mainBotName else id.take(1).uppercase() + id.drop(1)
    }

    /**
     * What a verified push shows with Show in notifications on Full previews:
     * nil for a part the generic copy keeps. A push whose decrypted content
     * names a `title_label` gets that label's title, joined with the chat's
     * title when the host sent one; any other title or body is the host's own
     * text. The subtitle names the profile, unless the title already does.
     */
    fun preview(content: JsonObject): Preview {
        val hostTitle = nonEmpty(content["title"])
        val hostBody = nonEmpty(content["body"])
        val label = nonEmpty(content["title_label"])
            ?: return Preview(title = hostTitle, subtitle = profileLine(content, hostTitle), body = hostBody)
        if (label == "room.invite") {
            val title = roomInviteTitle(content["room"]) ?: hostTitle
            return Preview(
                title = title,
                subtitle = profileLine(content, title),
                body = tr("Choose which of your agents join, or decline."),
            )
        }
        // A reply whose notification Hermes wrote: its heading is the title,
        // and the subtitle says which chat.
        if (label == "response.ready") {
            val headline = nonEmpty(content["headline"])
            if (headline != null) {
                val chat = chatTitle(content)
                val subtitle = listOfNotNull(chat, profileLine(content, chat)).joinToString(" · ")
                return Preview(title = headline, subtitle = subtitle.ifEmpty { null }, body = hostBody)
            }
        }
        val title = labelTitle(label, content)
        // Main's label list doesn't know pulse labels; Pulse's table does
        // (iOS NotificationCopy.preview).
        val pulseTitle = if (title == null && label.startsWith("pulse.")) pulseTitle(label, content) else null
        val finalTitle = title ?: pulseTitle ?: hostTitle
        // A call's title names its bot already.
        val subtitle = if (label == "call.requested" && title != null) null else profileLine(content, finalTitle)
        if (label == "call.requested") {
            val call = content["call"] as? JsonObject
            val line = call?.let { callLine(it, botName(content)) }
            return Preview(title = finalTitle, subtitle = subtitle, body = line ?: hostBody)
        }
        if (label.startsWith("pulse.") && (content["private"] as? JsonPrimitive)?.booleanOrNull == true) {
            // A private Pulse push (a birthday, a gift, health or money):
            // the host sent only this line, in English.
            return Preview(title = finalTitle, subtitle = subtitle, body = tr("Pulse has something for you."))
        }
        return Preview(title = finalTitle, subtitle = subtitle, body = hostBody)
    }

    /**
     * What Pulse brings (`pulse.<kind>`), titled by itself: its chat is
     * hidden. A report says how many things it noticed (`count`).
     */
    private fun pulseTitle(label: String, content: JsonObject): String? = when (label) {
        "pulse.noticed" -> {
            val count = (content["count"] as? JsonPrimitive)?.intOrNull
            if (count != null && count > 1) trf("Pulse noticed %d things", count) else tr("Pulse noticed something")
        }
        "pulse.brief" -> tr("Your morning brief")
        "pulse.followup" -> tr("Pulse · Follow-up")
        else -> null
    }

    /**
     * What a verified push shows with Chat names: the chat's title (a reply
     * outside a named chat takes its bot's name instead) and the profile when
     * the title doesn't already say it, and none of Hermes' words, so the body
     * stays the generic one.
     */
    fun chatNames(content: JsonObject): Preview {
        val label = nonEmpty(content["title_label"])
        val title = label?.let { labelTitle(it, content) }
        return Preview(
            title = title,
            subtitle = if (label == "call.requested" && title != null) null else profileLine(content, title),
        )
    }

    /** The title a `title_label` gives, with the chat's title when the host sent one. */
    private fun labelTitle(label: String, content: JsonObject): String? {
        val sessionTitle = chatTitle(content)
        if (label == "response.ready") {
            // A reply outside a named chat is titled by the bot that wrote it,
            // not "Response ready" over its name.
            return sessionTitle ?: replyBotName(content) ?: tr("Response ready")
        }
        val heading = if (label == "call.requested") callTitle(botName(content)) else heading(label)
        return heading?.let { sessionTitle?.let { chat -> "$it · $chat" } ?: it }
    }

    /**
     * The chat's title with where the chat lives (`place`: its scheduled job,
     * its project), so a push says at a glance where it came from: "Conduit ·
     * Fix the login bug".
     */
    fun chatTitle(content: JsonObject): String? {
        val chat = oneLine(content["session_title"]).takeIf { it.isNotEmpty() }
        val place = oneLine(content["place"]).takeIf { it.isNotEmpty() } ?: return chat
        if (chat == null || chat.lowercase() == botName(content).lowercase()) return place
        return if (chat.lowercase().startsWith(place.lowercase())) chat else "$place · $chat"
    }

    /**
     * Which profile the push came from: its bot's name (`profile_name`, unless
     * it is only the id), else its id capitalized, left out for an unnamed
     * default profile and when the title already ends with it.
     */
    fun profileLine(content: JsonObject, title: String?): String? {
        val profile = oneLine(content["profile"]).takeIf { it.isNotEmpty() }
        val given = oneLine(content["profile_name"]).takeIf { it.isNotEmpty() }
        val name = given?.takeIf { it.lowercase() != profile?.lowercase() }
            ?: profile?.takeIf { it.lowercase() != "default" }?.let { it.take(1).uppercase() + it.drop(1) }
            ?: return null
        val shown = oneLine(title).lowercase()
        if (shown == name.lowercase() || shown.endsWith(" · ${name.lowercase()}")) return null
        return name
    }

    /** The bot a push came from, and Hermes for an unnamed main bot. */
    private fun replyBotName(content: JsonObject): String? {
        profileLine(content, null)?.let { return it }
        return if (nonEmpty(content["profile"]) == null) null else mainBotName
    }

    private fun heading(label: String): String? = when (label) {
        "approval.needed" -> tr("Approval needed")
        "input.needed" -> tr("Input needed")
        "turn.failed" -> tr("Turn failed")
        "background_task.finished" -> tr("Task finished")
        else -> null
    }

    /** Who invited you to which room, from the room the host sent. */
    private fun roomInviteTitle(room: JsonElement?): String? {
        val obj = room as? JsonObject ?: return null
        val name = nonEmpty(obj["name"]) ?: return null
        val sender = nonEmpty(obj["from"]) ?: return trf("Someone invited you to %s", name)
        return trf("%s invited you to %s", sender, name)
    }

    /**
     * A call request's line: what Hermes waits on, its reason, else how the job
     * ended (iOS `callLine`, kept in step with the app's own call copy).
     */
    fun callLine(call: JsonObject, name: String = mainBotName): String? {
        val reason = nonEmpty(call["reason"])
        val job = nonEmpty(call["title"])
        val kind = nonEmpty(call["kind"])
        when (kind) {
            "approval" -> return callOutcome(CallWait.Approval, name) + (reason?.let { " $it" } ?: "")
            "question" -> return callOutcome(CallWait.Question, name) + (reason?.let { " $it" } ?: "")
            null -> return null
        }
        if (nonEmpty(call["origin"]) == "alert") return callOutcome(CallWait.Problem, name).let { if (reason != null) "$it $reason" else it }
        if (reason != null) return reason
        return when (kind) {
            "done" -> if (job != null) trf("“%s” finished.", job) else tr("Your job finished.")
            "failed" -> if (job != null) trf("“%s” failed.", job) else tr("Your job failed.")
            "stopped" -> if (job != null) trf("“%s” stopped before finishing.", job) else tr("Your job stopped before finishing.")
            else -> if (job != null) trf("“%s” ended.", job) else tr("Your job ended.")
        }
    }

    enum class CallWait { Approval, Question, Problem }

    /** What a call waits on, said of the bot that calls: "Cortana needs your OK." */
    fun callOutcome(wait: CallWait, name: String): String {
        val named = name != mainBotName
        return when (wait) {
            CallWait.Approval -> if (named) trf("%s needs your OK.", name) else tr("Hermes needs your OK.")
            CallWait.Question -> if (named) trf("%s has a question for you.", name) else tr("Hermes has a question for you.")
            CallWait.Problem -> if (named) trf("%s ran into a problem with your request.", name) else tr("Hermes ran into a problem with your request.")
        }
    }

    /** A name or title on one line: whitespace runs collapsed to one space and the ends trimmed. */
    fun oneLine(value: JsonElement?): String = oneLine((value as? JsonPrimitive)?.contentOrNull)

    /** [oneLine] for a value already read out of the content. */
    fun oneLine(value: String?): String =
        (value ?: "").split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

    private fun nonEmpty(value: JsonElement?): String? {
        val text = (value as? JsonPrimitive)?.contentOrNull ?: return null
        return text.takeIf { it.isNotBlank() }
    }
}
