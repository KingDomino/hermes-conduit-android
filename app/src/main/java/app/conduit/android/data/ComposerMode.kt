package app.conduit.android.data

import app.conduit.android.data.tr

/**
 * Profile-scoped Hermes setting (`display.busy_input_mode`), copied from iOS
 * `BusyInputMode` (`Conduit/Models/Models.swift:1758`). A typed message while
 * a turn runs goes by this mode; unset or unknown is Interrupt, as Hermes
 * reads it (`BusyInputMode.fromGatewayValue`, Models.swift:1796).
 */
enum class BusyInputMode {
    Steer,
    Interrupt,
    Queue,
    ;

    /** The composer action a typed message takes in this mode. */
    val composerAction: ComposerAction
        get() = when (this) {
            Steer -> ComposerAction.Steer
            Interrupt -> ComposerAction.Interrupt
            Queue -> ComposerAction.Queue
        }

    /** iOS `BusyInputMode.title` (Models.swift:1772). */
    val title: String
        get() = when (this) {
            Steer -> tr("Steer")
            Interrupt -> tr("Interrupt")
            Queue -> tr("Queue")
        }

    companion object {
        /** iOS `BusyInputMode.fromGatewayValue` (Models.swift:1796). */
        fun fromGatewayValue(value: String?): BusyInputMode =
            when (value?.trim()?.lowercase()) {
                "steer" -> Steer
                "queue" -> Queue
                else -> Interrupt
            }
    }
}

/**
 * What the composer's one action button does right now, copied from iOS
 * `ComposerAction` (`Conduit/Models/Models.swift:1672`).
 */
enum class ComposerAction {
    Unavailable,
    Send,
    Stop,
    Steer,
    Interrupt,
    Queue,
}

/**
 * iOS `TurnState.composerAction` (`Models.swift:1646`): idle with words is
 * Send, a running turn with none is Stop, a running turn with words takes the
 * profile's busy mode.
 */
fun composerAction(hasText: Boolean, busy: Boolean, busyInputMode: BusyInputMode): ComposerAction =
    if (busy) {
        if (hasText) busyInputMode.composerAction else ComposerAction.Stop
    } else {
        if (hasText) ComposerAction.Send else ComposerAction.Unavailable
    }

/**
 * One other way to send the typed message, offered by touch and hold on the
 * action button (iOS `ComposerSendChoice`, Models.swift:1692).
 */
sealed interface ComposerSendChoice {
    /** A busy mode other than the one the tap uses. */
    data class Mode(val mode: BusyInputMode) : ComposerSendChoice

    /** `/background`: a separate agent takes the message. */
    data object Background : ComposerSendChoice

    /** `/btw`: a side question over a snapshot of the chat. */
    data object Btw : ComposerSendChoice

    val title: String
        get() = when (this) {
            is Mode -> mode.title
            Background -> tr("Background")
            Btw -> tr("Side question")
        }

    /** The slash command this choice sends the message as, or null for a mode. */
    val slashCommand: String?
        get() = when (this) {
            is Mode -> null
            Background -> "background"
            Btw -> "btw"
        }
}

/**
 * What touch and hold offers for this message only: the busy modes the tap
 * doesn't use, then the side agents, in iOS menu order
 * (`ComposerSendChoice.choices`, Models.swift:1745). None for attachments or
 * a slash command: the tap already does, or the words run as typed.
 */
fun composerSendChoices(action: ComposerAction, isSlashCommand: Boolean = false): List<ComposerSendChoice> {
    if (isSlashCommand) return emptyList()
    return when (action) {
        ComposerAction.Send -> listOf(ComposerSendChoice.Background, ComposerSendChoice.Btw)
        ComposerAction.Steer, ComposerAction.Interrupt, ComposerAction.Queue -> {
            val busyModes = listOf(BusyInputMode.Steer, BusyInputMode.Queue, BusyInputMode.Interrupt)
                .filter { it.composerAction != action }
                .map { ComposerSendChoice.Mode(it) }
            busyModes + listOf(ComposerSendChoice.Background, ComposerSendChoice.Btw)
        }
        ComposerAction.Stop, ComposerAction.Unavailable -> emptyList()
    }
}
