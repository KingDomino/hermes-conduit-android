package app.conduit.android.voice.live

/**
 * What a Local Live call does with a pending background-job notice. Ported from iOS
 * `Conduit/Voice/LocalLive/LocalLiveNoticeRoute.swift`.
 *
 * A call has two shapes, and what a finished background job's news is worth differs between them.
 * An agent call (Live > Local) has the host's fast model on the front: a job's result is news it
 * hasn't heard, and the call says it as one of its own turns, as Gemini, GPT and Grok Live do. A call
 * that hands each utterance to Hermes (`hermes_turns`) drops it instead: Hermes' reply is already the
 * call's own turn, so a notice would be said a second time.
 *
 * Only the Hermes-turns shape runs here yet (agent mode is not ported), so [forCall] always decides
 * on the connection's own mode and [LocalLiveNoticeHandling.DeliverAsUpdate] is kept for that mode.
 */
enum class LocalLiveNoticeHandling {
    /** The call says the notice as a turn of its own (an agent call). */
    DeliverAsUpdate,

    /** The call drops the notice: Hermes' own reply is already the turn. */
    Drop;

    companion object {
        /**
         * What this call does with a notice now.
         *
         * Once the connection is ready, it is the only thing that decides: a call that switched modes
         * mid-conversation keeps the mode it connected with until it reconnects, and its notice must
         * not go into the other shape. Before that — nothing connected, permission pending, the
         * handshake — agent mode is what the connection that arrives will be, so the notice is queued
         * rather than spent: the controller holds it until the session is ready and redelivers it
         * there. Holding everything not yet ready would be wrong the other way: a ready Classic call
         * sends a text turn, and Classic would turn the notice into a second Hermes turn.
         *
         * @param runsAgentTurns the live connection's own mode; false both for a Hermes-turns call and
         * before a session exists.
         * @param sessionIsReady whether that connection can take a send yet (the session's own
         * snapshot, never the setting).
         * @param configuredAgent what Settings picks for the next connection.
         */
        fun forCall(runsAgentTurns: Boolean, sessionIsReady: Boolean, configuredAgent: Boolean): LocalLiveNoticeHandling {
            if (!sessionIsReady) return if (configuredAgent) DeliverAsUpdate else Drop
            return if (runsAgentTurns) DeliverAsUpdate else Drop
        }
    }
}
