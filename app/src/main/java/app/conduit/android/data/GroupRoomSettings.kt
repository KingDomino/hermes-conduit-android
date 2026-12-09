package app.conduit.android.data

import app.conduit.android.proto.GroupEvent
import app.conduit.android.proto.GroupMember
import app.conduit.android.proto.GroupRoomContext
import app.conduit.android.proto.GroupRouting
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** A discussion paused at its turn limit, and the grant the next Continue takes. */
data class GroupPause(val discussionEventId: String, val grant: Int)

/**
 * Room settings and turn-limit logic (iOS `GroupRoomSettingsSheet`,
 * `GroupRoomContext`, `GroupRoomTurns.continuablePauses`, `roomActivityOutcome`,
 * `GroupSystemEventCaption`). Pure Kotlin: tests run on the JVM.
 */
object GroupRoomSettings {

    /** The settings as the host keeps them: the purpose on one line, the notes trimmed, no lead unless the room has one. */
    fun normalized(c: GroupRoomContext): GroupRoomContext = GroupRoomContext(
        purpose = c.purpose.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" "),
        notes = c.notes.trim(),
        routing = c.routing,
        leadMemberId = if (c.routing == GroupRouting.Lead) c.leadMemberId else "",
        newerRouting = c.newerRouting,
    )

    fun purposeTooLong(c: GroupRoomContext) = c.purpose.length > GroupRoomContext.MAX_PURPOSE_CHARACTERS
    fun notesTooLong(c: GroupRoomContext) = c.notes.trim().toByteArray(Charsets.UTF_8).size > GroupRoomContext.MAX_NOTES_BYTES

    fun memberWithId(id: String, members: List<GroupMember>): GroupMember? =
        members.firstOrNull { !it.memberId.isNullOrEmpty() && it.memberId.equals(id, ignoreCase = true) }

    /**
     * The modes to offer: the host's known ones, or just Everyone when the
     * room runs on a mode newer than this app and the host lists no other.
     */
    fun modes(hostModes: List<String>?, original: GroupRoomContext): List<GroupRouting> {
        val known = hostModes.orEmpty().mapNotNull { GroupRouting.fromWire(it) }
        return if (known.isEmpty() && original.newerRouting.isNotEmpty()) listOf(GroupRouting.Everyone) else known
    }

    fun canSave(draft: GroupRoomContext, original: GroupRoomContext, members: List<GroupMember>, saving: Boolean): Boolean =
        !saving && !purposeTooLong(draft) && !notesTooLong(draft) &&
            (draft.routing != GroupRouting.Lead || memberWithId(draft.leadMemberId, members) != null) &&
            normalized(draft) != original

    /**
     * Routing goes along only where the host routes and the save changes it,
     * so a mode this client predates survives a purpose or notes edit.
     */
    fun includesRouting(draft: GroupRoomContext, original: GroupRoomContext?, offersRouting: Boolean): Boolean {
        if (!offersRouting) return false
        if (original == null) return true
        return original.routing != draft.routing || original.leadMemberId != draft.leadMemberId ||
            original.newerRouting != draft.newerRouting
    }

    /** Selecting a mode: a lead starts as the first member until one is picked (as Desktop does). */
    fun withMode(draft: GroupRoomContext, mode: GroupRouting, members: List<GroupMember>): GroupRoomContext {
        val lead = if (mode == GroupRouting.Lead) {
            if (memberWithId(draft.leadMemberId, members) != null) draft.leadMemberId
            else members.firstOrNull()?.memberId.orEmpty()
        } else ""
        return draft.copy(routing = mode, leadMemberId = lead, newerRouting = "")
    }

    // MARK: Turn limit

    enum class Outcome { Settled, Bounded, Other }

    fun outcome(event: GroupEvent): Outcome = when ((event.payload["status"] as? JsonPrimitive)?.contentOrNull) {
        "settled" -> Outcome.Settled
        "bounded" -> Outcome.Bounded
        else -> Outcome.Other
    }

    private fun str(event: GroupEvent, key: String) = (event.payload[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    /**
     * The `room.activity` events (bounded) whose discussion is paused at its
     * cap and may be continued, by event id (iOS `continuablePauses`). A Stop
     * after the discussion's message, a newer message in its thread after the
     * cap, or a Continue after it ends the pause.
     */
    fun continuablePauses(events: List<GroupEvent>, complete: Boolean = false): Map<String, GroupPause> {
        val latest = linkedMapOf<String, GroupEvent>()
        val grants = mutableMapOf<String, Int>()
        for (e in events) {
            val d = str(e, "discussion_event_id") ?: continue
            if (e.kind == "room.continued") {
                grants[d] = (grants[d] ?: 0) + 1
                latest.remove(d)
            } else if (e.kind == "room.activity") {
                latest[d] = e
            }
        }
        val out = linkedMapOf<String, GroupPause>()
        for ((d, bounded) in latest) {
            if (outcome(bounded) != Outcome.Bounded) continue
            val sourceSeq = events.firstOrNull { it.eventId == d }?.seq ?: (if (complete) bounded.seq else null) ?: continue
            val thread = bounded.threadId
            val ended = events.any { e ->
                (e.kind == "room.stop_requested" && e.seq > sourceSeq) ||
                    (e.seq > bounded.seq && e.isUserMessage && e.threadId == thread)
            }
            if (!ended) out[bounded.id] = GroupPause(d, (grants[d] ?: 0) + 1)
        }
        return out
    }

    /** Pauses the host still lets Continue reopen: `max_continues` is set and the next grant is within it. */
    fun continuable(events: List<GroupEvent>, maxContinues: Int?, complete: Boolean = false): Map<String, GroupPause> {
        if (maxContinues == null || maxContinues <= 0) return emptyMap()
        return continuablePauses(events, complete).filterValues { it.grant <= maxContinues }
    }

    // MARK: Captions

    /** Whether a room event earns a caption line: bookkeeping (settled activity, per-turn kinds) does not. */
    fun isCaptionKind(event: GroupEvent): Boolean = when (event.kind) {
        "room.renamed", "room.members_changed", "room.disbanded", "room.stop_requested", "room.context_set",
        "room.continued", "room.assignment", "room.routed" -> true
        "room.activity" -> outcome(event) != Outcome.Settled
        else -> false
    }

    private fun names(members: List<GroupMember>): String = members.map { it.label }.joinToString(", ")

    private fun memberIds(event: GroupEvent, members: List<GroupMember>): List<GroupMember> {
        val ids = (event.payload["member_ids"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
        return ids.mapNotNull { id -> memberWithId(id, members) }
    }

    /** The caption words for a room event (iOS strings). */
    fun caption(event: GroupEvent, members: List<GroupMember>): String = when (event.kind) {
        "room.renamed" -> tr("The room was renamed.")
        "room.members_changed" -> tr("The room's members changed.")
        "room.disbanded" -> tr("This room was disbanded.")
        "room.stop_requested" -> tr("Stop requested.")
        "room.context_set" -> tr("The room's settings changed.")
        "room.continued" -> tr("The conversation continued.")
        "room.assignment" -> {
            val leadId = str(event, "lead_member_id")
            val lead = leadId?.let { memberWithId(it, members) }?.label ?: tr("The lead")
            val picked = memberIds(event, members)
            val keptIt = picked.size == 1 && leadId != null && picked[0].memberId.equals(leadId, ignoreCase = true)
            val fallback = (event.payload["fallback"] as? JsonPrimitive)?.booleanOrNull == true
            if (fallback || picked.isEmpty() || keptIt) trf("%s is taking this.", lead)
            else trf("%s gave this to %s.", lead, names(picked))
        }
        "room.routed" -> {
            val fallback = (event.payload["fallback"] as? JsonPrimitive)?.booleanOrNull == true
            val everyone = (event.payload["everyone"] as? JsonPrimitive)?.booleanOrNull == true
            val picked = memberIds(event, members)
            when {
                fallback -> tr("Couldn't choose who answers, so everyone will.")
                everyone || picked.isEmpty() -> tr("Assigned to everyone.")
                else -> trf("Assigned to %s.", names(picked))
            }
        }
        "room.activity" -> when (outcome(event)) {
            Outcome.Bounded -> tr("The conversation reached its turn limit.")
            else -> tr("Room updated.")
        }
        else -> tr("Room updated.")
    }

    /** The settings-sheet words for a mode (iOS `modeTitle`, `modeCaption`). */
    fun modeTitle(mode: GroupRouting): String = when (mode) {
        GroupRouting.Everyone -> tr("Everyone answers")
        GroupRouting.Lead -> tr("A lead picks who answers")
        GroupRouting.Auto -> tr("Pick who answers automatically")
    }

    fun modeCaption(draft: GroupRoomContext): String = when {
        draft.newerRouting.isNotEmpty() -> tr("This room answers in a way set in a newer app. It stays that way unless you pick another.")
        draft.routing == GroupRouting.Everyone -> tr("Every member gets a turn on a message that names nobody.")
        draft.routing == GroupRouting.Lead ->
            tr("The lead picks who takes a message that names nobody. @mentions and @everyone still go straight to those members.")
        else -> tr("A quick model call picks who a message is for. @mentions still go straight to the members you name.")
    }
}
