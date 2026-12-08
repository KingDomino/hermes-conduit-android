package app.conduit.android.proto

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * Reading card JSON the way `RichCardSchema.swift` cleans it (the same rules
 * `proto/Cards.kt` uses for the place kinds). Shared by every kind's parser
 * so the new kinds read text, numbers and links exactly as the first slice's
 * do; the rules are the schema's, not the views'.
 */

internal fun isHidden(c: Char): Boolean = when (c.code) {
    in 0x202A..0x202E, in 0x2066..0x2069, 0x200B, 0x2060, 0xFEFF -> true
    else -> false
}

internal fun cleaned(text: String, hidden: Char? = null, keeping: Set<Char> = emptySet()): String {
    val out = StringBuilder(text.length)
    for (c in text) {
        when {
            c in keeping -> out.append(c)
            Character.getType(c) == Character.CONTROL.toInt() -> out.append(' ')
            isHidden(c) -> hidden?.let { out.append(it) }
            else -> out.append(c)
        }
    }
    return out.toString()
}

/** Control characters become spaces and hidden ones are dropped; trimmed (`RichCardSchema.swift:301-304`). */
internal fun cleanText(text: String): String = cleaned(text).trim()

/**
 * A line of code or text keeps its spaces: control characters become spaces
 * and a hidden one becomes U+FFFD, never trimmed (`RichCardSchema.swift:306-310`).
 */
internal fun cleanLine(text: String): String = cleaned(text, hidden = '\uFFFD')

/**
 * A board's Markdown fallback: a hidden character becomes U+FFFD and
 * control characters other than line breaks and tabs become spaces, so
 * the Markdown keeps its lines (`RichCardSchema.swift:312-317`).
 */
internal fun cleanMarkdown(text: String): String =
    cleaned(text, hidden = '\uFFFD', keeping = setOf('\n', '\r', '\t'))

internal fun cut(text: String, max: Int): String {
    if (text.codePointCount(0, text.length) <= max) return text
    return text.substring(0, text.offsetByCodePoints(0, max)).trimEnd()
}

internal fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

/** A cleaned, non-empty string, cut to its schema length. */
internal fun JsonObject.text(key: String, max: Int? = null): String? {
    val text = string(key)?.let(::cleanText)?.takeIf { it.isNotEmpty() } ?: return null
    return if (max != null) cut(text, max) else text
}

internal fun JsonObject.number(key: String): Double? =
    (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toDoubleOrNull()?.takeIf { it.isFinite() }

internal fun JsonObject.integer(key: String): Int? {
    val number = number(key) ?: return null
    if (number != number.toInt().toDouble()) return null
    return number.toInt()
}

internal fun JsonObject.boolean(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toBooleanStrictOrNull()

internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

/** A link the phone may open or load: http(s), and nothing that ends one early (`RichCardSchema.swift:343-350`). */
internal fun JsonObject.webUrl(key: String): String? {
    val text = string(key)?.let(::cleanText) ?: return null
    if (text.codePointCount(0, text.length) > 500) return null
    return text.takeIf(::isURI)
}

internal fun isURI(text: String): Boolean {
    val lowered = text.lowercase()
    val rest = when {
        lowered.startsWith("https://") -> text.substring(8)
        lowered.startsWith("http://") -> text.substring(7)
        else -> return false
    }
    return rest.isNotEmpty() && rest.none { it.isWhitespace() || it in "()<>[]{}\"'`\\" }
}

private val phonePattern = Regex("^[0-9+\\-(). ]+$")
private val emailPattern = Regex(
    "^[^@\\s<>()\\[\\]\"'`,;:\\\\?#%&=]+@[^@\\s<>()\\[\\]\"'`,;:\\\\?#%&=]+\\.[^@\\s<>()\\[\\]\"'`,;:\\\\?#%&=.]+$",
)

/** A phone number's characters, and three to twenty digits (`RichCardSchema.swift:381-384`). */
internal fun isPhone(text: String): Boolean {
    val digits = text.count { it in '0'..'9' }
    return phonePattern.matches(text) && digits in 3..20
}

internal fun isEmail(text: String): Boolean = emailPattern.matches(text)
