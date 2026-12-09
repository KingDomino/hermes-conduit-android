package app.conduit.android.ui

import android.view.HapticFeedbackConstants
import android.view.View
import app.conduit.android.data.ChatDeviceSettings

/**
 * Settings › Chat's Haptic feedback switch, for the touches the app already
 * acknowledges: sending a message, opening its reactions, and holding one
 * open for its menu.
 */
object Haptics {
    /** A light tick for a deliberate tap, such as Send. */
    fun tap(view: View) {
        perform(view, HapticFeedbackConstants.VIRTUAL_KEY)
    }

    /** The longer note a long press gives before its menu opens. */
    fun longPress(view: View) {
        perform(view, HapticFeedbackConstants.LONG_PRESS)
    }

    private fun perform(view: View, feedback: Int) {
        if (!ChatDeviceSettings.values.value.haptics) return
        view.performHapticFeedback(feedback)
    }
}
