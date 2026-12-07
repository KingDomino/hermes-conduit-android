package app.conduit.android.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Hand-built icons matching iOS's SF Symbols, which are thin outlines at
 * regular weight. Every use inside an `IconButton` must also carry a
 * `contentDescription`.
 *
 * SF Symbol → this object (iOS source in brackets):
 * - magnifyingglass → [Search] (V2ChatsView.swift:2627)
 * - folder → [Folder] (V2ChatsView.swift:908)
 * - square.grid.2x2 → [Grid] (V2ChatsView.swift:922)
 * - line.3.horizontal.decrease → [Filter] (V2ChatsView.swift:1135)
 * - square.and.pencil → [Compose] (V2ChatsView.swift:953)
 * - bubble.left.and.bubble.right → [Tabs] (V2Shell.swift:2501)
 * - bubble.left.fill → [Chat] (V2SessionRow.swift:119, a row's source)
 * - checklist → [Checklist] (V2Shell tab)
 * - person.2 → [People] (V2Shell tab)
 * - slider.horizontal.3 → [Sliders] (V2Shell tab)
 * - chevron.backward / chevron.right → [ChevronBack], [ChevronRight]
 * - chevron.down (turned right when collapsed) → [ChevronDown]
 */
object ConduitIcons {

    /** `chevron.backward`, 17 pt semibold in the chat toolbar. */
    val ChevronBack: ImageVector = outline("ChevronBack", 2.2f) {
        moveTo(15f, 4.5f); lineTo(7.5f, 12f); lineTo(15f, 19.5f)
    }

    val ChevronRight: ImageVector = outline("ChevronRight", 2.2f) {
        moveTo(9f, 4.5f); lineTo(16.5f, 12f); lineTo(9f, 19.5f)
    }

    val ChevronDown: ImageVector = outline("ChevronDown", 2.2f) {
        moveTo(4.5f, 9f); lineTo(12f, 16.5f); lineTo(19.5f, 9f)
    }

    /** `xmark`. */
    val Xmark: ImageVector = outline("Xmark", 2f) {
        moveTo(6f, 6f); lineTo(18f, 18f)
        moveTo(18f, 6f); lineTo(6f, 18f)
    }

    /** The error chevron iOS rotates 90° when a section opens. */
    val Disclosure: ImageVector = ChevronRight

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

    /** `magnifyingglass`: a 6.5 pt ring and its handle. */
    val Search: ImageVector = outline("Search", 2.1f) {
        moveTo(17f, 10.5f)
        arcTo(6.5f, 6.5f, 0f, true, true, 4f, 10.5f)
        arcTo(6.5f, 6.5f, 0f, true, true, 17f, 10.5f)
        close()
        moveTo(15.3f, 15.3f); lineTo(20.5f, 20.5f)
    }

    /** `folder`: the tab along the top edge. */
    val Folder: ImageVector = outline("Folder", 2f) {
        moveTo(3.2f, 7.6f)
        arcTo(2.6f, 2.6f, 0f, false, true, 5.8f, 5f)
        horizontalLineTo(9.2f)
        lineTo(11.4f, 7.6f)
        horizontalLineTo(18.2f)
        arcTo(2.6f, 2.6f, 0f, false, true, 20.8f, 10.2f)
        verticalLineTo(17.4f)
        arcTo(2.6f, 2.6f, 0f, false, true, 18.2f, 20f)
        horizontalLineTo(5.8f)
        arcTo(2.6f, 2.6f, 0f, false, true, 3.2f, 17.4f)
        close()
    }

    /** `square.grid.2x2`: four rounded squares. */
    val Grid: ImageVector = outline("Grid", 2f) {
        roundSquare(4f, 4f, 7f, 2.2f)
        roundSquare(13f, 4f, 7f, 2.2f)
        roundSquare(4f, 13f, 7f, 2.2f)
        roundSquare(13f, 13f, 7f, 2.2f)
    }

    /** `line.3.horizontal.decrease`: three lines, longest on top. */
    val Filter: ImageVector = outline("Filter", 2f) {
        moveTo(4f, 6.5f); horizontalLineTo(20f)
        moveTo(6.5f, 12f); horizontalLineTo(17.5f)
        moveTo(9.5f, 17.5f); horizontalLineTo(14.5f)
    }

    /** `square.and.pencil`: the squared page and the pencil across its corner. */
    val Compose: ImageVector = outline("Compose", 1.9f) {
        moveTo(16f, 4.4f)
        horizontalLineTo(6.4f)
        arcTo(2.4f, 2.4f, 0f, false, false, 4f, 6.8f)
        verticalLineTo(17.6f)
        arcTo(2.4f, 2.4f, 0f, false, false, 6.4f, 20f)
        horizontalLineTo(17.2f)
        arcTo(2.4f, 2.4f, 0f, false, false, 19.6f, 17.6f)
        verticalLineTo(11f)
        moveTo(13.4f, 16.2f)
        lineTo(20.2f, 9.4f)
        lineTo(22f, 11.2f)
        lineTo(15.2f, 18f)
        close()
    }

    /** `bubble.left.fill`: the row's source icon, a filled bubble with its tail. */
    val Chat: ImageVector = build("Chat") {
        moveTo(21.2f, 6.2f)
        arcTo(2.4f, 2.4f, 0f, false, false, 18.8f, 3.8f)
        horizontalLineTo(5.2f)
        arcTo(2.4f, 2.4f, 0f, false, false, 2.8f, 6.2f)
        verticalLineTo(14.4f)
        arcTo(2.4f, 2.4f, 0f, false, false, 5.2f, 16.8f)
        horizontalLineTo(7.6f)
        verticalLineTo(20.4f)
        lineTo(11.8f, 16.8f)
        horizontalLineTo(18.8f)
        arcTo(2.4f, 2.4f, 0f, false, false, 21.2f, 14.4f)
        close()
    }

    /** `bubble.left.and.bubble.right`: the Chats tab's two outlined bubbles. */
    val Tabs: ImageVector = outline("Tabs", 1.9f) {
        // The right bubble, behind.
        moveTo(12.2f, 4.4f)
        horizontalLineTo(18.9f)
        arcTo(2.5f, 2.5f, 0f, false, true, 21.4f, 6.9f)
        verticalLineTo(12.4f)
        arcTo(2.5f, 2.5f, 0f, false, true, 18.9f, 14.9f)
        horizontalLineTo(18f)
        verticalLineTo(17.8f)
        lineTo(15.1f, 14.9f)
        // The left bubble, in front and a little lower.
        moveTo(11.8f, 7.4f)
        horizontalLineTo(5.6f)
        arcTo(2.5f, 2.5f, 0f, false, false, 3.1f, 9.9f)
        verticalLineTo(15.4f)
        arcTo(2.5f, 2.5f, 0f, false, false, 5.6f, 17.9f)
        horizontalLineTo(6.2f)
        verticalLineTo(21f)
        lineTo(9.3f, 17.9f)
        horizontalLineTo(11.8f)
        arcTo(2.5f, 2.5f, 0f, false, false, 14.3f, 15.4f)
        verticalLineTo(9.9f)
        arcTo(2.5f, 2.5f, 0f, false, false, 11.8f, 7.4f)
        close()
    }

    /** `checklist`: three ticked rows. */
    val Checklist: ImageVector = outline("Checklist", 1.9f) {
        tickRow(3.6f, 6.2f)
        tickRow(3.6f, 12f)
        tickRow(3.6f, 17.8f)
    }

    /** `person.2`: two outlined people. */
    val People: ImageVector = outline("People", 1.9f) {
        // Front person.
        moveTo(10.6f, 5.2f)
        arcTo(3.4f, 3.4f, 0f, true, true, 3.8f, 5.2f)
        arcTo(3.4f, 3.4f, 0f, true, true, 10.6f, 5.2f)
        close()
        moveTo(2.6f, 19.4f)
        verticalLineTo(17.4f)
        arcTo(4.6f, 4.6f, 0f, false, true, 7.2f, 12.8f)
        horizontalLineTo(7.4f)
        arcTo(4.6f, 4.6f, 0f, false, true, 12f, 17.4f)
        verticalLineTo(19.4f)
        // The person behind.
        moveTo(16f, 5.8f)
        arcTo(3f, 3f, 0f, false, true, 16f, 11.8f)
        moveTo(16.4f, 13.4f)
        arcTo(4.4f, 4.4f, 0f, false, true, 21.4f, 17.8f)
        verticalLineTo(19.4f)
    }

    /** `slider.horizontal.3`: three lines with their knobs. */
    val Sliders: ImageVector = outline("Sliders", 1.9f) {
        moveTo(3.4f, 6.6f); horizontalLineTo(20.6f)
        moveTo(10.2f, 4.2f); verticalLineTo(9f)
        moveTo(3.4f, 12f); horizontalLineTo(20.6f)
        moveTo(15.6f, 9.6f); verticalLineTo(14.4f)
        moveTo(3.4f, 17.4f); horizontalLineTo(20.6f)
        moveTo(7.4f, 15f); verticalLineTo(19.8f)
    }

    val Copy: ImageVector = outline("Copy", 1.9f) {
        moveTo(9f, 9f); horizontalLineTo(20f); verticalLineTo(20f); horizontalLineTo(9f); close()
        moveTo(5f, 15f); verticalLineTo(4f); horizontalLineTo(16f)
    }

    val Refresh: ImageVector = outline("Refresh", 2f) {
        moveTo(20f, 12f)
        arcTo(8f, 8f, 0f, true, true, 17.2f, 6f)
        moveTo(17.4f, 3.2f); verticalLineTo(6.6f); horizontalLineTo(21f)
    }

    /** `checkmark.circle.fill`: a filled disc with the tick cut out. */
    val CheckCircle: ImageVector = ImageVector.Builder(
        name = "CheckCircle",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = SolidColor(Color.Black),
            pathFillType = androidx.compose.ui.graphics.PathFillType.EvenOdd,
        ) {
            circle(12f, 12f, 8f)
            moveTo(7.1f, 12.4f)
            lineTo(10.2f, 15.5f)
            lineTo(17.2f, 8.5f)
            lineTo(15.8f, 7.1f)
            lineTo(10.2f, 12.7f)
            lineTo(8.5f, 11f)
            close()
        }
    }.build()

    val Settings: ImageVector = Sliders

    /** `gearshape`, for the Settings rows. */
    val Gear: ImageVector = outline("Gear", 1.9f) {
        circle(12f, 12f, 3.2f)
        moveTo(12f, 2.8f); lineTo(12f, 5.2f)
        moveTo(12f, 18.8f); lineTo(12f, 21.2f)
        moveTo(2.8f, 12f); lineTo(5.2f, 12f)
        moveTo(18.8f, 12f); lineTo(21.2f, 12f)
        moveTo(5.5f, 5.5f); lineTo(7.2f, 7.2f)
        moveTo(16.8f, 16.8f); lineTo(18.5f, 18.5f)
        moveTo(18.5f, 5.5f); lineTo(16.8f, 7.2f)
        moveTo(7.2f, 16.8f); lineTo(5.5f, 18.5f)
    }

    private fun PathBuilder.roundSquare(x: Float, y: Float, size: Float, radius: Float) {
        moveTo(x + radius, y)
        horizontalLineTo(x + size - radius)
        arcTo(radius, radius, 0f, false, true, x + size, y + radius)
        verticalLineTo(y + size - radius)
        arcTo(radius, radius, 0f, false, true, x + size - radius, y + size)
        horizontalLineTo(x + radius)
        arcTo(radius, radius, 0f, false, true, x, y + size - radius)
        verticalLineTo(y + radius)
        arcTo(radius, radius, 0f, false, true, x + radius, y)
        close()
    }

    private fun PathBuilder.tickRow(x: Float, y: Float) {
        moveTo(x, y)
        lineTo(x + 1.8f, y + 1.8f)
        lineTo(x + 4.6f, y - 2f)
        moveTo(9f, y)
        horizontalLineTo(20.4f)
    }

    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx + r, cy)
        arcTo(r, r, 0f, true, true, cx - r, cy)
        arcTo(r, r, 0f, true, true, cx + r, cy)
        close()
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

    /** A stroked (outline) icon, as SF Symbols draws at regular weight. */
    private fun outline(
        name: String,
        width: Float,
        block: PathBuilder.() -> Unit,
    ): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathBuilder = block,
            )
        }.build()
}
