package dev.aitris.input

import android.os.Build
import android.view.MotionEvent
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import dev.aitris.engine.Input

/**
 * Feeds touch gestures on the game screen into a [GestureController] for each finger and reports the
 * resulting [Input]s. Which fingers count when several are down is up to [FingerGestures]. Batched
 * historical points are fed to the controller before each current point. See APP.md section 8.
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
 * @param onInput receives every input the gestures produce, in order, and the finger it comes from: a
 * number that no other finger has while this one is down.
 * @param sensitivity how far and fast a swipe has to be. Like the cell width it is read when a
 * finger goes down, so a change applies from the next gesture on.
 * @param onTouchStart called when a finger goes down, also a second one, before any input of its gesture.
 */
fun Modifier.gameGestures(
    cellWidthPx: () -> Float,
    onInput: (finger: Long, input: Input) -> Unit,
    sensitivity: SwipeSensitivity = SwipeSensitivity.NORMAL,
    onTouchStart: (finger: Long) -> Unit = {},
): Modifier = this then GameGesturesElement(cellWidthPx, onInput, sensitivity, onTouchStart)

private data class GameGesturesElement(
    val cellWidthPx: () -> Float,
    val onInput: (finger: Long, input: Input) -> Unit,
    val sensitivity: SwipeSensitivity,
    val onTouchStart: (finger: Long) -> Unit,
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
 * the screen. Removing the modifier cancels the running gestures.
 */
private class GameGesturesNode(
    var cellWidthPx: () -> Float,
    var onInput: (finger: Long, input: Input) -> Unit,
    var sensitivity: SwipeSensitivity,
    var onTouchStart: (finger: Long) -> Unit,
) : DelegatingNode() {
    init {
        delegate(SuspendingPointerInputModifierNode { detectGameGestures() })
    }

    private suspend fun PointerInputScope.detectGameGestures() {
        // The lambda reads the field each time, so that a replaced onInput takes over within a gesture.
        val gestures = FingerGestures { finger, input -> onInput(finger, input) }
        val areaAtDown = mutableMapOf<PointerId, Offset>()
        awaitPointerEventScope {
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val changes = event.changes
                    for (change in changes) {
                        if (change.changedToDownIgnoreConsumed()) {
                            startGesture(change, gestures, areaAtDown)
                        } else {
                            continueGesture(change, event.isLiftRejected(), gestures, areaAtDown)
                        }
                    }
                    // An event has every finger on the area. One that is missing is gone without a lift.
                    val gone = areaAtDown.keys.filter { id -> changes.none { it.id == id } }
                    gone.forEach {
                        areaAtDown -= it
                        gestures.onCancel(it.value)
                    }
                }
            } finally {
                // When the modifier is removed, Compose cancels every finger first, which has released a held
                // soft drop already. This is for an end without such a cancel (APP.md section 8).
                gestures.cancelAll()
            }
        }
    }

    private fun PointerInputScope.startGesture(
        down: PointerInputChange,
        gestures: FingerGestures,
        areaAtDown: MutableMap<PointerId, Offset>,
    ) {
        val cellWidth = cellWidthPx()
        if (size.width < 10 || cellWidth < 1f) return
        val controller = GestureController(
            widthPx = size.width.toFloat(),
            cellWidthPx = cellWidth,
            density = density,
            thresholds = GestureThresholds().scaledBy(sensitivity),
        )
        areaAtDown[down.id] = areaOnScreen()
        onTouchStart(down.id.value)
        gestures.onDown(down.id.value, controller, down.position.x, down.position.y, down.uptimeMillis)
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun continueGesture(
        change: PointerInputChange,
        isLiftRejected: Boolean,
        gestures: FingerGestures,
        areaAtDown: MutableMap<PointerId, Offset>,
    ) {
        val originAtDown = areaAtDown[change.id] ?: return
        val finger = change.id.value
        if (!change.pressed) areaAtDown -= change.id
        // A cancel arrives as a consumed up: the finger is gone, but it is not a lift.
        if (!change.pressed && (isLiftRejected || !change.changedToUp())) {
            gestures.onCancel(finger)
            return
        }
        // Positions are relative to where the area is now. The historical points of
        // this event are too, also those recorded before the area moved: Compose
        // converts all of them when it delivers the event. So one shift fits them all.
        val shift = areaOnScreen() - originAtDown
        // Android batches the points between two frames; a fast swipe needs all of them.
        change.historical.forEach {
            val point = it.position + shift
            gestures.onMove(finger, point.x, point.y, it.uptimeMillis)
        }
        val point = change.position + shift
        if (change.pressed) {
            gestures.onMove(finger, point.x, point.y, change.uptimeMillis)
        } else {
            gestures.onUp(finger, point.x, point.y, change.uptimeMillis)
        }
        change.consume()
    }

    /**
     * Whether the system took back the finger that goes up in this event, as when a palm touched the
     * screen. That happens to one finger of several, and Compose reports it as a lift. For the last
     * finger the system sends a cancel, which Compose does tell apart.
     */
    private fun PointerEvent.isLiftRejected(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ((motionEvent?.flags ?: 0) and MotionEvent.FLAG_CANCELED) != 0

    /** The top left corner of the area on the screen. */
    private fun areaOnScreen(): Offset = requireLayoutCoordinates().localToScreen(Offset.Zero)
}
