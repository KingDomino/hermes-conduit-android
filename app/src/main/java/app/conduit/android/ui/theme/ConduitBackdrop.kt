package app.conduit.android.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * iOS ConduitBackdrop (Theme.swift:595-635): the dark navy base, the warm
 * accent glow drifting over the upper half and the blue aura along the
 * bottom, then a black shade under the bottom edge.
 *
 * Each glow is the blurred disc iOS draws, as a radial gradient using the
 * same Gaussian profile at 20 stops (ConduitGlowProfile.intensities).
 */
@Composable
fun ConduitBackdrop(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ConduitColors.Background)
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            drawGlow(
                color = ConduitColors.Accent,
                alpha = 0.20f,
                diameter = minOf(size.width * 0.92f, size.height),
                blurPx = 72.dp.toPx(),
                center = Offset(size.width * 0.32f, size.height * 0.26f),
                intensities = WarmProfile,
            )
            drawGlow(
                color = ConduitColors.Aura,
                alpha = 0.14f,
                diameter = minOf(size.width * 0.84f, size.height),
                blurPx = 84.dp.toPx(),
                center = Offset(size.width * 0.76f, size.height * 0.78f),
                intensities = AuraProfile,
            )
            // LinearGradient black.opacity(0.18) → clear, bottom → center.
            if (AppearanceSettings.isDark) drawRect(
                brush = Brush.verticalGradient(
                    0.5f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.18f),
                ),
            )
        }
        content()
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGlow(
    color: Color,
    alpha: Float,
    diameter: Float,
    blurPx: Float,
    center: Offset,
    intensities: List<Float>,
) {
    val radius = diameter / 2f
    val reach = radius + 3f * blurPx
    drawCircle(
        brush = Brush.radialGradient(
            colors = intensities.map { intensity ->
                color.copy(alpha = alpha * intensity)
            },
            center = center,
            radius = reach,
        ),
        radius = reach,
        center = center,
    )
}

/** The warm disc's brightness at 20 stops, radius 198.7 pt, blur 72. */
private val WarmProfile = listOf(
    0.978f, 0.974f, 0.961f, 0.937f, 0.898f, 0.84f, 0.762f, 0.665f, 0.554f, 0.438f,
    0.327f, 0.229f, 0.15f, 0.091f, 0.051f, 0.027f, 0.013f, 0.006f, 0.002f, 0.001f,
)

/** The aura's brightness at 20 stops, radius 181.4 pt, blur 84. */
private val AuraProfile = listOf(
    0.903f, 0.895f, 0.869f, 0.826f, 0.766f, 0.689f, 0.599f, 0.5f, 0.4f, 0.305f,
    0.221f, 0.152f, 0.098f, 0.06f, 0.034f, 0.019f, 0.009f, 0.004f, 0.002f, 0.001f,
)
