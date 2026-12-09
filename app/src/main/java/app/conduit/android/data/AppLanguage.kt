package app.conduit.android.data

import java.util.Locale

/**
 * The UI languages, after iOS `AppLanguage` / `AppLocalizations`
 * (Conduit/Services/AppLanguage.swift). The list is the localizations the iOS
 * String Catalogs ship, each named in its own language (the catalogs'
 * "Name of this language" entry), in iOS order: English first, then the rest by
 * identifier. Pure Kotlin, no Android types.
 */
data class AppLanguageOption(val tag: String, val name: String)

object AppLanguages {
    /** The persisted value of "follow the phone". */
    const val SYSTEM = "system"

    /** The chosen language ([SYSTEM] or a shipped tag); set at launch and on a pick by the Android side. */
    @Volatile
    var selection: String = SYSTEM

    /** Every shipped language, each with its own name. */
    val shipped: List<AppLanguageOption> = listOf(
        AppLanguageOption("en", "English"),
        AppLanguageOption("de", "Deutsch"),
        AppLanguageOption("es", "Español"),
        AppLanguageOption("fr", "Français"),
        AppLanguageOption("id", "Bahasa Indonesia"),
        AppLanguageOption("it", "Italiano"),
        AppLanguageOption("ja", "日本語"),
        AppLanguageOption("ko", "한국어"),
        AppLanguageOption("pl", "Polski"),
        AppLanguageOption("pt-BR", "Português (Brasil)"),
        AppLanguageOption("ru", "Русский"),
        AppLanguageOption("tr", "Türkçe"),
        AppLanguageOption("zh-Hans", "简体中文"),
        AppLanguageOption("zh-Hant", "繁體中文"),
    )

    /**
     * The shipped language for any locale identifier, or null when none ships
     * (iOS `AppLocalizations.match`): case and `_` / `-` don't matter and a
     * more specific identifier falls back by dropping subtags ("en-GB" finds
     * "en", "pt-PT" finds nothing). Chinese goes by script, as Android's
     * identifiers carry the region instead: Taiwan, Hong Kong and Macau are
     * Traditional, mainland China and Singapore Simplified.
     */
    fun match(identifier: String): String? {
        val id = identifier.replace('_', '-').trim()
        if (id.isEmpty()) return null
        val parts = id.split('-')
        val language = parts[0].lowercase(Locale.ROOT).let { if (it == "in") "id" else it }
        if (language == "zh") {
            val rest = parts.drop(1).map { it.lowercase(Locale.ROOT) }
            return when {
                "hant" in rest || rest.any { it in setOf("tw", "hk", "mo") } -> "zh-Hant"
                else -> "zh-Hans"
            }
        }
        if (language == "pt") {
            val region = parts.getOrNull(1)?.lowercase(Locale.ROOT)
            return if (region == null || region == "br") "pt-BR" else null
        }
        return shipped.firstOrNull { it.tag == language }?.tag
    }

    /** A stored choice read back: a shipped tag, or [SYSTEM] for anything else. */
    fun parse(raw: String?): String =
        if (raw == null || raw == SYSTEM) SYSTEM else shipped.firstOrNull { it.tag == raw }?.tag ?: SYSTEM

    /** The Java locale of a shipped tag. */
    fun localeOf(tag: String): Locale = Locale.forLanguageTag(tag)

    /**
     * The language shown for a phone locale: the shipped one it matches, else
     * English (the catalogs' source language).
     */
    fun shownFor(device: Locale): String = match(device.toLanguageTag()) ?: "en"

    /**
     * Locale for what Conduit formats itself (dates, times, lists, numbers),
     * after iOS `AppLanguage.formattingLocale`: the chosen language, else the
     * phone's locale when its language is the one shown, else the language
     * shown. An English UI on a phone set to a language Conduit doesn't ship
     * keeps English dates instead of mixing in the phone's.
     */
    fun formattingLocale(selection: String, device: Locale): Locale {
        if (selection != SYSTEM) return localeOf(selection)
        return if (match(device.toLanguageTag()) != null) device else Locale.ENGLISH
    }
}
