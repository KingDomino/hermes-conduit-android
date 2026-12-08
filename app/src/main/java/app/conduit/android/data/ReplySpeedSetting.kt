package app.conduit.android.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Settings > Chat > Reply speed > Show reply speed: kept on this device, off
 * by default (iOS `ReplySpeeds.preferenceKey`, `@AppStorage`
 * `conduit.chat.showReplySpeed`). One flag for the app, so the chat shows or
 * hides each reply's tokens per second the moment the switch moves.
 */
object ReplySpeedSetting {
    private const val PREFS_NAME = "conduit_device"
    private const val KEY = "conduit.chat.showReplySpeed"

    private val _enabled = MutableStateFlow(false)

    /** Whether replies show how fast they were written. */
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    /** Read the saved choice once, when the app starts. */
    fun init(context: Context) {
        _enabled.value = prefs(context).getBoolean(KEY, false)
    }

    /** Turn it on or off and keep the choice. */
    fun set(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY, value).apply()
        _enabled.value = value
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
