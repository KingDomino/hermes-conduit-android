package app.conduit.android.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Minimal hand-built icons (no `material-icons` dependency). Every use inside
 * an `IconButton` must also carry a `contentDescription`.
 */
object ConduitIcons {

    val ArrowBack: ImageVector = build("ArrowBack") {
        moveTo(20f, 11f); horizontalLineTo(7.83f); lineTo(13.42f, 5.41f)
        lineTo(12f, 4f); lineTo(4f, 12f); lineTo(12f, 20f); lineTo(13.41f, 18.59f)
        lineTo(7.83f, 13f); horizontalLineTo(20f); close()
    }

    val Add: ImageVector = build("Add") {
        moveTo(19f, 13f); horizontalLineTo(13f); verticalLineTo(19f)
        horizontalLineTo(11f); verticalLineTo(13f); horizontalLineTo(5f)
        verticalLineTo(11f); horizontalLineTo(11f); verticalLineTo(5f)
        horizontalLineTo(13f); verticalLineTo(11f); horizontalLineTo(19f); close()
    }

    val Send: ImageVector = build("Send") {
        moveTo(2.01f, 21f); lineTo(23f, 12f); lineTo(2.01f, 3f); lineTo(2f, 10f)
        lineTo(15f, 12f); lineTo(2f, 14f); close()
    }

    val Stop: ImageVector = build("Stop") {
        moveTo(6f, 6f); horizontalLineTo(18f); verticalLineTo(18f); horizontalLineTo(6f); close()
    }

    val MoreVert: ImageVector = build("MoreVert") {
        dot(12f, 5f); dot(12f, 12f); dot(12f, 19f)
    }

    val Refresh: ImageVector = build("Refresh") {
        // circular-ish arrow
        moveTo(17.65f, 6.35f)
        lineTo(19f, 5f); verticalLineTo(3f); horizontalLineTo(21f); lineTo(19f, 5f)
        arcTo(9f, 9f, 0f, isMoreThanHalf = true, isPositiveArc = false, x1 = 19f, y1 = 12f)
        horizontalLineTo(17f); lineTo(17.65f, 6.35f); close()
        moveTo(4f, 12f); arcTo(9f, 9f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 19f, y1 = 12f); close()
    }

    private fun PathBuilder.dot(cx: Float, cy: Float, r: Float = 2f) {
        moveTo(cx - r, cy); arcTo(r, r, 0f, false, true, cx + r, cy); arcTo(r, r, 0f, false, true, cx - r, cy); close()
    }

    private fun build(name: String, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.Black), pathBuilder = block)
        }.build()
}
