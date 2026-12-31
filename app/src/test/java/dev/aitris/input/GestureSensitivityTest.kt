package dev.stackfall.input

import dev.stackfall.engine.Input
import dev.stackfall.engine.Input.HardDrop
import dev.stackfall.engine.Input.Hold
import dev.stackfall.engine.Input.MoveLeftPressed
import dev.stackfall.engine.Input.MoveRightPressed
import dev.stackfall.engine.Input.MoveRightReleased
import dev.stackfall.engine.Input.RotateCw
import dev.stackfall.engine.Input.SoftDropPressed
import dev.stackfall.engine.Input.SoftDropReleased
import dev.stackfall.input.SwipeSensitivity.HIGH
import dev.stackfall.input.SwipeSensitivity.LOW
import dev.stackfall.input.SwipeSensitivity.NORMAL
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What [SwipeSensitivity] changes in [GestureController] and what it leaves alone. Boundaries are
 * at density 2 with a 40 px cell (80 px for the steps), and are probed [NUDGE] on either side.
 */
class GestureSensitivityTest {

    private fun controller(level: SwipeSensitivity, cellWidthPx: Float = 40f, density: Float = 2f) =
        GestureController(1080f, cellWidthPx, density, GestureThresholds().scaledBy(level))

    /** The scaled thresholds in pixels, written out so that a wrong table or factor shows. */
    private class Boundaries(
        val firstStep: Float,
        val secondStep: Float,
        val softDrop: Float,
        val hold: Float,
        val flickDistance: Float,
        /** Pixels per 40 ms at exactly the flick speed. */
        val flickSpeed: Float,
    )

    private val boundaries = mapOf(
        LOW to Boundaries(41.6f, 119.6f, 52f, 83.2f, 72.8f, 31.2f),
        NORMAL to Boundaries(32f, 92f, 40f, 64f, 56f, 24f),
        HIGH to Boundaries(24f, 69f, 40f, 64f, 56f, 24f),
    )

    private val hardDropped = listOf<Input>(SoftDropPressed, SoftDropReleased, HardDrop)
    private val softDropped = listOf<Input>(SoftDropPressed, SoftDropReleased)
    private val right = listOf<Input>(MoveRightPressed, MoveRightReleased)

    // The table

    @Test
    fun factorsAreThoseOfTheSpec() {
        assertEquals(listOf(1.3f, 1f, 0.75f), listOf(LOW, NORMAL, HIGH).map { it.stepFactor })
        assertEquals(listOf(1.3f, 1f, 1f), listOf(LOW, NORMAL, HIGH).map { it.swipeFactor })
        assertEquals(listOf(LOW, NORMAL, HIGH), SwipeSensitivity.entries)
    }

    @Test
    fun normalIsExactlyTheUnscaledThresholds() {
        assertEquals(GestureThresholds(), GestureThresholds().scaledBy(NORMAL))
        assertEquals(GestureThresholds(0.4f, 0.75f, 20f, 32f, 28f, 300f), GestureThresholds())
    }

    @Test
    fun lowScalesEveryThresholdAndHighTheStepsOnly() {
        assertThresholds(GestureThresholds(0.52f, 0.975f, 26f, 41.6f, 36.4f, 390f), LOW)
        assertThresholds(GestureThresholds(0.3f, 0.5625f, 20f, 32f, 28f, 300f), HIGH)
    }

    private fun assertThresholds(expected: GestureThresholds, level: SwipeSensitivity) {
        val actual = GestureThresholds().scaledBy(level)
        assertEquals(expected.firstStepCells, actual.firstStepCells, 1e-4f)
        assertEquals(expected.stepCells, actual.stepCells, 1e-4f)
        assertEquals(expected.softDropStartDp, actual.softDropStartDp, 1e-4f)
        assertEquals(expected.holdDistanceDp, actual.holdDistanceDp, 1e-4f)
        assertEquals(expected.flickMinDistanceDp, actual.flickMinDistanceDp, 1e-4f)
        assertEquals(expected.flickMinVelocityDpPerS, actual.flickMinVelocityDpPerS, 1e-4f)
    }

    // The controller uses the scaled values

    @Test
    fun firstStepIsAtTheScaledDistance() = forEachLevel { level, at ->
        assertEquals(right, move(level, at.firstStep + NUDGE, 0f, STEP_CELL))
        assertEquals(emptyList<Input>(), move(level, at.firstStep - NUDGE, 0f, STEP_CELL))
    }

    @Test
    fun nextStepIsAtTheScaledDistance() = forEachLevel { level, at ->
        assertEquals(right + right, move(level, at.secondStep + NUDGE, 0f, STEP_CELL))
        assertEquals(right, move(level, at.secondStep - NUDGE, 0f, STEP_CELL))
    }

    @Test
    fun softDropStartsAtTheScaledDistance() = forEachLevel { level, at ->
        assertEquals(listOf<Input>(SoftDropPressed), move(level, 0f, at.softDrop + NUDGE))
        assertEquals(emptyList<Input>(), move(level, 0f, at.softDrop - NUDGE))
    }

    @Test
    fun holdIsAtTheScaledDistance() = forEachLevel { level, at ->
        assertEquals(listOf<Input>(Hold), move(level, 0f, -at.hold - NUDGE))
        assertEquals(emptyList<Input>(), move(level, 0f, -at.hold + NUDGE))
    }

    @Test
    fun theAxisIsNotDecidedVerticalShortOfTheScaledDistance() = forEachLevel { level, at ->
        // A rise or dip just short of its action, then sideways: the gesture can still move.
        for (y in listOf(-at.hold + NUDGE, at.softDrop - NUDGE)) {
            val c = controller(level)
            val out = c.onDown(0f, 0f, 0) + c.onMove(0f, y, 100) + c.onMove(200f, y, 200)
            assertEquals("$level at $y", right, out.take(2))
        }
    }

    @Test
    fun hardDropNeedsTheScaledDistance() = forEachLevel { level, at ->
        fun flick(y: Float) = controller(level).let { it.onDown(0f, 0f, 0) + it.onUp(0f, y, 50) }
        assertEquals(listOf<Input>(HardDrop), flick(at.flickDistance + NUDGE))
        assertEquals(emptyList<Input>(), flick(at.flickDistance - NUDGE))
    }

    @Test
    fun hardDropNeedsTheScaledSpeed() = forEachLevel { level, at ->
        // Three equal stretches of 40 ms: far enough on every level, so only the speed decides.
        fun drag(stretch: Float): List<Input> {
            val c = controller(level)
            return c.onDown(0f, 0f, 0) + c.onMove(0f, stretch, 40) + c.onMove(0f, 2 * stretch, 80) +
                c.onUp(0f, 3 * stretch, 120)
        }
        assertEquals(hardDropped, drag(at.flickSpeed + NUDGE))
        assertEquals(softDropped, drag(at.flickSpeed - NUDGE))
    }

    // What no level changes

    @Test
    fun theSlopStillGatesAFirstStepShorterThanIt() {
        // HIGH at a 40 px cell: the first step is 12 px, the slop 20 px.
        assertEquals(emptyList<Input>(), move(HIGH, 20f - NUDGE, 0f))
        assertEquals(right, move(HIGH, 20f, 0f))
    }

    @Test
    fun tapTimeIsTheSameOnEveryLevel() = forEachLevel { level, _ ->
        fun tap(ms: Long) = controller(level).let { it.onDown(900f, 0f, 0) + it.onUp(900f, 0f, ms) }
        assertEquals(listOf<Input>(RotateCw), tap(250))
        assertEquals(emptyList<Input>(), tap(251))
    }

    @Test
    fun touchSlopIsTheSameOnEveryLevel() = forEachLevel { level, _ ->
        // Cells so wide that no step can get in the way of the 20 px slop.
        fun outAndBack(dx: Float): List<Input> {
            val c = controller(level, cellWidthPx = 400f)
            return c.onDown(900f, 0f, 0) + c.onMove(900f + dx, 0f, 20) + c.onUp(900f, 0f, 100)
        }
        assertEquals(listOf<Input>(RotateCw), outAndBack(20f - NUDGE))
        assertEquals(emptyList<Input>(), outAndBack(20f))
    }

    @Test
    fun commitTimeIsTheSameOnEveryLevel() = forEachLevel { level, _ ->
        fun drop(heldMs: Long): List<Input> {
            val c = controller(level)
            return c.onDown(0f, 0f, 0) + c.onMove(0f, 200f, 40) + c.onUp(0f, 200f, 40 + heldMs)
        }
        assertEquals(hardDropped, drop(199))
        assertEquals(softDropped, drop(200))
    }

    @Test
    fun switchFromSlidingToDroppingIsTheSameOnEveryLevel() = forEachLevel { level, _ ->
        // One step on every level, then 28 dp (56 px) down from it.
        fun turn(down: Float): List<Input> {
            val c = controller(level)
            return c.onDown(0f, 0f, 0) + c.onMove(30f, 0f, 20) + c.onMove(30f, down, 40)
        }
        assertEquals(right + SoftDropPressed, turn(56f))
        assertEquals(right, turn(56f - NUDGE))
    }

    // Realistic traces at density 3 and a 34 dp cell, as in GestureControllerTest.

    @Test
    fun aRelaxedSwipeDownHardDropsOnEveryLevel() = forEachLevel { level, _ ->
        assertEquals(hardDropped, play(level, swipeDown(dp = 60f, ms = 200)))
    }

    @Test
    fun aShortFlickHardDropsExceptOnLow() = forEachLevel { level, _ ->
        val expected = if (level == LOW) softDropped else hardDropped
        assertEquals(expected, play(level, swipeDown(dp = 35f, ms = 100)))
    }

    @Test
    fun slowDropsNeverHardDropOnAnyLevel() = forEachLevel { level, _ ->
        assertEquals(softDropped, play(level, swipeDown(dp = 60f, ms = 700)))
        assertEquals(softDropped, play(level, swipeDown(dp = 60f, ms = 200, holdMs = 200)))
    }

    @Test
    fun curvedSidewaysSwipesMoveAndNeverDropAndHardlyEverHoldOnAnyLevel() = forEachLevel { level, _ ->
        val random = Random(SEED)
        var moved = 0
        val results = List(SWIPES) {
            val side = if (random.nextBoolean()) 1f else -1f
            val out = play(
                level,
                arc(
                    dp = 50f + random.nextFloat() * 60f,
                    ms = random.nextInt(100, 300),
                    fromDeg = random.nextFloat() * 65f,
                    side = side,
                    up = it % 2 == 0,
                ),
            )
            if ((if (side > 0f) MoveRightPressed else MoveLeftPressed) in out) moved++
            out
        }
        println("$level moved $moved")
        assertTrue("$level moved $moved", moved >= SWIPES * 98 / 100)
        assertEquals(0, results.count { HardDrop in it })
        val held = results.count { Hold in it }
        assertTrue("$level held $held", held <= SWIPES / 200)
    }

    private fun forEachLevel(check: (SwipeSensitivity, Boundaries) -> Unit) {
        boundaries.forEach { (level, at) -> check(level, at) }
    }

    /** A down at the origin and one move to ([x], [y]). */
    private fun move(level: SwipeSensitivity, x: Float, y: Float, cellWidthPx: Float = 40f): List<Input> {
        val c = controller(level, cellWidthPx)
        return c.onDown(0f, 0f, 0) + c.onMove(x, y, 100)
    }

    private data class Point(val x: Float, val y: Float, val timeMs: Long)

    private fun minJerk(s: Float) = s * s * s * (10f - 15f * s + 6f * s * s)

    /** A minimum-jerk swipe straight down, then the finger stays for [holdMs]. */
    private fun swipeDown(dp: Float, ms: Int, holdMs: Int = 0): List<Point> =
        (0..ms + holdMs step SAMPLE_MS).map {
            Point(0f, DENSITY * dp * minJerk(minOf(it, ms).toFloat() / ms), it.toLong())
        }

    /** A minimum-jerk swipe sideways whose heading flattens from [fromDeg] above or below level. */
    private fun arc(dp: Float, ms: Int, fromDeg: Float, side: Float, up: Boolean): List<Point> {
        var x = 0f
        var y = 0f
        var done = 0f
        return listOf(Point(0f, 0f, 0)) + (1..ms / SAMPLE_MS).map {
            val progress = minJerk(it.toFloat() / (ms / SAMPLE_MS))
            val heading = Math.toRadians((fromDeg * (1f - (done + progress) / 2f)).toDouble())
            val step = (progress - done) * dp * DENSITY
            x += side * step * cos(heading).toFloat()
            y += (if (up) -step else step) * sin(heading).toFloat()
            done = progress
            Point(x, y, it.toLong() * SAMPLE_MS)
        }
    }

    private fun play(level: SwipeSensitivity, points: List<Point>): List<Input> {
        val c = controller(level, cellWidthPx = 102f, density = DENSITY)
        var out = c.onDown(points.first().x, points.first().y, points.first().timeMs)
        for (p in points.subList(1, points.size - 1)) out = out + c.onMove(p.x, p.y, p.timeMs)
        val lift = points.last()
        return out + c.onUp(lift.x, lift.y, lift.timeMs)
    }

    private companion object {
        const val NUDGE = 0.01f
        const val DENSITY = 3f
        const val SAMPLE_MS = 8
        const val SEED = 158
        const val SWIPES = 2000
        const val STEP_CELL = 80f
    }
}
