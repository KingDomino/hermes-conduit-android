package app.conduit.android.data

import app.conduit.android.net.SocketState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The chat's connection status, after iOS's `ConnectionStatusIndicator`
 * (RootView.swift:1021-1060), the ⋯ menu's dot and word
 * (V2ConversationScreen.swift:1287-1296), and the quiet return window
 * (`hidesBriefReconnect`, AppState+Connection.swift:87-89).
 */
class ConnectionStatusTest {

    private fun status(
        socket: SocketState = SocketState.Closed,
        signedIn: Boolean = true,
        manualClose: Boolean = false,
        networkPathUsable: Boolean = true,
        reconnectAttempts: Int = 0,
        returningQuietly: Boolean = false,
    ) = connectionStatus(
        socket = socket,
        signedIn = signedIn,
        manualClose = manualClose,
        networkPathUsable = networkPathUsable,
        reconnectAttempts = reconnectAttempts,
        returningQuietly = returningQuietly,
    )

    @Test
    fun `an open socket is connected`() {
        val s = status(socket = SocketState.Open)
        assertTrue("green dot, Connected", s.connected)
        assertFalse(s.recovering)
        assertFalse(s.hidesBriefReconnect)
    }

    @Test
    fun `a socket connecting again is recovering`() {
        val s = status(socket = SocketState.Connecting)
        assertFalse(s.connected)
        assertTrue("orange dot, Reconnecting…", s.recovering)
    }

    @Test
    fun `the first quiet retries still read as reconnecting`() {
        // iOS counts a reconnect cycle when it runs and keeps the word
        // "Reconnecting…" for the first three (AppState+Connection.swift:25-32).
        assertTrue(status(reconnectAttempts = 0).recovering)
        assertTrue(status(reconnectAttempts = 1).recovering)
        assertTrue(status(reconnectAttempts = 2).recovering)
    }

    @Test
    fun `after three failed retries the status says disconnected`() {
        val s = status(reconnectAttempts = 3)
        assertFalse(s.connected)
        assertFalse("red dot, Disconnected", s.recovering)
    }

    @Test
    fun `without a network the status says disconnected at once`() {
        // iOS `isRecoveringConnection` needs `networkPathUsable`
        // (AppState+Connection.swift:26-28): no attempt can work.
        assertFalse(status(networkPathUsable = false).recovering)
    }

    @Test
    fun `connecting without a network still reads as recovering`() {
        // `isConnecting || …`: an upgrade in flight is reconnecting whatever
        // the path says (:26-28).
        assertTrue(status(socket = SocketState.Connecting, networkPathUsable = false).recovering)
    }

    @Test
    fun `a socket nobody is reconnecting is not recovering`() {
        assertFalse(status(signedIn = false).recovering)
        assertFalse(status(manualClose = true).recovering)
    }

    @Test
    fun `a reconnect back in the app is kept quiet`() {
        val s = status(returningQuietly = true)
        assertTrue(s.recovering)
        assertTrue("the dot goes grey and the words wait", s.hidesBriefReconnect)
    }

    @Test
    fun `without a network a quiet return hides nothing`() {
        // `hidesBriefReconnect` is `isReturningQuietly && networkPathUsable &&
        // isRecoveringConnection` (AppState+Connection.swift:85-89).
        assertFalse(status(returningQuietly = true, networkPathUsable = false).hidesBriefReconnect)
    }

    @Test
    fun `a quiet return window over a connected socket hides nothing`() {
        assertFalse(status(socket = SocketState.Open, returningQuietly = true).hidesBriefReconnect)
    }
}
