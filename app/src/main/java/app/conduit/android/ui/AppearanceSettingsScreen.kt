package app.conduit.android.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Brush
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.conduit.android.data.AppLanguages
import app.conduit.android.data.tr
import app.conduit.android.ui.theme.Accent
import app.conduit.android.ui.theme.AccentChoice
import app.conduit.android.ui.theme.BotFaceStyle
import app.conduit.android.ui.theme.CustomAccentColor
import app.conduit.android.ui.theme.CustomAccentColorPick
import app.conduit.android.ui.theme.AppearanceSettings
import app.conduit.android.ui.theme.ConduitColors
import app.conduit.android.ui.theme.ThemePreference

/**
 * Settings > Appearance, after iOS `AppearanceSettingsDetail`
 * (AuxiliaryViews.swift:3976-4290). Ported: Theme, Accent color (six presets
 * and a colour of the user's own), Avatar shape and App language. Not built:
 * window background, moving background, tabs, sessions bar, chat voice button,
 * layout. App icon is not offered: iOS's two icons are the creator's artwork.
 */
@Composable
fun AppearanceSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    InfoPage("Appearance", onBack) {
        InfoSection("Theme") {
            Footnote("Choose how Conduit appears across this device.")
            Segmented(
                options = ThemePreference.entries.map { it.title },
                selected = ThemePreference.entries.indexOf(AppearanceSettings.preference),
                onSelect = { AppearanceSettings.setPreference(context, ThemePreference.entries[it]) },
            )
        }
        InfoSection("Accent color") {
            Footnote("Choose the color of your own messages and Conduit’s highlights.")
            AccentSwatches(
                selected = AppearanceSettings.accent,
                onSelect = { AppearanceSettings.setAccent(context, it) },
            )
        }
        InfoSection("Avatar shape") {
            Footnote("Choose the shape of bot and profile pictures and group chat icons. People’s own pictures stay round.")
            Segmented(
                options = BotFaceStyle.entries.map { it.title },
                selected = BotFaceStyle.entries.indexOf(AppearanceSettings.faceStyle),
                onSelect = { AppearanceSettings.setFaceStyle(context, BotFaceStyle.entries[it]) },
            )
        }
        InfoSection("App language") {
            Footnote("Choose the language Conduit’s interface uses. Speech, transcription, and provider language settings are unaffected.")
            LanguageMenuRow(
                selected = AppLanguageController.selection,
                onSelect = { tag -> context.findActivity()?.let { AppLanguageController.select(it, tag) } },
            )
        }
    }
}

/**
 * iOS `ConduitMenuPicker` for the App language: "Language" on the left, the
 * pick on the right, a menu of System Default and each shipped language. Each
 * language names itself, so it reads the same whatever the current language is.
 */
@Composable
private fun LanguageMenuRow(selected: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val choices = listOf(AppLanguages.SYSTEM to tr("System Default")) +
        AppLanguages.shipped.map { it.tag to it.name }
    val shown = choices.firstOrNull { it.first == selected }?.second ?: tr("System Default")
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clickable { open = true },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(tr("Language"), color = ConduitColors.TextSecondary, fontSize = 15.sp)
            Spacer(Modifier.weight(1f))
            Text("$shown ⌄", color = ConduitColors.TextPrimary, fontSize = 15.sp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { (tag, name) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            if (tag == selected) "✓ $name" else name,
                            fontWeight = if (tag == selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                    onClick = { open = false; onSelect(tag) },
                )
            }
        }
    }
}

/** The Activity under a Compose context (its wrappers peeled off), or null. */
internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** A segmented control, as SwiftUI's `.pickerStyle(.segmented)`. */
@Composable
internal fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ConduitColors.TextPrimary.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
            .padding(2.dp),
    ) {
        options.forEachIndexed { index, title ->
            val on = index == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 36.dp)
                    .background(if (on) ConduitColors.Accent.copy(alpha = 0.25f) else Color.Transparent, RoundedCornerShape(8.dp))
                    .clickable { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    tr(title),
                    color = if (on) ConduitColors.TextPrimary else ConduitColors.TextSecondary,
                    fontSize = 14.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

/**
 * One swatch per preset accent plus a colour wheel swatch for a colour of the
 * user's own (iOS `AccentColorPicker`); the pick redraws the app in place.
 * Tapping the wheel selects the custom colour and opens its sliders.
 */
@Composable
private fun AccentSwatches(selected: Accent, onSelect: (Accent) -> Unit) {
    val isCustom = selected is CustomAccentColorPick
    var sliders by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val swatches: List<Any> = AccentChoice.entries + "custom"
        swatches.chunked(4).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEach { item ->
                    if (item is AccentChoice) {
                        val on = item == selected
                        val fill = item.color(AppearanceSettings.isDark)
                        SwatchCell(tr(item.title), on, Modifier.weight(1f), { onSelect(item) }) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .background(fill, CircleShape)
                                    .border(if (on) 3.dp else 0.dp, ConduitColors.TextPrimary, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (on) Text("✓", color = markColor(fill), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        val pick = (selected as? CustomAccentColorPick)
                            ?: CustomAccentColorPick(AppearanceSettings.lastCustom)
                        val shade = pick.color(AppearanceSettings.isDark)
                        SwatchCell(tr("Custom color"), isCustom, Modifier.weight(1f), {
                            sliders = true
                            if (!isCustom) onSelect(pick)
                        }) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .background(
                                        Brush.sweepGradient(
                                            listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red),
                                        ),
                                        CircleShape,
                                    )
                                    .border(if (isCustom) 3.dp else 0.dp, ConduitColors.TextPrimary, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(Modifier.size(28.dp).background(shade, CircleShape), contentAlignment = Alignment.Center) {
                                    if (isCustom) Text("✓", color = markColor(shade), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (isCustom) {
            if (sliders) CustomColorSliders(AppearanceSettings.lastCustom) { onSelect(CustomAccentColorPick(it)) }
            Footnote("Your color is adjusted where needed so text stays readable in light and dark mode.")
            AccentPreview()
        }
    }
}

@Composable
private fun SwatchCell(label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit, swatch: @Composable () -> Unit) {
    Column(
        modifier = modifier.clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        swatch()
        Text(
            label,
            color = if (on) ConduitColors.TextPrimary else ConduitColors.TextSecondary,
            fontSize = 12.sp,
            maxLines = 1,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** Hue, saturation and brightness sliders for the custom accent (Android has no system colour picker). */
@Composable
private fun CustomColorSliders(current: CustomAccentColor, onPick: (CustomAccentColor) -> Unit) {
    val hsv = remember(current) {
        FloatArray(3).also { android.graphics.Color.RGBToHSV(current.red, current.green, current.blue, it) }
    }
    fun emit(h: Float, s: Float, v: Float) {
        val argb = android.graphics.Color.HSVToColor(floatArrayOf(h, s, v))
        onPick(
            CustomAccentColor.fromBytes(
                android.graphics.Color.red(argb),
                android.graphics.Color.green(argb),
                android.graphics.Color.blue(argb),
            ),
        )
    }
    val colors = SliderDefaults.colors(thumbColor = ConduitColors.Accent, activeTrackColor = ConduitColors.Accent)
    Column {
        Text(tr("Hue"), color = ConduitColors.TextSecondary, fontSize = 12.sp)
        Slider(hsv[0], { emit(it, hsv[1], hsv[2]) }, valueRange = 0f..360f, colors = colors)
        Text(tr("Saturation"), color = ConduitColors.TextSecondary, fontSize = 12.sp)
        Slider(hsv[1], { emit(hsv[0], it, hsv[2]) }, valueRange = 0f..1f, colors = colors)
        Text(tr("Brightness"), color = ConduitColors.TextSecondary, fontSize = 12.sp)
        Slider(hsv[2], { emit(hsv[0], hsv[1], it) }, valueRange = 0f..1f, colors = colors)
    }
}

/** A sent message and accent text drawn as the app draws them, so a custom colour shows its adjusted shades (iOS `AccentPreview`). */
@Composable
private fun AccentPreview() {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(tr("Highlights"), color = ConduitColors.Accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        Text(
            tr("Your messages"),
            color = Color.White,
            fontSize = 15.sp,
            modifier = Modifier
                .background(
                    Brush.linearGradient(listOf(ConduitColors.UserBubble, ConduitColors.UserBubbleShade)),
                    RoundedCornerShape(18.dp),
                )
                .padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

/** Black or white, whichever stands out on [fill] (iOS `markColor(on:)`: the higher WCAG contrast). */
internal fun markColor(fill: Color): Color {
    val luminance = fill.luminance()
    val onBlack = (luminance + 0.05f) / 0.05f
    val onWhite = 1.05f / (luminance + 0.05f)
    return if (onBlack >= onWhite) Color.Black else Color.White
}
