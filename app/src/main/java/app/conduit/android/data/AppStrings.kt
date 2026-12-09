package app.conduit.android.data

import java.security.MessageDigest
import java.util.Locale

/**
 * The app's words in the chosen language. Like iOS, the English text is the
 * key: [tr] returns the translation of an English string the iOS String
 * Catalogs also hold, and the English text itself when there is none (a
 * server's own words, a name, an untranslated string).
 *
 * The translations are Android string resources generated from the iOS
 * catalogs by `tools/l10n/gen_strings.py` (`l10n_strings.xml` in each values folder); the
 * resource of an English string is named by [resourceName]. Pure Kotlin: the
 * Android side plugs in [resolver] (see `ui/AppLanguageController`), so JVM
 * tests see plain English.
 */
object AppStrings {
    /** English text → its translation, or null; set at launch by the Android side. */
    @Volatile
    var resolver: ((String) -> String?)? = null

    /** Name of the string resource that holds [english]'s translations. */
    fun resourceName(english: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(english.toByteArray(Charsets.UTF_8))
        return "l_" + digest.joinToString("") { "%02x".format(it) }.take(12)
    }

    fun translate(english: String): String = resolver?.invoke(english) ?: english
}

/** [english], in the app language when the iOS catalogs translate it. */
fun tr(english: String): String = AppStrings.translate(english)

/**
 * A sentence with blanks: [pattern] is the English text with `%s` where each
 * of [args] goes (iOS `%@` / `%lld`), translated, then filled in.
 */
fun trf(pattern: String, vararg args: Any?): String =
    runCatching { String.format(Locale.getDefault(), AppStrings.translate(pattern), *args) }
        .getOrElse { String.format(Locale.ROOT, pattern, *args) }
