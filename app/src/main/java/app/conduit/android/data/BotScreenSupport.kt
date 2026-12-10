package app.conduit.android.data

import app.conduit.android.net.RpcError

/**
 * Which bots' hosts can have a screen, as last read (iOS `BotScreenSupport`,
 * BotScreen.swift:942-990): a `display.status` answer says whether the host
 * can, a Hermes without `display.*` says no, and any other failure is not
 * known yet, so the entry stays hidden and the read is tried again.
 */
object BotScreenSupport {
    /** What one `display.status` read came to. */
    sealed interface Outcome {
        /** The host answered: its screen exists, or it can't have one. */
        data class Answered(val supported: Boolean) : Outcome

        /** The answer couldn't be read: not a no, read again next time. */
        data object Unreadable : Outcome

        /** The read failed: read again shortly. */
        data object Retryable : Outcome
    }

    fun of(status: BotScreenStatus?): Outcome =
        if (status == null) Outcome.Unreadable else Outcome.Answered(status.isSupported)

    fun of(error: Throwable): Outcome = when {
        error is RpcError && error.code == BotScreenApi.METHOD_NOT_FOUND -> Outcome.Answered(false)
        else -> Outcome.Retryable
    }
}
