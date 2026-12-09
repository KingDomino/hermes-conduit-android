package app.conduit.android.ui

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import app.conduit.android.data.BotDrop
import app.conduit.android.data.DragBounds

/**
 * One drag on Bots Home (iOS drag and drop of a portrait): which bot is held, where the finger
 * is in root coordinates, and every tile's and heading's place so the drop can find its target.
 * A long press that lets go without moving still opens the bot's menu, as before.
 */
class BotDragState {
    val bounds = mutableStateMapOf<String, DragBounds>()
    var dragging by mutableStateOf<String?>(null)
    var pointer by mutableStateOf(Offset.Zero)

    /** The tile or heading the finger is over now, as a [BotDrop] key. */
    val targetKey: String?
        get() = dragging?.let { BotDrop.targetKey(bounds, pointer.x, pointer.y, it) }

    companion object {
        /** A press that moves less than this (px) before letting go is a long press, not a drag. */
        const val MOVE_SLOP = 16f
    }
}

/** Registers a tile or heading as a place a portrait can be dropped, and removes it when it leaves the screen. */
@Composable
fun Modifier.botDropTarget(key: String, drag: BotDragState?): Modifier {
    if (drag == null) return this
    DisposableEffect(key) { onDispose { drag.bounds.remove(key) } }
    return this.onGloballyPositioned { coordinates ->
        val r = coordinates.boundsInRoot()
        drag.bounds[key] = DragBounds(r.left, r.top, r.right, r.bottom)
    }
}

/** A portrait that a long press then a drag picks up; letting go without moving opens its menu. */
@Composable
fun Modifier.botDragSource(
    bot: String,
    drag: BotDragState?,
    onMenu: () -> Unit,
    onDrop: (String?) -> Unit,
): Modifier {
    if (drag == null) return this
    var moved by remember(bot) { mutableStateOf(0f) }
    return this
        .alpha(if (drag.dragging == bot) 0.45f else 1f)
        .pointerInput(bot) {
            detectDragGesturesAfterLongPress(
                onDragStart = { start ->
                    val origin = drag.bounds[BotDrop.botKey(bot)]
                    drag.pointer = Offset((origin?.left ?: 0f) + start.x, (origin?.top ?: 0f) + start.y)
                    drag.dragging = bot
                    moved = 0f
                },
                onDrag = { change, delta ->
                    change.consume()
                    drag.pointer += delta
                    moved += kotlin.math.abs(delta.x) + kotlin.math.abs(delta.y)
                },
                onDragEnd = {
                    val target = drag.targetKey
                    drag.dragging = null
                    if (moved < BotDragState.MOVE_SLOP) onMenu() else onDrop(target)
                },
                onDragCancel = { drag.dragging = null },
            )
        }
}
