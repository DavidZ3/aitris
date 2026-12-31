package dev.stackfall.input

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import dev.stackfall.engine.Input

/**
 * Feeds touch gestures on the game screen into a [GestureController] and reports the resulting
 * [Input]s. Only the first pointer is tracked. Batched historical points are fed
 * to the controller before each current point. See APP.md section 8.
 *
 * A change of size or place of the area does not end a gesture, and does not count as movement of
 * the finger: the controller gets every point relative to where the area was on the screen when
 * the finger went down.
 *
 * Gestures are ignored until the area is at least 10 px wide and [cellWidthPx] is at least 1 px,
 * so a controller is never built from an unmeasured layout.
 *
 * @param cellWidthPx width of one cell of the well in pixels, measured by the caller. It is read
 * when a finger goes down and kept until that gesture ends.
 * @param onInput receives every input the gestures produce, in order.
 * @param sensitivity how far and fast a swipe has to be. Like the cell width it is read when a
 * finger goes down, so a change applies from the next gesture on.
 * @param onTouchStart called when a finger goes down, before any input of its gesture.
 */
fun Modifier.gameGestures(
    cellWidthPx: () -> Float,
    onInput: (Input) -> Unit,
    sensitivity: SwipeSensitivity = SwipeSensitivity.NORMAL,
    onTouchStart: () -> Unit = {},
): Modifier = this then GameGesturesElement(cellWidthPx, onInput, sensitivity, onTouchStart)

private data class GameGesturesElement(
    val cellWidthPx: () -> Float,
    val onInput: (Input) -> Unit,
    val sensitivity: SwipeSensitivity,
    val onTouchStart: () -> Unit,
) : ModifierNodeElement<GameGesturesNode>() {
    override fun create() = GameGesturesNode(cellWidthPx, onInput, sensitivity, onTouchStart)

    // Only the fields change: the pointer input is never restarted, so a running gesture goes on.
    override fun update(node: GameGesturesNode) {
        node.cellWidthPx = cellWidthPx
        node.onInput = onInput
        node.sensitivity = sensitivity
        node.onTouchStart = onTouchStart
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "gameGestures"
    }
}

/**
 * A node of its own, and not a plain `pointerInput`, because it has to ask where the area is on
 * the screen. Removing the modifier cancels the running gesture.
 */
private class GameGesturesNode(
    var cellWidthPx: () -> Float,
    var onInput: (Input) -> Unit,
    var sensitivity: SwipeSensitivity,
    var onTouchStart: () -> Unit,
) : DelegatingNode() {
    init {
        delegate(SuspendingPointerInputModifierNode { detectGameGestures() })
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private suspend fun PointerInputScope.detectGameGestures() {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val cellWidth = cellWidthPx()
            if (size.width < 10 || cellWidth < 1f) return@awaitEachGesture
            val controller = GestureController(
                widthPx = size.width.toFloat(),
                cellWidthPx = cellWidth,
                density = density,
                thresholds = GestureThresholds().scaledBy(sensitivity),
            )
            val originAtDown = areaOnScreen()
            try {
                onTouchStart()
                emit(controller.onDown(down.position.x, down.position.y, down.uptimeMillis))
                val id = down.id
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == id } ?: break
                    // A cancel arrives as a consumed up: the finger is gone, but it is not a lift.
                    if (!change.pressed && !change.changedToUp()) break
                    // Positions are relative to where the area is now. The historical points of
                    // this event are too, also those recorded before the area moved: Compose
                    // converts all of them when it delivers the event. So one shift fits them all.
                    val shift = areaOnScreen() - originAtDown
                    // Android batches the points between two frames; a fast swipe needs all of them.
                    change.historical.forEach {
                        val point = it.position + shift
                        emit(controller.onMove(point.x, point.y, it.uptimeMillis))
                    }
                    val point = change.position + shift
                    if (change.changedToUp()) {
                        emit(controller.onUp(point.x, point.y, change.uptimeMillis))
                        change.consume()
                        break
                    }
                    emit(controller.onMove(point.x, point.y, change.uptimeMillis))
                    change.consume()
                }
            } finally {
                // Releases a held soft drop when the gesture ends without an up (APP.md section 8).
                // After onUp the controller is reset, so this emits nothing in the normal case.
                emit(controller.onCancel())
            }
        }
    }

    /** The top left corner of the area on the screen. */
    private fun areaOnScreen(): Offset = requireLayoutCoordinates().localToScreen(Offset.Zero)

    private fun emit(inputs: List<Input>) = inputs.forEach { onInput(it) }
}
