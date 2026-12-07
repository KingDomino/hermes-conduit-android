package app.conduit.android.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import app.conduit.android.ui.theme.ConduitColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * iOS shows every control on these screens; the Android port keeps the
 * controls in place and says this, briefly, for one whose feature isn't built
 * yet (owner decision 2026-12-07). One shared helper, never fake data or a
 * pretend action.
 */
object ComingSoon {
    const val MESSAGE = "Coming soon"

    private val _visible = MutableStateFlow(false)
    val visible: StateFlow<Boolean> = _visible.asStateFlow()

    fun show() {
        _visible.value = true
    }

    fun hide() {
        _visible.value = false
    }
}

/** The one shared placeholder: a control that isn't built yet calls this. */
fun comingSoon() = ComingSoon.show()

/** Draws the shared "Coming soon" capsule over a screen for a moment. */
@Composable
fun ComingSoonHost(modifier: Modifier = Modifier) {
    val visible by ComingSoon.visible.collectAsState()
    LaunchedEffect(visible) {
        if (visible) {
            delay(1600)
            ComingSoon.hide()
        }
    }
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ConduitColors.SurfaceVariant.copy(alpha = 0.96f),
                modifier = Modifier.navigationBarsPadding().padding(bottom = 96.dp),
                shadowElevation = 8.dp,
            ) {
                Text(
                    text = ComingSoon.MESSAGE,
                    color = ConduitColors.TextPrimary,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                )
            }
        }
    }
}
