package app.conduit.android.data

import app.conduit.android.data.tr
import app.conduit.android.data.trf

/** One hand-off item of a bot's work (the slice of iOS `BotWorkItem` the status reads). */
data class BotWorkItem(
    val kind: Kind,
    val isClosed: Boolean = false,
    val status: String = "",
    val otherBot: String = "",
) {
    enum class Kind { AskIn, AskOut, Other }
}

/** A bot's work as the plugin reports it (the slice of iOS `BotWorkSnapshot` the status reads). */
data class BotWorkSnapshot(
    val isOn: Boolean = false,
    val needsYouCount: Int = 0,
    val workingCount: Int = 0,
    val botChatAgentCount: Int = 0,
    val items: List<BotWorkItem> = emptyList(),
    /** Every workstream's chat, so the bot's chats count leaves them out (iOS `BotWorkSnapshot.sessionIDs`). */
    val workstreamSessionIds: Set<String> = emptySet(),
)

/** What a bot's chats do apart from its workstreams (iOS `BotLiveChats`). */
data class BotLiveChats(
    /** Chats waiting on the person. */
    val waiting: Int = 0,
    /** Chats with a turn running. */
    val working: Int = 0,
    /** The step a running reply is on, when the plugin notes steps. */
    val step: String? = null,
)

/**
 * The line a portrait's pill says about a bot (iOS `BotPortraitStatus`,
 * V2BotsHome.swift:1206). Its work comes from the plugin's workstreams, which
 * this port does not read yet, so on Android the pill shows what the roster
 * and the rooms alone can say until that feed lands.
 */
sealed interface BotPortraitStatus {
    data class NeedsYou(val count: Int) : BotPortraitStatus

    /** Answering another bot's ask (an open ask_in), by that bot's name. */
    data class Helping(val name: String) : BotPortraitStatus

    data class Working(val count: Int) : BotPortraitStatus

    /** Background agents the Bot Chat itself started, still running. */
    data class Agents(val count: Int) : BotPortraitStatus

    /** Talking in group rooms now, by room name, talked in last first. */
    data class InRooms(val rooms: List<String>) : BotPortraitStatus

    /** Its own ask to another bot is unanswered (an ask_out waiting). */
    data class WaitingOn(val name: String) : BotPortraitStatus

    /** A chat of its replying, its Bot Chat's own turn included: not a workstream. */
    data class Replying(val step: String? = null) : BotPortraitStatus

    data object Idle : BotPortraitStatus

    /** The pill's words; idle says nothing (the portrait's still ring says it). */
    val title: String
        get() = when (this) {
            is NeedsYou -> trf("%s needs you", count)
            is Helping -> trf("Helping %s", name)
            is Working -> trf("%s working", count)
            is Agents -> trf("%s agents running", count)
            is InRooms -> if (rooms.size == 1) trf("In %s", rooms[0]) else trf("In %s rooms", rooms.size)
            is WaitingOn -> trf("Waiting on %s", name)
            is Replying -> step ?: tr("Replying")
            Idle -> ""
        }

    /** Which color family the pill is drawn in. */
    val tone: Tone
        get() = when (this) {
            is NeedsYou -> Tone.Orange
            is Working, is Replying -> Tone.Blue
            is Helping, is Agents, is InRooms -> Tone.Accent
            is WaitingOn, Idle -> Tone.Secondary
        }

    enum class Tone { Orange, Blue, Accent, Secondary }

    companion object {
        /**
         * What needs the user first, then helping another bot, its own work,
         * the Bot Chat's own background agents, talking in a room, its chats'
         * running turns, and waiting on another bot.
         */
        fun of(snapshot: BotWorkSnapshot?, talkingIn: List<String> = emptyList(), chats: BotLiveChats? = null): BotPortraitStatus {
            val quiet: BotPortraitStatus = if (talkingIn.isEmpty()) Idle else InRooms(talkingIn)
            val live = chats ?: BotLiveChats()
            val work = snapshot?.takeIf { it.isOn }
            val needsYou = (work?.needsYouCount ?: 0) + live.waiting
            if (needsYou > 0) return NeedsYou(needsYou)
            work?.items?.firstOrNull {
                it.kind == BotWorkItem.Kind.AskIn && !it.isClosed &&
                    it.status in setOf("starting", "running") && it.otherBot.isNotEmpty()
            }?.let { return Helping(it.otherBot) }
            // Its workstreams only: its chats replying aren't work running.
            if (work != null && work.workingCount > 0) return Working(work.workingCount)
            val agents = snapshot?.botChatAgentCount ?: 0
            if (agents > 0) return Agents(agents)
            if (talkingIn.isNotEmpty()) return quiet
            if (live.working > 0) return Replying(live.step)
            if (work == null) return quiet
            work.items.firstOrNull {
                it.kind == BotWorkItem.Kind.AskOut && !it.isClosed && it.status == "waiting" && it.otherBot.isNotEmpty()
            }?.let { return WaitingOn(it.otherBot) }
            return quiet
        }
    }
}
