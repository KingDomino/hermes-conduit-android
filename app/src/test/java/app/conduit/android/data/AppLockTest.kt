package app.conduit.android.data

import app.conduit.android.net.AuthMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockTest {
    private val plain = Credentials("https://a.example", AuthMode.Token("t"))
    private val guarded = plain.copy(requireBiometric = true)

    @Test
    fun onlyAGuardedSignInLocksAtLaunch() {
        val lock = AppLock()
        assertFalse(lock.lockIfNeeded(null))
        assertFalse(lock.lockIfNeeded(plain))
        assertFalse(lock.locked.value)
        assertTrue(lock.lockIfNeeded(guarded))
        assertTrue(lock.locked.value)
    }

    @Test
    fun oneUnlockCoversEveryDashboardForTheLaunch() {
        val lock = AppLock()
        lock.lockIfNeeded(guarded)
        lock.unlocked()
        assertFalse(lock.locked.value)
        assertFalse(lock.needsUnlock(guarded))
        assertFalse(lock.needsUnlock(guarded.copy(baseUrl = "https://b.example")))
    }

    @Test
    fun aSwitchToAGuardedDashboardAsksBeforeTheFirstUnlock() {
        val lock = AppLock()
        lock.lockIfNeeded(plain)
        assertTrue(lock.needsUnlock(guarded))
    }

    @Test
    fun releasingTheLockScreenDoesNotCountAsAnUnlock() {
        val lock = AppLock()
        lock.lockIfNeeded(guarded)
        lock.released()
        assertFalse(lock.locked.value)
        assertTrue(lock.needsUnlock(guarded))
    }
}
