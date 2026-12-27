package dev.stackfall.input

import dev.stackfall.engine.Input
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign

/**
 * Turns raw touch points into game [Input]s: drag to move, tap to rotate, drag down to soft drop,
 * flick down to hard drop, and drag up to hold. See APP.md section 8.
 *
 * Pure Kotlin with no Android imports so it can be unit-tested on the JVM. Coordinates are in
 * pixels with y growing downward. Time is in milliseconds.
 *
 * @param widthPx width of the play area in pixels, used to pick the rotation side of a tap.
 * @param cellWidthPx width of one board cell in pixels, the unit of the horizontal step distances.
 * @param density screen density, used to convert the dp constants to pixels.
 * @throws IllegalArgumentException if width or cell width is below 1 px, or density is not above zero.
 */
class GestureController(
    private val widthPx: Float,
    private val cellWidthPx: Float,
    private val density: Float,
) {
    init {
        require(widthPx >= 1f && cellWidthPx >= 1f && density > 0f)
    }

    private var startX = 0f
    private var startY = 0f
    private var startTime = 0L
    private var anchorX = 0f
    private var axis = Axis.UNDECIDED
    private var steppedSideways = false
    private var softDropStartTime: Long? = null
    private var holdEmitted = false
    private val samples = mutableListOf<Sample>()

    /** Starts a new gesture at ([x], [y]). Emits nothing. */
    fun onDown(x: Float, y: Float, timeMs: Long): List<Input> {
        reset()
        startX = x
        startY = y
        startTime = timeMs
        anchorX = x
        addSample(timeMs, y)
        return emptyList()
    }

    /** Handles a pointer move to ([x], [y]) and returns the inputs it produces. */
    fun onMove(x: Float, y: Float, timeMs: Long): List<Input> {
        if (holdEmitted) return emptyList()
        addSample(timeMs, y)
        val out = mutableListOf<Input>()
        if (axis == Axis.UNDECIDED && hypot(x - startX, y - startY) >= TOUCH_SLOP_DP * density) {
            axis = if (abs(x - startX) >= abs(y - startY)) Axis.HORIZONTAL else Axis.VERTICAL
        }
        when (axis) {
            Axis.HORIZONTAL -> horizontalMove(x, out)
            Axis.VERTICAL -> verticalMove(y, timeMs, out)
            Axis.UNDECIDED -> Unit
        }
        return out
    }

    /**
     * Ends the gesture at ([x], [y]) and returns the inputs it produces. The gesture is over
     * afterwards. [x] is accepted for symmetry with [onDown] and [onMove]; only [y] is used.
     */
    fun onUp(x: Float, y: Float, timeMs: Long): List<Input> {
        val out = mutableListOf<Input>()
        if (!holdEmitted) {
            addSample(timeMs, y)
            if (softDropStartTime != null) out += Input.SoftDropReleased
            if (axis == Axis.UNDECIDED && timeMs - startTime <= TAP_MAX_MS) {
                out += if (startX < widthPx / 3f) Input.RotateCcw else Input.RotateCw
            }
            if (axis == Axis.VERTICAL) liftInput(y, timeMs)?.let { out += it }
        }
        reset()
        return out
    }

    /** Cancels the gesture. Releases soft drop if it was held. */
    fun onCancel(): List<Input> {
        val out = if (softDropStartTime != null) listOf<Input>(Input.SoftDropReleased) else emptyList()
        reset()
        return out
    }

    /**
     * The first step is shorter than the later ones. The anchor moves by exactly the distance of
     * each step (never to the finger), so reversing takes a full step and jitter cannot flicker.
     */
    private fun horizontalMove(x: Float, out: MutableList<Input>) {
        if (!steppedSideways) {
            val firstStep = FIRST_STEP_CELLS * cellWidthPx
            if (abs(x - startX) < firstStep) return
            steppedSideways = true
            val direction = sign(x - startX)
            out.addStep(direction)
            anchorX = startX + direction * firstStep
        }
        val step = STEP_CELLS * cellWidthPx
        while (abs(x - anchorX) >= step) {
            val direction = sign(x - anchorX)
            out.addStep(direction)
            anchorX += direction * step
        }
    }

    private fun MutableList<Input>.addStep(direction: Float) {
        if (direction > 0f) {
            add(Input.MoveRightPressed)
            add(Input.MoveRightReleased)
        } else {
            add(Input.MoveLeftPressed)
            add(Input.MoveLeftReleased)
        }
    }

    private fun verticalMove(y: Float, timeMs: Long, out: MutableList<Input>) {
        if (softDropStartTime != null) return
        if (isHold(y)) {
            out += Input.Hold
            holdEmitted = true
        } else if (y - startY >= SOFT_DROP_START_DP * density) {
            out += Input.SoftDropPressed
            softDropStartTime = timeMs
        }
    }

    private fun isHold(y: Float): Boolean = softDropStartTime == null && startY - y >= HOLD_DISTANCE_DP * density

    private fun liftInput(y: Float, timeMs: Long): Input? = when {
        isHold(y) -> Input.Hold
        isHardDrop(y, timeMs) -> Input.HardDrop
        else -> null
    }

    private fun isHardDrop(y: Float, timeMs: Long): Boolean {
        val dropStart = softDropStartTime
        val isSlowDrop = dropStart != null && timeMs - dropStart >= SOFT_DROP_COMMIT_MS
        return !isSlowDrop &&
            y - startY >= FLICK_MIN_DISTANCE_DP * density &&
            liftSpeedDpPerS() >= FLICK_MIN_VELOCITY_DP_PER_S
    }

    /**
     * Downward speed at the lift: the largest mean speed from a sample at least
     * [VELOCITY_MIN_SPAN_MS] old to the lift point, so neither a rest before the swipe nor a
     * slight slow-down before the lift hides the swipe. Falls back to the oldest sample.
     */
    private fun liftSpeedDpPerS(): Float {
        val lift = samples.last()
        val spanned = samples.filter { lift.timeMs - it.timeMs >= VELOCITY_MIN_SPAN_MS }
        return spanned.ifEmpty { listOf(samples.first()) }.maxOf { speedDpPerS(it, lift) }
    }

    private fun speedDpPerS(from: Sample, to: Sample): Float {
        if (to.timeMs == from.timeMs) return 0f
        return (to.y - from.y) / (to.timeMs - from.timeMs) * 1000f / density
    }

    private fun addSample(timeMs: Long, y: Float) {
        samples += Sample(timeMs, y)
        samples.removeAll { it.timeMs < timeMs - VELOCITY_WINDOW_MS }
    }

    private fun reset() {
        axis = Axis.UNDECIDED
        steppedSideways = false
        softDropStartTime = null
        holdEmitted = false
        samples.clear()
    }

    private enum class Axis { UNDECIDED, HORIZONTAL, VERTICAL }

    private data class Sample(val timeMs: Long, val y: Float)

    private companion object {
        private const val TOUCH_SLOP_DP = 8f
        private const val TAP_MAX_MS = 250L
        private const val SOFT_DROP_START_DP = 20f
        private const val FIRST_STEP_CELLS = 0.4f
        private const val STEP_CELLS = 0.75f
        private const val HOLD_DISTANCE_DP = 32f
        private const val FLICK_MIN_DISTANCE_DP = 28f
        private const val FLICK_MIN_VELOCITY_DP_PER_S = 500f
        private const val VELOCITY_WINDOW_MS = 120L
        private const val VELOCITY_MIN_SPAN_MS = 40L
        private const val SOFT_DROP_COMMIT_MS = 300L
    }
}
