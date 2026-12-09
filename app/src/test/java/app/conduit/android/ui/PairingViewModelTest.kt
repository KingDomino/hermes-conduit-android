package app.conduit.android.ui

import app.conduit.android.push.PairedDevice
import app.conduit.android.push.PairingStatus
import app.conduit.android.push.ProfilePairing
import app.conduit.android.push.PushException
import app.conduit.android.push.PushPairingClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Settings > Notifications, ported from iOS `NotificationsSettingsDetail`
 * (AuxiliaryViews.swift:4436-4980), against a [PushPairingClient].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PairingViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val profile = "work"

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun device(id: String, main: Boolean = false) =
        PairedDevice(installationId = id, name = null, isMain = main, relayRejected = false)

    @Test
    fun `pairing pairs the profile and reads the status again`() = runTest {
        val fake = FakeClient(status = PairingStatus(ProfilePairing.Unpaired))
        val vm = PairingViewModel(fake, profile)
        advanceUntilIdle()
        assertEquals(listOf(profile), fake.statusCalls)

        fake.status = PairingStatus(ProfilePairing.ThisDevice, listOf(device("a", main = true)))
        vm.pair()
        advanceUntilIdle()

        assertEquals(listOf(profile), fake.pairCalls)
        assertFalse(vm.state.value.pairing)
        assertNull(vm.state.value.pairingError)
        assertTrue(vm.state.value.outcomeShownFor(profile))
        assertFalse(vm.state.value.outcomeShownFor("default"))
        assertEquals(listOf(profile, profile), fake.statusCalls)
        assertEquals(ProfilePairing.ThisDevice, vm.state.value.pairingStatus)
        assertEquals(listOf(device("a", main = true)), vm.state.value.devices)
    }

    @Test
    fun `a failed pairing shows the exception's message as is`() = runTest {
        val fake = FakeClient().apply { pairError = PushException("The dashboard isn't connected.") }
        val vm = PairingViewModel(fake, profile)
        advanceUntilIdle()

        vm.pair()
        advanceUntilIdle()

        assertFalse(vm.state.value.pairing)
        assertEquals("The dashboard isn't connected.", vm.state.value.pairingError)
        assertTrue(vm.state.value.outcomeShownFor(profile))
    }

    @Test
    fun `the Pair button does nothing with notifications off`() = runTest {
        val fake = FakeClient()
        fake.registered.value = false
        val vm = PairingViewModel(fake, profile)
        advanceUntilIdle()
        assertTrue(vm.state.value.pairDisabled)

        vm.pair()
        advanceUntilIdle()

        assertTrue(fake.pairCalls.isEmpty())
        assertTrue(fake.statusCalls.isEmpty())
    }

    @Test
    fun `enable and disable follow isRegistered`() = runTest {
        val fake = FakeClient()
        fake.registered.value = false
        val vm = PairingViewModel(fake, profile)
        advanceUntilIdle()
        assertFalse(vm.state.value.isRegistered)

        vm.enable()
        advanceUntilIdle()
        assertEquals(1, fake.enableCalls)
        assertTrue(vm.state.value.isRegistered)
        assertFalse(vm.state.value.working)
        // Turned on: the status is read.
        assertEquals(listOf(profile), fake.statusCalls)

        vm.disable()
        advanceUntilIdle()
        assertEquals(1, fake.disableCalls)
        assertFalse(vm.state.value.isRegistered)
        assertTrue(vm.state.value.devices.isEmpty())
    }

    @Test
    fun `a failed enable shows its message and a refused permission says denied`() = runTest {
        val fake = FakeClient().apply { enableError = PushException("Couldn't reach the push relay.") }
        fake.registered.value = false
        val vm = PairingViewModel(fake, profile)
        advanceUntilIdle()

        vm.enable()
        advanceUntilIdle()
        assertEquals("Couldn't reach the push relay.", vm.state.value.notificationsError)
        assertFalse(vm.state.value.working)
        assertFalse(vm.state.value.isRegistered)

        vm.onPermissionDenied()
        assertEquals("Notifications denied", vm.state.value.notificationsError)
    }

    @Test
    fun `a failed status read shows its message and Try Again reads again`() = runTest {
        val fake = FakeClient(status = PairingStatus(ProfilePairing.OtherDevice, listOf(device("a"), device("b")))).apply {
            statusError = PushException("Couldn't reach the dashboard.")
        }
        val vm = PairingViewModel(fake, profile)
        advanceUntilIdle()

        assertEquals("Couldn't reach the dashboard.", vm.state.value.statusError)
        assertTrue(vm.state.value.devices.isEmpty())
        assertFalse(vm.state.value.readingStatus)

        fake.statusError = null
        vm.loadStatus()
        advanceUntilIdle()

        assertEquals(2, vm.state.value.devices.size)
        assertEquals(ProfilePairing.OtherDevice, vm.state.value.pairingStatus)
        assertNull(vm.state.value.statusError)
    }

    @Test
    fun `the relay is saved only when valid`() = runTest {
        val fake = FakeClient()
        val vm = PairingViewModel(fake, profile)
        advanceUntilIdle()

        vm.setRelayDraft("http://push.example.com")
        assertTrue(vm.state.value.relayDraftUnsaved)
        vm.saveRelay()
        assertTrue(vm.state.value.relayDraftInvalid)
        assertTrue(fake.relaySaves.isEmpty())

        vm.setRelayDraft("  https://push.example.com ")
        assertFalse(vm.state.value.relayDraftInvalid)
        vm.saveRelay()
        advanceUntilIdle()

        assertEquals(listOf("https://push.example.com"), fake.relaySaves)
        assertEquals("https://push.example.com", vm.state.value.relayUrl)
        assertFalse(vm.state.value.relayDraftUnsaved)
    }

    @Test
    fun `relay input follows iOS validation`() {
        assertTrue(isValidRelayInput(""))
        assertTrue(isValidRelayInput("  "))
        assertTrue(isValidRelayInput("https://push.example.com"))
        assertTrue(isValidRelayInput("http://localhost:8080"))
        assertTrue(isValidRelayInput("http://127.0.0.1"))
        assertTrue(isValidRelayInput("http://[::1]:8080"))
        assertFalse(isValidRelayInput("http://push.example.com"))
        assertFalse(isValidRelayInput("https://"))
        assertFalse(isValidRelayInput("push.example.com"))
        assertFalse(isValidRelayInput("ftp://push.example.com"))
    }

    /** A [PushPairingClient] whose answers the test sets, and which records what it was asked. */
    private class FakeClient(var status: PairingStatus = PairingStatus(ProfilePairing.Unpaired)) : PushPairingClient {

        val registered = MutableStateFlow(true)
        private val relay = MutableStateFlow("")
        override val relayUrl: StateFlow<String> = relay
        override val isRegistered: StateFlow<Boolean> = registered

        var pairError: PushException? = null
        var enableError: PushException? = null
        var statusError: PushException? = null
        var enableCalls = 0
        var disableCalls = 0
        val pairCalls = mutableListOf<String>()
        val statusCalls = mutableListOf<String>()
        val relaySaves = mutableListOf<String>()

        override val detail = kotlinx.coroutines.flow.MutableStateFlow(app.conduit.android.push.NotificationDetail.ChatNames)
    override suspend fun setDetail(detail: app.conduit.android.push.NotificationDetail) {
        this.detail.value = detail
    }

    override fun setRelayUrl(url: String) {
            relaySaves += url
            relay.value = url
        }

        override suspend fun enable() {
            enableCalls += 1
            enableError?.let { throw it }
            registered.value = true
        }

        override suspend fun disable() {
            disableCalls += 1
            registered.value = false
        }

        override suspend fun status(profile: String): PairingStatus {
            statusCalls += profile
            statusError?.let { throw it }
            return status
        }

        override suspend fun pair(profile: String) {
            pairCalls += profile
            pairError?.let { throw it }
        }
    }
}
