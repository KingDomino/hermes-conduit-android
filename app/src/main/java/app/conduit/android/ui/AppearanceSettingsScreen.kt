package app.conduit.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.conduit.android.ui.theme.AccentChoice
import app.conduit.android.ui.theme.AppearanceSettings
import app.conduit.android.ui.theme.ConduitColors
import app.conduit.android.ui.theme.ThemePreference

/**
 * Settings > Appearance, after iOS `AppearanceSettingsDetail`
 * (AuxiliaryViews.swift:4000-4285). Ported: Theme and Accent color. The
 * iOS-only sections (avatar shape, window background, app language, app icon,
 * tabs, sessions bar, chat voice button, layout) are not built here.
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
    }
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
                    title,
                    color = if (on) ConduitColors.TextPrimary else ConduitColors.TextSecondary,
                    fontSize = 14.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

/** One swatch per preset accent, as iOS `AccentColorPicker`; the pick redraws the app in place. */
@Composable
private fun AccentSwatches(selected: AccentChoice, onSelect: (AccentChoice) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AccentChoice.entries.chunked(3).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEach { choice ->
                    val on = choice == selected
                    val fill = choice.color(AppearanceSettings.isDark)
                    Column(
                        modifier = Modifier.weight(1f).clickable { onSelect(choice) }.padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .background(fill, CircleShape)
                                .border(if (on) 3.dp else 0.dp, ConduitColors.TextPrimary, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (on) Text("✓", color = markColor(fill), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            choice.title,
                            color = if (on) ConduitColors.TextPrimary else ConduitColors.TextSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Black or white, whichever stands out on [fill] (iOS `markColor(on:)`: the higher WCAG contrast). */
internal fun markColor(fill: Color): Color {
    val luminance = fill.luminance()
    val onBlack = (luminance + 0.05f) / 0.05f
    val onWhite = 1.05f / (luminance + 0.05f)
    return if (onBlack >= onWhite) Color.Black else Color.White
}
