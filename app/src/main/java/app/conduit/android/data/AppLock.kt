package app.conduit.android.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The app lock, as iOS has it (AppState.swift `faceIDUnlockedThisLaunch`):
 * a saved sign-in that asks for biometrics (iOS `requiresFaceID`) is opened
 * by one unlock per launch. That unlock covers every saved dashboard and holds
 * while the app runs, also after a long time in the background; a cold
 * launch asks again.
 */
class AppLock {
    @Volatile private var unlockedThisLaunch = false
    private val _locked = MutableStateFlow(false)

    /** True while the lock screen is up and nothing is connected. */
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    /** Whether opening this saved sign-in must ask first. */
    fun needsUnlock(c: Credentials?): Boolean =
        c != null && c.requireBiometric && !unlockedThisLaunch

    /** At launch: raises the lock when [c] needs it. Returns whether it did. */
    fun lockIfNeeded(c: Credentials?): Boolean {
        val needs = needsUnlock(c)
        _locked.value = needs
        return needs
    }

    /** A biometric or device-credential check passed. */
    fun unlocked() {
        unlockedThisLaunch = true
        _locked.value = false
    }

    /** The lock screen's Sign Out: nothing saved is left to guard. */
    fun released() {
        _locked.value = false
    }
}
