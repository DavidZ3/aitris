package dev.stackfall.input

import dev.stackfall.engine.Input
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign

/**
 * Turns raw touch points into game [Input]s: drag to move, tap to rotate, drag down to soft drop,
 * flick down to hard drop, and drag up to hold. A sideways drag may turn down into a drop without
 * lifting the finger. See APP.md section 8.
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

    /** Where vertical movement is measured from: the start, or the pivot (the point of the latest step). */
    private var dropOrigin = Point(0f, 0f, 0L)
    private var anchorX = 0f
    private var axis = Axis.UNDECIDED
    private var steppedSideways = false
    private var steppedWhileSteep = false
    private var leftSlop = false
    private var softDropStartTime: Long? = null
    private var holdEmitted = false
    private var peakSpeedDpPerS = 0f

    /** The latest points of the finger, back to the newest one at least [HEADING_DISTANCE_DP] away. */
    private val trail = ArrayDeque<Point>()

    /** Only the points still needed for the peak speed, see [updatePeakSpeed]. */
    private val samples = ArrayDeque<Sample>()

    /** Starts a new gesture at ([x], [y]). Emits nothing. */
    fun onDown(x: Float, y: Float, timeMs: Long): List<Input> {
        reset()
        startX = x
        startY = y
        startTime = timeMs
        anchorX = x
        dropOrigin = Point(x, y, timeMs)
        trail.addLast(dropOrigin)
        updatePeakSpeed(timeMs, y)
        return emptyList()
    }

    /** Handles a pointer move to ([x], [y]) and returns the inputs it produces. */
    fun onMove(x: Float, y: Float, timeMs: Long): List<Input> {
        if (holdEmitted) return emptyList()
        updatePeakSpeed(timeMs, y)
        val out = mutableListOf<Input>()
        decideAxis(x, y)
        val steep = headingSteeplyDown(Point(x, y, timeMs))
        when (axis) {
            Axis.HORIZONTAL -> slideMove(x, y, timeMs, steep, out)
            Axis.VERTICAL -> verticalMove(y, timeMs, out)
            Axis.UNDECIDED -> Unit
        }
        return out
    }

    /**
     * Ends the gesture at ([x], [y]) and returns the inputs it produces. The gesture is over
     * afterwards. The lift point can decide the axis, so a swipe with few points still counts.
     */
    fun onUp(x: Float, y: Float, timeMs: Long): List<Input> {
        val out = mutableListOf<Input>()
        if (!holdEmitted) {
            updatePeakSpeed(timeMs, y)
            decideAxis(x, y)
            val steep = headingSteeplyDown(Point(x, y, timeMs))
            if (axis == Axis.HORIZONTAL) slideMove(x, y, timeMs, steep, out)
            if (softDropStartTime != null) out += Input.SoftDropReleased
            when (axis) {
                Axis.VERTICAL -> liftInput(x, y, timeMs)?.let { out += it }
                Axis.UNDECIDED -> if (!leftSlop && timeMs - startTime <= TAP_MAX_MS) {
                    out += if (startX < widthPx / 3f) Input.RotateCcw else Input.RotateCw
                }
                Axis.HORIZONTAL -> Unit
            }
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
     * Decides the axis once, as late as possible: only when an action is due, and preferring
     * sideways. A thumb sweeping sideways moves in an arc that often starts steeply upward, and a
     * wrong hold costs more than a repeated swipe. Leaving the slop circle ends the tap for good.
     */
    private fun decideAxis(x: Float, y: Float) {
        if (hypot(x - startX, y - startY) >= TOUCH_SLOP_DP * density) leftSlop = true
        if (axis != Axis.UNDECIDED || !leftSlop) return
        val sideways = abs(x - startX)
        val up = startY - y
        val vertical = abs(up)
        val ratio = if (up > 0f) SIDEWAYS_PER_UP else SIDEWAYS_PER_DOWN
        val actionDistance = (if (up > 0f) HOLD_DISTANCE_DP else SOFT_DROP_START_DP) * density
        axis = when {
            sideways >= FIRST_STEP_CELLS * cellWidthPx && sideways >= ratio * vertical -> Axis.HORIZONTAL
            vertical >= actionDistance && sideways < ratio * vertical -> Axis.VERTICAL
            else -> Axis.UNDECIDED
        }
    }

    /**
     * Steps sideways, or, on a point where no step fires, switches to dropping once the finger has
     * gone mostly down from the pivot. The switch is one way, so a slow drop cannot slide the
     * piece, and there is none upward: a sideways gesture never holds.
     */
    private fun slideMove(x: Float, y: Float, timeMs: Long, steep: Boolean, out: MutableList<Input>) {
        val before = out.size
        horizontalMove(x, out)
        if (out.size > before) {
            if (steep) steppedWhileSteep = true
            movePivot(Point(x, y, timeMs))
            return
        }
        val down = y - dropOrigin.y
        if (down >= AXIS_SWITCH_DP * density && down >= AXIS_SWITCH_RATIO * abs(x - dropOrigin.x)) {
            axis = Axis.VERTICAL
            verticalMove(y, timeMs, out)
        }
    }

    /**
     * Adds [now] to the trail and returns whether the finger came to it heading more than 45 degrees
     * downward, judged from the newest earlier point at least [HEADING_DISTANCE_DP] away (or the
     * oldest one kept). A step taken on such a heading may be a slanted flick drifting into the next
     * column. Every point goes in, also while the axis is undecided.
     */
    private fun headingSteeplyDown(now: Point): Boolean {
        trail.addLast(now)
        var from = trail.lastIndex - 1
        while (from > 0 && hypot(now.x - trail[from].x, now.y - trail[from].y) < HEADING_DISTANCE_DP * density) from--
        repeat(from) { trail.removeFirst() }
        return now.y - trail.first().y > abs(now.x - trail.first().x)
    }

    /** The drop speed restarts here, so that nothing before the pivot counts. */
    private fun movePivot(pivot: Point) {
        dropOrigin = pivot
        peakSpeedDpPerS = 0f
        samples.clear()
        samples.addLast(Sample(pivot.timeMs, pivot.y))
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
        } else if (y - dropOrigin.y >= SOFT_DROP_START_DP * density) {
            out += Input.SoftDropPressed
            softDropStartTime = timeMs
        }
    }

    private fun isHold(y: Float): Boolean = softDropStartTime == null && dropOrigin.y - y >= HOLD_DISTANCE_DP * density

    private fun liftInput(x: Float, y: Float, timeMs: Long): Input? = when {
        isHold(y) -> Input.Hold
        isHardDrop(x, y, timeMs) -> Input.HardDrop
        else -> null
    }

    /**
     * A lift that ended mostly sideways never drops: a sideways swipe may start downward. Nor does a
     * slide that stepped while heading steeply down: the piece may be in the wrong column.
     */
    private fun isHardDrop(x: Float, y: Float, timeMs: Long): Boolean {
        val dropStart = softDropStartTime
        val isSlowDrop = dropStart != null && timeMs - dropStart >= SOFT_DROP_COMMIT_MS
        return !isSlowDrop &&
            !steppedWhileSteep &&
            abs(x - dropOrigin.x) < SIDEWAYS_PER_DOWN * (y - dropOrigin.y) &&
            y - dropOrigin.y >= FLICK_MIN_DISTANCE_DP * density &&
            gestureSpeedDpPerS(y, timeMs) >= FLICK_MIN_VELOCITY_DP_PER_S
    }

    /**
     * Keeps the largest downward mean speed over a stretch of at least [VELOCITY_MIN_SPAN_MS]:
     * each new point is compared with the newest earlier point that is at least that much older.
     * Points older than that one can never be compared again (time only grows), so they are
     * dropped and a long hold does not collect samples.
     *
     * A touch screen reports nothing while the finger is still. So after a longer silence the old
     * position counts as still held [VELOCITY_MIN_SPAN_MS] before the new point, and a rest does
     * not dilute the flick that follows it.
     */
    private fun updatePeakSpeed(timeMs: Long, y: Float) {
        val previous = samples.lastOrNull()
        if (previous != null && timeMs - previous.timeMs > VELOCITY_MIN_SPAN_MS) {
            samples.addLast(Sample(timeMs - VELOCITY_MIN_SPAN_MS, previous.y))
        }
        val newest = Sample(timeMs, y)
        samples.addLast(newest)
        while (samples.size > 1 && timeMs - samples[1].timeMs >= VELOCITY_MIN_SPAN_MS) samples.removeFirst()
        val from = samples.first()
        if (timeMs - from.timeMs >= VELOCITY_MIN_SPAN_MS) {
            peakSpeedDpPerS = maxOf(peakSpeedDpPerS, speedDpPerS(from, newest))
        }
    }

    /** The peak speed, or the mean from the drop origin to the lift when that is shorter than the span. */
    private fun gestureSpeedDpPerS(liftY: Float, liftTimeMs: Long): Float =
        if (liftTimeMs - dropOrigin.timeMs < VELOCITY_MIN_SPAN_MS) {
            speedDpPerS(Sample(dropOrigin.timeMs, dropOrigin.y), Sample(liftTimeMs, liftY))
        } else {
            peakSpeedDpPerS
        }

    private fun speedDpPerS(from: Sample, to: Sample): Float {
        if (to.timeMs == from.timeMs) return 0f
        return (to.y - from.y) / (to.timeMs - from.timeMs) * 1000f / density
    }

    private fun reset() {
        axis = Axis.UNDECIDED
        steppedSideways = false
        steppedWhileSteep = false
        trail.clear()
        leftSlop = false
        softDropStartTime = null
        holdEmitted = false
        peakSpeedDpPerS = 0f
        samples.clear()
    }

    private enum class Axis { UNDECIDED, HORIZONTAL, VERTICAL }

    private data class Sample(val timeMs: Long, val y: Float)

    private data class Point(val x: Float, val y: Float, val timeMs: Long)

    private companion object {
        private const val TOUCH_SLOP_DP = 10f
        private const val TAP_MAX_MS = 250L
        private const val SOFT_DROP_START_DP = 20f
        private const val FIRST_STEP_CELLS = 0.4f
        private const val STEP_CELLS = 0.75f
        private const val SIDEWAYS_PER_UP = 0.6f
        private const val SIDEWAYS_PER_DOWN = 0.75f
        private const val HOLD_DISTANCE_DP = 32f
        private const val FLICK_MIN_DISTANCE_DP = 28f
        private const val FLICK_MIN_VELOCITY_DP_PER_S = 300f
        private const val VELOCITY_MIN_SPAN_MS = 40L
        private const val SOFT_DROP_COMMIT_MS = 200L
        private const val AXIS_SWITCH_DP = 28f
        private const val AXIS_SWITCH_RATIO = 2f
        private const val HEADING_DISTANCE_DP = 10f
    }
}
