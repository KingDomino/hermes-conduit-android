package app.conduit.android.ui

import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Minimal hand-built icons (no `material-icons` dependency). Every use inside
 * an `IconButton` must also carry a `contentDescription`.
 *
 * Icon mappings (iOS SF Symbols → Material Symbols via material-icons-extended), for reference:
 * - magnifyingglass → Icons.Filled.Search (or Search)
 * - bubble.left.and.bubble.right → Icons.AutoMirrored.Filled.Forum / ChatBubbleOutline
 * - gearshape / slider.horizontal.3 → Icons.Filled.Settings / Icons.Filled.Tune
 * - square.and.pencil → Icons.Filled.EditNote / Icons.Filled.Edit
 * - folder → Icons.Filled.Folder
 * - square.grid.2x2 → Icons.Filled.GridView
 * - line.3.horizontal.decrease → Icons.Filled.FilterList
 * - doc.on.doc → Icons.Filled.ContentCopy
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

    val ArrowUp: ImageVector = build("ArrowUp") {
        moveTo(12f, 4f); lineTo(19f, 11f); lineTo(17.6f, 12.4f)
        lineTo(13f, 7.8f); verticalLineTo(20f); horizontalLineTo(11f)
        verticalLineTo(7.8f); lineTo(6.4f, 12.4f); lineTo(5f, 11f); close()
    }

    val Stop: ImageVector = build("Stop") {
        moveTo(6f, 6f); horizontalLineTo(18f); verticalLineTo(18f); horizontalLineTo(6f); close()
    }

    val MoreVert: ImageVector = build("MoreVert") {
        dot(12f, 5f); dot(12f, 12f); dot(12f, 19f)
    }

    val Settings: ImageVector = androidx.compose.material.icons.Icons.Filled.Settings

    val Search: ImageVector = build("Search") {
        moveTo(10.5f, 3f); arcTo(7.5f, 7.5f, 0f, true, true, 10.5f, 18f); arcTo(7.5f, 7.5f, 0f, true, true, 10.5f, 3f); close()
        moveTo(16f, 16f); lineTo(21f, 21f)
    }

    val Copy: ImageVector = build("Copy") {
        moveTo(9f, 9f); horizontalLineTo(21f); verticalLineTo(21f); horizontalLineTo(9f); close()
        moveTo(3f, 3f); horizontalLineTo(15f); verticalLineTo(5f); horizontalLineTo(3f); close()
        moveTo(3f, 5f); verticalLineTo(15f); horizontalLineTo(5f); verticalLineTo(5f); close()
    }

    val Chat: ImageVector = build("Chat") {
        moveTo(4f, 4f); horizontalLineTo(20f); arcTo(2f, 2f, 0f, false, true, 22f, 6f); verticalLineTo(14f)
        arcTo(2f, 2f, 0f, false, true, 20f, 16f); horizontalLineTo(8f); lineTo(4f, 20f); verticalLineTo(16f)
        arcTo(2f, 2f, 0f, false, true, 2f, 14f); verticalLineTo(6f); arcTo(2f, 2f, 0f, false, true, 4f, 4f); close()
    }

    val Refresh: ImageVector = build("Refresh") {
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
