package app.conduit.android.ui.theme

import app.conduit.android.data.tr
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/** Settings > Appearance > Theme (iOS `ThemePreference`). */
enum class ThemePreference(val key: String, private val titleEn: String) {
    DARK("dark", "Dark"),
    LIGHT("light", "Light"),
    SYSTEM("system", "System");
    val title: String get() = tr(titleEn)

    companion object {
        fun fromKey(key: String?): ThemePreference = entries.firstOrNull { it.key == key } ?: DARK
    }
}

/**
 * Settings > Appearance > Accent color: the presets of iOS `ConduitAccentChoice`
 * (Theme.swift:93-147), as sRGB bytes. The light-mode shade is darker so white
 * text on a sent bubble stays readable.
 */
enum class AccentChoice(
    val key: String,
    private val titleEn: String,
    val dark: Long,
    val light: Long,
    val softDark: Long,
    val softLight: Long) {
    AMBER("amber", "Amber", 0xFFE0AA47, 0xFF8C5E21, 0xFFFACF7A, 0xFFAB7D47),
    BLUE("blue", "Blue", 0xFF5494FA, 0xFF1F5CCC, 0xFF94C2FF, 0xFF457AD9),
    GREEN("green", "Green", 0xFF4DB878, 0xFF177845, 0xFF8ADBA3, 0xFF368F5E),
    TEAL("teal", "Teal", 0xFF38B3BF, 0xFF0A7382, 0xFF80DBE3, 0xFF298C99),
    PURPLE("purple", "Purple", 0xFF9E7AF5, 0xFF6E47CC, 0xFFC9B3FF, 0xFF8A69D9),
    PINK("pink", "Pink", 0xFFED6BA3, 0xFFC23070, 0xFFFFA6C9, 0xFFD4598F);
    val title: String get() = tr(titleEn)

    fun color(isDark: Boolean): Color = Color(if (isDark) dark else light)
    fun softColor(isDark: Boolean): Color = Color(if (isDark) softDark else softLight)

    companion object {
        /** The pick before the user makes one: the original look. */
        val Default = AMBER
        fun fromKey(key: String?): AccentChoice = entries.firstOrNull { it.key == key } ?: Default
    }
}

/**
 * The appearance choices, read by [ConduitColors] and [app.conduit.android.ui.ConduitTheme].
 * Compose state, so a new pick redraws every screen; kept in SharedPreferences.
 * The default is the original dark amber look.
 */
object AppearanceSettings {
    var preference by mutableStateOf(ThemePreference.DARK)
        private set
    var accent by mutableStateOf(AccentChoice.Default)
        private set
    /** What the device is set to, for the System theme; ConduitTheme keeps it current. */
    var systemDark by mutableStateOf(true)

    val isDark: Boolean
        get() = when (preference) {
            ThemePreference.DARK -> true
            ThemePreference.LIGHT -> false
            ThemePreference.SYSTEM -> systemDark
        }

    /** Sets both picks without storing them (tests, and [load]). */
    internal fun apply(theme: ThemePreference, accentChoice: AccentChoice) {
        preference = theme
        accent = accentChoice
    }

    fun load(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        apply(
            ThemePreference.fromKey(prefs.getString(KEY_THEME, null)),
            AccentChoice.fromKey(prefs.getString(KEY_ACCENT, null)),
        )
    }

    fun setPreference(context: Context, value: ThemePreference) {
        preference = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_THEME, value.key).apply()
    }

    fun setAccent(context: Context, value: AccentChoice) {
        accent = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_ACCENT, value.key).apply()
    }

    private const val PREFS = "conduit.appearance"
    private const val KEY_THEME = "theme"
    private const val KEY_ACCENT = "accentChoice"
}
