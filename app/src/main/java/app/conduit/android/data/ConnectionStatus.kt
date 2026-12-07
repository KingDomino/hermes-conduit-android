package app.conduit.android.data

import app.conduit.android.net.SocketState

/**
 * The first retries after a drop that still read as reconnecting, before the
 * status says the gateway is likely down: iOS `quietReconnectAttempts`
 * (AppState+Connection.swift:32).
 */
const val QUIET_RECONNECT_ATTEMPTS = 3

/**
 * The first seconds back on screen: a reconnect that lands inside them
 * doesn't show over the saved chat. iOS `quietReturnWindow`
 * (AppState+Lifecycle.swift:141).
 */
const val QUIET_RETURN_WINDOW_MS = 10_000L

/**
 * What the chat header's dot and ⋯ menu say about the socket, after iOS's
 * `ConnectionStatusIndicator` (RootView.swift:1021-1060) and the conversation
 * menu's dot and status word (V2ConversationScreen.swift:1287-1296):
 *
 * - [connected]: the socket is open — green, "Connected";
 * - [recovering]: connecting now, or between the first quiet retries —
 *   orange, "Reconnecting…" (`isRecoveringConnection`, AppState+Connection.swift:25);
 * - [hidesBriefReconnect]: just back in the app and reconnecting — the dot
 *   stays grey and the words wait (`hidesBriefReconnect`, :87);
 * - neither: red, "Disconnected".
 */
data class ConnectionStatus(
    val connected: Boolean = false,
    val recovering: Boolean = false,
    val hidesBriefReconnect: Boolean = false,
)

/**
 * The status for one connection state. Pure, so the rules are testable apart
 * from the socket: iOS `isConnected`, `isRecoveringConnection`
 * (AppState+Connection.swift:25-32) and `hidesBriefReconnect` (:87-89).
 */
fun connectionStatus(
    socket: SocketState,
    signedIn: Boolean,
    manualClose: Boolean,
    networkPathUsable: Boolean,
    reconnectAttempts: Int,
    returningQuietly: Boolean,
): ConnectionStatus {
    val connected = socket == SocketState.Open
    // `isConnecting || (networkPathUsable && !isConnected && connection != nil
    //   && turnState == .reconnecting && reconnectAttempts < quietReconnectAttempts)`:
    // this app's turn state is "signed in, closing/reopening the socket".
    val recovering = socket == SocketState.Connecting ||
        (networkPathUsable && !connected && signedIn && !manualClose &&
            reconnectAttempts < QUIET_RECONNECT_ATTEMPTS)
    return ConnectionStatus(
        connected = connected,
        recovering = recovering,
        hidesBriefReconnect = returningQuietly && networkPathUsable && recovering,
    )
}
