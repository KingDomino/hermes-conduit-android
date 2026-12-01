package app.conduit.android.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * iOS ConduitBackdrop: dark navy base + warm amber glow near the top.
 * Ported from /tmp/hc/Conduit/Theme.swift (ConduitBackdrop).
 */
@Composable
fun ConduitBackdrop(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ConduitColors.Background)
    ) {
        // warm amber glow at top (approximate of iOS drifting glows)
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            ConduitColors.Accent.copy(alpha = 0.22f),
                            ConduitColors.Accent.copy(alpha = 0.08f),
                            Color.Transparent,
                        ),
                        center = Offset(0.35f, 0.05f),
                        radius = 1200f,
                    )
                )
        )
        // subtle blue aura lower-right-ish (from iOS aura)
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            ConduitColors.Aura.copy(alpha = 0.12f),
                            Color.Transparent,
                        ),
                        center = Offset(0.75f, 0.6f),
                        radius = 900f,
                    )
                )
        )
        content()
    }
}
