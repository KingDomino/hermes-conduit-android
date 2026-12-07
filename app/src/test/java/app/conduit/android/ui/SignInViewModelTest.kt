package app.conduit.android.ui

import app.conduit.android.data.ChatIds
import app.conduit.android.data.Credentials
import app.conduit.android.data.InMemoryCredentialStore
import app.conduit.android.data.Resumed
import app.conduit.android.net.AuthMode
import app.conduit.android.net.AuthError
import app.conduit.android.net.SocketState
import app.conduit.android.proto.Approval
import app.conduit.android.proto.SessionSummary
import app.conduit.android.proto.StreamEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SignInViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() { Dispatchers.setMain(dispatcher) }
    @After fun tearDown() { Dispatchers.resetMain() }

    // --- insecure warning rule ---

    @Test
    fun `public http host triggers insecure warning`() {
        val vm = newVm()
        vm.onUrlChange("http://203.0.113.5")
        assertTrue(vm.state.value.insecureWarning)
    }

    @Test
    fun `private and tailscale and localhost and https hosts do not warn`() {
        val safe = listOf(
            "http://100.64.1.2",       // Tailscale CGNAT 100.64/10
            "http://100.127.255.254",  // edge of 100.64/10
            "http://192.168.1.4",
            "http://192.168.0.1",
            "http://10.0.0.5",
            "http://10.255.255.255",
            "http://172.16.0.1",
            "http://172.31.255.254",
            "http://127.0.0.1",
            "http://127.5.5.5",        // 127/8
            "http://localhost",
            "http://localhost:9119",
            "http://foo.ts.net",
            "http://foo.bar.ts.net",
            "https://example.com",     // any https
            "https://203.0.113.5",
        )
        for (url in safe) {
            val vm = newVm()
            vm.onUrlChange(url)
            assertFalse("expected no warning for $url", vm.state.value.insecureWarning)
        }
    }

    @Test
    fun `boundary hosts outside private ranges still warn`() {
        val unsafe = listOf(
            "http://203.0.113.5",
            "http://100.63.0.1",   // just below 100.64/10
            "http://100.128.0.1",  // just above 100.64/10
            "http://172.15.0.1",   // just below 172.16/12
            "http://172.32.0.1",   // just above 172.16/12
            "http://11.0.0.1",
            "http://example.com",
        )
        for (url in unsafe) {
            val vm = newVm()
            vm.onUrlChange(url)
            assertTrue("expected warning for $url", vm.state.value.insecureWarning)
        }
    }

    // --- AuthError message mapping ---

    @Test
    fun `BadCredentials maps to wrong username or password`() {
        assertEquals("Wrong username or password.", SignInViewModel.messageFor(AuthError.BadCredentials))
    }

    @Test
    fun `RateLimited maps to too many attempts`() {
        assertEquals("Too many attempts. Try again shortly.", SignInViewModel.messageFor(AuthError.RateLimited))
    }

    @Test
    fun `NotHermes maps to not a hermes dashboard`() {
        assertEquals("That address isn't a Hermes dashboard.", SignInViewModel.messageFor(AuthError.NotHermes))
    }

    @Test
    fun `BadCredentials surfaces message on sign-in and does not sign in`() = runTest {
        val conn = FakeConnection(signInError = AuthError.BadCredentials)
        val auth = FakeAuthSource(authRequired = true, password = true)
        val vm = SignInViewModel(conn, auth)

        vm.onUrlChange("http://100.64.1.2:9119")
        vm.checkUrl(); advanceUntilIdle()
        assertEquals(SignInStep.Password, vm.state.value.step)

        vm.onUsernameChange("user"); vm.onPasswordChange("nope")
        vm.signInWithPassword(); advanceUntilIdle()

        assertEquals("Wrong username or password.", vm.state.value.error)
        assertFalse(vm.state.value.signedIn)
    }

    @Test
    fun `RateLimited surfaces message`() = runTest {
        val conn = FakeConnection(signInError = AuthError.RateLimited)
        val vm = SignInViewModel(conn, FakeAuthSource(authRequired = true, password = false))
        vm.onUrlChange("https://dash.example"); vm.checkUrl(); advanceUntilIdle()  // -> Token
        vm.onTokenChange("tok"); vm.signInWithToken(); advanceUntilIdle()
        assertEquals("Too many attempts. Try again shortly.", vm.state.value.error)
    }

    @Test
    fun `NotHermes surfaces message`() = runTest {
        val conn = FakeConnection()
        val auth = FakeAuthSource(statusThrows = AuthError.NotHermes)
        val vm = SignInViewModel(conn, auth)
        vm.onUrlChange("https://not-hermes.example"); vm.checkUrl(); advanceUntilIdle()
        assertEquals("That address isn't a Hermes dashboard.", vm.state.value.error)
    }

    // --- three modes ---

    @Test
    fun `loopback auth_required false connects with mode null`() = runTest {
        val conn = FakeConnection()
        val vm = SignInViewModel(conn, FakeAuthSource(authRequired = false))
        vm.onUrlChange("http://127.0.0.1:9119"); vm.checkUrl(); advanceUntilIdle()
        assertTrue(vm.state.value.signedIn)
        assertNull(conn.lastCredentials!!.mode)   // mode = null (loopback token)
        assertNull(vm.state.value.error)
    }

    @Test
    fun `auth_required true plus needsPassword shows username password`() = runTest {
        val conn = FakeConnection()
        val vm = SignInViewModel(conn, FakeAuthSource(authRequired = true, password = true))
        vm.onUrlChange("https://dash.example"); vm.checkUrl(); advanceUntilIdle()
        assertEquals(SignInStep.Password, vm.state.value.step)
    }

    @Test
    fun `auth_required true without password shows session token`() = runTest {
        val conn = FakeConnection()
        val vm = SignInViewModel(conn, FakeAuthSource(authRequired = true, password = false))
        vm.onUrlChange("https://dash.example"); vm.checkUrl(); advanceUntilIdle()
        assertEquals(SignInStep.Token, vm.state.value.step)
    }

    // --- the saved dashboard (iOS SavedDashboard / Sign Out) ---

    @Test
    fun `sign out keeps the address and username, but not the password`() {
        val store = InMemoryCredentialStore().apply {
            save(Credentials("https://dash.example", AuthMode.Password("owner", "secret")))
            clear() // Connection.signOut
        }
        val vm = SignInViewModel(FakeConnection(), FakeAuthSource(), store)

        assertEquals("https://dash.example", vm.state.value.url)
        assertEquals("owner", vm.state.value.username)
        assertEquals("", vm.state.value.password)
        assertTrue(vm.state.value.hasRememberedDashboard)
        assertNull(store.load())
    }

    @Test
    fun `sent back to sign-in still has the saved password and token to use`() {
        val store = InMemoryCredentialStore().apply {
            save(Credentials("https://dash.example", AuthMode.Password("owner", "secret")))
        }
        val vm = SignInViewModel(FakeConnection(), FakeAuthSource(), store)
        assertEquals("secret", vm.state.value.password)

        val tokenStore = InMemoryCredentialStore().apply {
            save(Credentials("https://dash.example", AuthMode.Token("tok")))
        }
        val tokenVm = SignInViewModel(FakeConnection(), FakeAuthSource(), tokenStore)
        assertEquals("tok", tokenVm.state.value.token)
    }

    @Test
    fun `remove dashboard forgets the address and username`() {
        val store = InMemoryCredentialStore().apply {
            save(Credentials("https://dash.example", AuthMode.Password("owner", "secret")))
            clear()
        }
        val vm = SignInViewModel(FakeConnection(), FakeAuthSource(), store)
        assertTrue(vm.state.value.hasRememberedDashboard)

        vm.forgetDashboard()

        assertEquals("", vm.state.value.url)
        assertEquals("", vm.state.value.username)
        assertEquals("", vm.state.value.password)
        assertFalse(vm.state.value.hasRememberedDashboard)
        assertNull(store.rememberedDashboard())
    }

    @Test
    fun `a dashboard just signed in to fills the next sign-in`() = runTest {
        val conn = FakeConnection()
        val store = InMemoryCredentialStore()
        val vm = SignInViewModel(conn, FakeAuthSource(authRequired = true, password = true), store)
        assertEquals("", vm.state.value.url)

        vm.onUrlChange("https://dash.example")
        vm.onUsernameChange("owner"); vm.onPasswordChange("secret")
        vm.checkUrl(); advanceUntilIdle()
        vm.signInWithPassword(); advanceUntilIdle()
        assertTrue(vm.state.value.signedIn)

        // Connection.signIn persisted these; the next sign-in screen reads them.
        assertEquals(
            Credentials("https://dash.example", AuthMode.Password("owner", "secret")),
            conn.lastCredentials,
        )
        InMemoryCredentialStore().apply { save(conn.lastCredentials!!) }.let { saved ->
            val next = SignInViewModel(FakeConnection(), FakeAuthSource(), saved)
            assertEquals("https://dash.example", next.state.value.url)
            assertEquals("owner", next.state.value.username)
            assertEquals("secret", next.state.value.password)
        }
    }

    // --- helpers ---

    private fun newVm() = SignInViewModel(FakeConnection(), FakeAuthSource())

    class FakeAuthSource(
        val authRequired: Boolean = false,
        val password: Boolean = false,
        val statusThrows: Throwable? = null,
    ) : DashboardAuthSource {
        override suspend fun status(baseUrl: String): JsonObject {
            statusThrows?.let { throw it }
            return buildJsonObject { put("auth_required", authRequired) }
        }
        override suspend fun needsPassword(baseUrl: String): Boolean = password
    }
}
