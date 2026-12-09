package app.conduit.android.ui.theme

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * An accent colour of the user's own (Settings > Appearance), next to the
 * presets; a port of iOS `CustomAccentColor` (Shared/WatchVoice/CustomAccentColor.swift).
 *
 * The pick is only a starting point: each shade keeps the pick's hue and
 * saturation and moves its lightness just far enough to stay readable
 * (WCAG AA, 4.5:1). A pick that already reads well is drawn as picked.
 * Pure Kotlin, so it is testable without Android.
 */
class CustomAccentColor private constructor(val red: Int, val green: Int, val blue: Int) {

    /** An sRGB colour, components 0..1. */
    data class RGB(val red: Double, val green: Double, val blue: Double)

    val picked: RGB get() = RGB(red / 255.0, green / 255.0, blue / 255.0)

    /** The dark-mode accent: lightened until it reads on the dark backdrop. */
    val darkShade: RGB = adjusted(picked, lighter = true) { contrast(it, DARK_BACKDROP) >= MIN_CONTRAST }

    /** The light-mode accent and the sent bubble's fill: darkened until it reads on the light backdrop and under white text. */
    val lightShade: RGB = adjusted(picked, lighter = false) {
        contrast(it, LIGHT_BACKDROP) >= MIN_CONTRAST && contrast(it, WHITE) >= MIN_CONTRAST
    }

    val softDarkShade: RGB get() = mix(darkShade, 0.35)
    val softLightShade: RGB get() = mix(lightShade, 0.2)

    /** "#RRGGBB", as stored under the accent's key in place of a preset's name. */
    val hex: String get() = "#%02X%02X%02X".format(red, green, blue)

    override fun equals(other: Any?): Boolean =
        other is CustomAccentColor && other.red == red && other.green == green && other.blue == blue

    override fun hashCode(): Int = (red * 31 + green) * 31 + blue

    override fun toString(): String = hex

    companion object {
        const val MIN_CONTRAST = 4.5
        val DARK_BACKDROP = RGB(0.045, 0.052, 0.072)
        val LIGHT_BACKDROP = RGB(0.94, 0.95, 0.98)
        val WHITE = RGB(1.0, 1.0, 1.0)

        /** What the swatch reopens on before the user has picked anything (iOS `firstPick`). */
        val FirstPick: CustomAccentColor = fromComponents(0.89, 0.38, 0.25)

        fun fromBytes(red: Int, green: Int, blue: Int) =
            CustomAccentColor(red.coerceIn(0, 255), green.coerceIn(0, 255), blue.coerceIn(0, 255))

        /** The pick from components 0..1, rounded to what is stored. */
        fun fromComponents(red: Double, green: Double, blue: Double): CustomAccentColor {
            fun byte(v: Double) = (v.coerceIn(0.0, 1.0) * 255).roundToInt()
            return fromBytes(byte(red), byte(green), byte(blue))
        }

        /** "#RRGGBB"; anything else is null. */
        fun fromHex(hex: String?): CustomAccentColor? {
            if (hex == null || hex.length != 7 || hex[0] != '#') return null
            if (!hex.drop(1).all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
            val v = hex.drop(1).toInt(16)
            return fromBytes((v shr 16) and 0xFF, (v shr 8) and 0xFF, v and 0xFF)
        }

        fun luminance(c: RGB): Double {
            fun lin(v: Double) = if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
            return 0.2126 * lin(c.red) + 0.7152 * lin(c.green) + 0.0722 * lin(c.blue)
        }

        /** WCAG 2.1 contrast ratio. */
        fun contrast(a: RGB, b: RGB): Double {
            val x = luminance(a)
            val y = luminance(b)
            return (max(x, y) + 0.05) / (min(x, y) + 0.05)
        }

        /** [color] with its HSL lightness stepped until [reads] holds; white reads on dark and black on light, so it ends. */
        fun adjusted(color: RGB, lighter: Boolean, reads: (RGB) -> Boolean): RGB {
            if (reads(color)) return color
            val (hue, saturation, start) = hsl(color)
            val step = if (lighter) 0.005 else -0.005
            var lightness = start
            while (true) {
                val next = (lightness + step).coerceIn(0.0, 1.0)
                val candidate = rgb(hue, saturation, next)
                if (reads(candidate) || next == lightness) return candidate
                lightness = next
            }
        }

        fun mix(c: RGB, towardsWhite: Double) = RGB(
            c.red + (1 - c.red) * towardsWhite,
            c.green + (1 - c.green) * towardsWhite,
            c.blue + (1 - c.blue) * towardsWhite,
        )

        fun hsl(c: RGB): Triple<Double, Double, Double> {
            val high = max(c.red, max(c.green, c.blue))
            val low = min(c.red, min(c.green, c.blue))
            val lightness = (high + low) / 2
            val delta = high - low
            if (delta <= 0) return Triple(0.0, 0.0, lightness)
            val saturation = delta / (1 - abs(2 * lightness - 1))
            var hue = when (high) {
                c.red -> (c.green - c.blue) / delta
                c.green -> (c.blue - c.red) / delta + 2
                else -> (c.red - c.green) / delta + 4
            } * 60
            if (hue < 0) hue += 360
            return Triple(hue, min(saturation, 1.0), lightness)
        }

        fun rgb(hue: Double, saturation: Double, lightness: Double): RGB {
            val chroma = (1 - abs(2 * lightness - 1)) * saturation
            val sector = hue / 60
            val second = chroma * (1 - abs(sector % 2 - 1))
            val (r, g, b) = when {
                sector < 1 -> Triple(chroma, second, 0.0)
                sector < 2 -> Triple(second, chroma, 0.0)
                sector < 3 -> Triple(0.0, chroma, second)
                sector < 4 -> Triple(0.0, second, chroma)
                sector < 5 -> Triple(second, 0.0, chroma)
                else -> Triple(chroma, 0.0, second)
            }
            val offset = lightness - chroma / 2
            return RGB((r + offset).coerceIn(0.0, 1.0), (g + offset).coerceIn(0.0, 1.0), (b + offset).coerceIn(0.0, 1.0))
        }
    }
}
