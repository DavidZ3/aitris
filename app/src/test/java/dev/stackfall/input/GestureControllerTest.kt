package dev.stackfall.input

import dev.stackfall.engine.Input
import dev.stackfall.engine.Input.HardDrop
import dev.stackfall.engine.Input.Hold
import dev.stackfall.engine.Input.MoveLeftPressed
import dev.stackfall.engine.Input.MoveLeftReleased
import dev.stackfall.engine.Input.MoveRightPressed
import dev.stackfall.engine.Input.MoveRightReleased
import dev.stackfall.engine.Input.RotateCcw
import dev.stackfall.engine.Input.RotateCw
import dev.stackfall.engine.Input.SoftDropPressed
import dev.stackfall.engine.Input.SoftDropReleased
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan
import kotlin.random.Random

/**
 * Unit tests for [GestureController] at width 400 px, cell width 40 px, density 2.
 * That gives slop 20 px, soft-drop start 40 px, hold distance 64 px, flick distance 56 px, flick
 * velocity 0.6 px/ms, first step 16 px and later steps 30 px.
 */
class GestureControllerTest {

    private fun controller() = GestureController(widthPx = 400f, cellWidthPx = 40f, density = 2f)

    // Construction

    @Test(expected = IllegalArgumentException::class)
    fun zeroWidthIsRejected() {
        GestureController(widthPx = 0f, cellWidthPx = 40f, density = 2f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeWidthIsRejected() {
        GestureController(widthPx = -400f, cellWidthPx = 40f, density = 2f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun zeroCellWidthIsRejected() {
        GestureController(widthPx = 400f, cellWidthPx = 0f, density = 2f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeCellWidthIsRejected() {
        GestureController(widthPx = 400f, cellWidthPx = -40f, density = 2f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun zeroDensityIsRejected() {
        GestureController(widthPx = 400f, cellWidthPx = 40f, density = 0f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeDensityIsRejected() {
        GestureController(widthPx = 400f, cellWidthPx = 40f, density = -2f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun nanWidthIsRejected() {
        GestureController(widthPx = Float.NaN, cellWidthPx = 40f, density = 2f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun nanCellWidthIsRejected() {
        GestureController(widthPx = 400f, cellWidthPx = Float.NaN, density = 2f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun nanDensityIsRejected() {
        GestureController(widthPx = 400f, cellWidthPx = 40f, density = Float.NaN)
    }

    @Test
    fun oneBySizeIsAccepted() {
        val c = GestureController(widthPx = 1f, cellWidthPx = 1f, density = 0.5f)
        assertEquals(emptyList<Input>(), c.onDown(0f, 0f, 0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun widthJustBelowOnePxIsRejected() {
        GestureController(widthPx = 0.999f, cellWidthPx = 1f, density = 0.5f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun cellWidthJustBelowOnePxIsRejected() {
        GestureController(widthPx = 400f, cellWidthPx = 0.999f, density = 0.5f)
    }

    // Taps

    @Test
    fun tapRightSideRotatesClockwise() {
        val c = controller()
        val out = c.onDown(300f, 500f, 0) + c.onUp(301f, 500f, 100)
        assertEquals(listOf<Input>(RotateCw), out)
    }

    @Test
    fun tapLeftThirdRotatesCounterClockwise() {
        val c = controller()
        val out = c.onDown(50f, 500f, 0) + c.onUp(50f, 500f, 100)
        assertEquals(listOf<Input>(RotateCcw), out)
    }

    @Test
    fun tapJustInsideLeftThirdRotatesCounterClockwise() {
        val c = controller()
        val out = c.onDown(133f, 500f, 0) + c.onUp(133f, 500f, 100)
        assertEquals(listOf<Input>(RotateCcw), out)
    }

    @Test
    fun tapJustOutsideLeftThirdRotatesClockwise() {
        val c = controller()
        val out = c.onDown(134f, 500f, 0) + c.onUp(134f, 500f, 100)
        assertEquals(listOf<Input>(RotateCw), out)
    }

    @Test
    fun tapStartingExactlyAtOneThirdRotatesClockwise() {
        val c = GestureController(widthPx = 300f, cellWidthPx = 40f, density = 2f)
        val out = c.onDown(100f, 500f, 0) + c.onUp(100f, 500f, 100)
        assertEquals(listOf<Input>(RotateCw), out)
    }

    @Test
    fun tapSideIsDecidedByStartXNotEndX() {
        val c = controller()
        val out = c.onDown(130f, 500f, 0) + c.onUp(140f, 500f, 100)
        assertEquals(listOf<Input>(RotateCcw), out)
    }

    @Test
    fun tapAtExactlyTapMaxTimeRotates() {
        val c = controller()
        val out = c.onDown(300f, 500f, 0) + c.onUp(300f, 500f, 250)
        assertEquals(listOf<Input>(RotateCw), out)
    }

    @Test
    fun tapOneMsOverTapMaxDoesNotRotate() {
        val c = controller()
        val out = c.onDown(300f, 500f, 0) + c.onUp(300f, 500f, 251)
        assertEquals(emptyList<Input>(), out)
    }

    @Test
    fun longPressIsNotATap() {
        val c = controller()
        val out = c.onDown(300f, 500f, 0) + c.onUp(300f, 500f, 400)
        assertEquals(emptyList<Input>(), out)
    }

    @Test
    fun jitterUnderSlopIsStillATap() {
        val c = controller()
        val out = c.onDown(300f, 500f, 0) + c.onMove(310f, 505f, 50) + c.onUp(305f, 500f, 120)
        assertEquals(listOf<Input>(RotateCw), out)
    }

    @Test
    fun tapWithSevenDpOfJitterInAnyDirectionStillRotates() {
        for ((dx, dy) in listOf(14f to 0f, -14f to 0f, 0f to 14f, 0f to -14f, 10f to 10f)) {
            val c = controller()
            val out = c.onDown(300f, 500f, 0) + c.onMove(300f + dx, 500f + dy, 50) + c.onUp(300f, 500f, 120)
            assertEquals("jitter $dx, $dy", listOf<Input>(RotateCw), out)
        }
    }

    // Axis lock and slop

    @Test
    fun exactlySlopDistanceLocksAxis() {
        val c = controller()
        val out = c.onDown(200f, 300f, 0) + c.onMove(200f, 320f, 10) + c.onUp(200f, 320f, 100)
        assertEquals(emptyList<Input>(), out)
    }

    @Test
    fun justUnderSlopDoesNotLockAxis() {
        val c = controller()
        val out = c.onDown(200f, 300f, 0) + c.onMove(200f, 319f, 10) + c.onUp(200f, 319f, 100)
        assertEquals(listOf<Input>(RotateCw), out)
    }

    @Test
    fun diagonalBelowSlopDoesNotLockAxisAndStaysATap() {
        val c = controller()
        val out = c.onDown(200f, 300f, 0) + c.onMove(214f, 314f, 10) + c.onUp(214f, 314f, 100)
        assertEquals(listOf<Input>(RotateCw), out)
    }

    @Test
    fun diagonalJustAboveSlopLocksAxis() {
        val c = controller()
        val out = c.onDown(200f, 300f, 0) + c.onMove(215f, 315f, 10) + c.onUp(215f, 315f, 100)
        assertEquals(emptyList<Input>(), out)
    }

    @Test
    fun tieBetweenAxesGoesHorizontal() {
        val c = controller()
        assertEquals(emptyList<Input>(), c.onDown(200f, 300f, 0) + c.onMove(215f, 315f, 10))
        assertEquals(RIGHT, c.onMove(216f, 315f, 20))
    }

    @Test
    fun horizontalMovesWaitForAxisLockWithLargeSlop() {
        val c = GestureController(widthPx = 400f, cellWidthPx = 40f, density = 4f)
        assertEquals(emptyList<Input>(), c.onDown(100f, 500f, 0) + c.onMove(139f, 500f, 10))
        assertEquals(RIGHT, c.onMove(140f, 500f, 20))
    }

    @Test
    fun softDropIgnoresSidewaysDrag() {
        val c = controller()
        assertEquals(listOf<Input>(SoftDropPressed), c.onDown(200f, 300f, 0) + c.onMove(200f, 340f, 10))
        assertEquals(emptyList<Input>(), c.onMove(400f, 340f, 20))
    }

    // Deciding late. Wide cells here: first step 32 px, hold at 64 px up, soft drop at 40 px down.

    @Test
    fun sidewaysWinsAtExactlyTheUpRatio() {
        assertEquals(RIGHT, wideCells().let { it.onDown(200f, 500f, 0) + it.onMove(248f, 420f, 10) })
        assertEquals(LEFT, wideCells().let { it.onDown(200f, 500f, 0) + it.onMove(152f, 420f, 10) })
    }

    @Test
    fun holdWinsJustUnderTheUpRatio() {
        val c = wideCells()
        assertEquals(listOf<Input>(Hold), c.onDown(200f, 500f, 0) + c.onMove(247f, 420f, 10))
    }

    @Test
    fun sidewaysWinsAtExactlyTheDownRatio() {
        assertEquals(RIGHT, wideCells().let { it.onDown(200f, 300f, 0) + it.onMove(260f, 380f, 10) })
        assertEquals(LEFT, wideCells().let { it.onDown(200f, 300f, 0) + it.onMove(140f, 380f, 10) })
    }

    @Test
    fun softDropWinsJustUnderTheDownRatio() {
        val c = wideCells()
        assertEquals(listOf<Input>(SoftDropPressed), c.onDown(200f, 300f, 0) + c.onMove(259f, 380f, 10))
    }

    @Test
    fun aRiseShortOfTheHoldDistanceCanStillBecomeASidewaysMove() {
        val c = controller()
        assertEquals(emptyList<Input>(), c.onDown(200f, 500f, 0) + c.onMove(200f, 437f, 10))
        assertEquals(RIGHT, c.onMove(240f, 437f, 20))
    }

    @Test
    fun aDipShortOfTheSoftDropDistanceCanStillBecomeASidewaysMove() {
        val c = controller()
        assertEquals(emptyList<Input>(), c.onDown(200f, 300f, 0) + c.onMove(200f, 339f, 10))
        assertEquals(RIGHT, c.onMove(230f, 339f, 20))
    }

    @Test
    fun aSidewaysStartShortOfTheFirstStepCanStillBecomeAHold() {
        val c = wideCells()
        assertEquals(emptyList<Input>(), c.onDown(200f, 500f, 0) + c.onMove(225f, 500f, 10))
        assertEquals(listOf<Input>(Hold), c.onMove(225f, 420f, 20))
    }

    @Test
    fun theLiftDecidesASidewaysSwipeWithNoMoves() {
        val c = controller()
        assertEquals(RIGHT, c.onDown(200f, 500f, 0) + c.onUp(240f, 500f, 50))
    }

    @Test
    fun theLiftDecidesAHoldWithNoMoves() {
        val c = controller()
        assertEquals(listOf<Input>(Hold), c.onDown(200f, 500f, 0) + c.onUp(200f, 430f, 50))
    }

    @Test
    fun theLiftDecidesAHardDropWithNoMoves() {
        val c = controller()
        assertEquals(listOf<Input>(HardDrop), c.onDown(200f, 300f, 0) + c.onUp(200f, 420f, 50))
    }

    @Test
    fun afterLeavingTheSlopAndComingBackALiftNeverRotates() {
        val c = controller()
        val out = c.onDown(300f, 300f, 0) +
            c.onMove(300f, 325f, 30) +
            c.onMove(300f, 300f, 60) +
            c.onUp(300f, 300f, 100)
        assertEquals(emptyList<Input>(), out)
    }

    @Test
    fun aSidewaysGestureIgnoresUpwardMovement() {
        val c = controller()
        c.onDown(100f, 500f, 0)
        c.onMove(150f, 500f, 20)
        assertEquals(emptyList<Input>(), c.onMove(150f, 300f, 40))
        assertEquals(emptyList<Input>(), c.onUp(150f, 200f, 60))
    }

    // Slide, then drop. Density 2, cell 40 px: steps at 16 px and then every 30 px, the switch
    // needs 56 px down from the pivot and twice the sideways distance.

    /** Down at (100, 500) and two steps right. The pivot is (150, 500) at 20 ms. */
    private fun slid(): GestureController {
        val c = controller()
        assertEquals(RIGHT + RIGHT, c.onDown(100f, 500f, 0) + c.onMove(150f, 500f, 20))
        return c
    }

    /** As [slid], but the pivot is at x = 146, where the second step fires: the next are 30 px away. */
    private fun slidToTheThreshold(): GestureController {
        val c = controller()
        assertEquals(RIGHT + RIGHT, c.onDown(100f, 500f, 0) + c.onMove(146f, 500f, 20))
        return c
    }

    @Test
    fun aSwipeDownAfterTwoStepsHardDrops() {
        val c = slid()
        val out = c.onMove(150f, 540f, 36) + c.onMove(150f, 590f, 52) + c.onUp(150f, 620f, 68)
        assertEquals(listOf<Input>(SoftDropPressed, SoftDropReleased, HardDrop), out)
    }

    @Test
    fun aSlowDragDownAfterAStepSoftDropsUntilTheLift() {
        val c = controller()
        assertEquals(RIGHT, c.onDown(100f, 500f, 0) + c.onMove(120f, 500f, 20))
        assertEquals(emptyList<Input>(), c.onMove(120f, 555f, 220))
        assertEquals(listOf<Input>(SoftDropPressed), c.onMove(120f, 556f, 250))
        assertEquals(emptyList<Input>(), c.onMove(120f, 580f, 600))
        assertEquals(listOf<Input>(SoftDropReleased), c.onUp(120f, 580f, 900))
    }

    @Test
    fun aSwipeUpAfterAStepNeverHolds() {
        val c = controller()
        val out = c.onDown(200f, 500f, 0) +
            c.onMove(180f, 500f, 20) +
            c.onMove(180f, 436f, 40) +
            c.onMove(180f, 300f, 60) +
            c.onUp(180f, 200f, 80)
        assertEquals(LEFT, out)
    }

    @Test
    fun exactlyTwiceAsFarDownAsSidewaysSwitches() {
        for (x in listOf(174f, 118f)) {
            val c = slidToTheThreshold()
            assertEquals("x $x", listOf<Input>(SoftDropPressed), c.onMove(x, 556f, 40))
        }
    }

    @Test
    fun justUnderTwiceAsFarDownAsSidewaysDoesNotSwitch() {
        for (x in listOf(174.5f, 117.5f)) {
            val c = slidToTheThreshold()
            assertEquals("x $x", emptyList<Input>(), c.onMove(x, 556f, 40))
        }
    }

    @Test
    fun justUnderTheSwitchDistanceDoesNotSwitch() {
        val c = slid()
        assertEquals(emptyList<Input>(), c.onMove(150f, 555f, 40))
        assertEquals(listOf<Input>(SoftDropPressed), c.onMove(150f, 556f, 60))
    }

    @Test
    fun aPointThatStepsDoesNotSwitch() {
        val c = slid()
        assertEquals(RIGHT, c.onMove(176f, 560f, 40))
        assertEquals(emptyList<Input>(), c.onMove(176f, 615f, 60))
        assertEquals(listOf<Input>(SoftDropPressed), c.onMove(176f, 616f, 80))
    }

    @Test
    fun theSwitchIsMeasuredFromTheLatestStep() {
        val c = slid()
        assertEquals(RIGHT, c.onMove(176f, 530f, 40))
        assertEquals(emptyList<Input>(), c.onMove(176f, 585f, 60))
        assertEquals(listOf<Input>(SoftDropPressed), c.onMove(176f, 586f, 80))
    }

    @Test
    fun afterTheSwitchSidewaysMovementEmitsNothing() {
        val c = slid()
        assertEquals(listOf<Input>(SoftDropPressed), c.onMove(150f, 560f, 40))
        assertEquals(emptyList<Input>(), c.onMove(300f, 560f, 60))
        assertEquals(emptyList<Input>(), c.onMove(0f, 560f, 80))
    }

    @Test
    fun theLiftCanSwitchAndHardDrop() {
        val c = slid()
        assertEquals(listOf<Input>(SoftDropPressed, SoftDropReleased, HardDrop), c.onUp(150f, 620f, 60))
    }

    @Test
    fun theHardDropDistanceIsMeasuredFromThePivot() {
        val c = controller()
        c.onDown(100f, 500f, 0)
        c.onMove(100f, 520f, 10)
        assertEquals(RIGHT + RIGHT, c.onMove(150f, 530f, 20))
        assertEquals(listOf<Input>(SoftDropPressed), c.onMove(150f, 586f, 30))
        assertEquals(listOf<Input>(SoftDropReleased), c.onUp(150f, 575f, 40))
    }

    @Test
    fun theLiftGuardIsMeasuredFromThePivot() {
        val c = controller()
        assertEquals(RIGHT + RIGHT + RIGHT + RIGHT, c.onDown(100f, 500f, 0) + c.onMove(210f, 500f, 20))
        assertEquals(listOf<Input>(SoftDropPressed), c.onMove(210f, 556f, 36))
        assertEquals(listOf<Input>(SoftDropReleased, HardDrop), c.onUp(210f, 600f, 52))
    }

    @Test
    fun speedBeforeThePivotDoesNotCountTowardTheDrop() {
        val c = controller()
        assertEquals(RIGHT + RIGHT, c.onDown(100f, 500f, 0) + c.onMove(158f, 540f, 40))
        val out = c.onMove(158f, 542f, 50) +
            c.onMove(158f, 556f, 90) +
            c.onMove(158f, 570f, 130) +
            c.onMove(158f, 584f, 170) +
            c.onMove(158f, 598f, 210) +
            c.onUp(158f, 612f, 250)
        assertEquals(listOf<Input>(SoftDropPressed, SoftDropReleased), out)
    }

    @Test
    fun aRestAtThePivotDoesNotDiluteTheFlick() {
        val c = slid()
        val out = c.onMove(150f, 530f, 508) + c.onMove(150f, 560f, 516) + c.onUp(150f, 560f, 524)
        assertEquals(listOf<Input>(SoftDropPressed, SoftDropReleased, HardDrop), out)
    }

    @Test
    fun aLongDragDriftingDownOnlySteps() {
        val c = controller()
        var out = c.onDown(20f, 300f, 0)
        for (i in 1..10) out = out + c.onMove(20f + 30f * i, 300f + 30f * i, 20L * i)
        out = out + c.onUp(320f, 600f, 220)
        assertTrue("$out", out.isNotEmpty() && out.chunked(2).all { it == RIGHT })
    }

    @Test
    fun randomSidewaysSwipesCurlingDownNeverDropOrHold() {
        val random = Random(SEED)
        val results = List(RANDOM_SWIPES) {
            play(
                arc(
                    dp = random.between(50f, 110f),
                    ms = random.nextInt(100, 300),
                    fromDeg = random.between(0f, 65f),
                    toDeg = random.between(-45f, 0f),
                    side = if (random.nextBoolean()) 1f else -1f,
                    up = true,
                ),
            )
        }
        val dropped = results.count { HardDrop in it || Hold in it }
        val soft = results.count { SoftDropPressed in it }
        println("curl: hard or hold $dropped, soft $soft of $RANDOM_SWIPES")
        assertEquals(0, dropped)
        assertTrue("soft $soft", soft <= RANDOM_SWIPES * 2 / 100)
    }

    // A thumb dips at a turn: the drag goes on (#184).

    @Test
    fun aDragThatDipsAtATurnAndComesBackKeepsEveryStep() {
        for (side in listOf(1f, -1f)) {
            val c = controller()
            fun move(dx: Float, dy: Float, ms: Long) = c.onMove(200f + side * dx, 500f + dy, ms)
            // Two steps, a sag of 6 dp past the last one, then a dip of 15 dp: 21 dp below the pivot.
            var out = c.onDown(200f, 500f, 0) + move(50f, 0f, 40) + move(62f, 12f, 80) + move(62f, 42f, 160)
            out = out + move(30f, 36f, 200) + move(-30f, 24f, 240) + move(-70f, 12f, 280)
            out = out + c.onUp(200f - side * 70f, 512f, 300)
            assertEquals("side $side", steps(side, 2) + steps(-side, 3), out)
        }
    }

    @Test
    fun randomDipsAtATurnRarelyLoseTheCorrection() {
        val random = Random(SEED)
        var lost = 0
        repeat(RANDOM_SWIPES) {
            val points = dipAtTurn(random, sampleMs = if (it % 2 == 0) 8 else 17)
            // The same movement sideways, without any vertical part.
            val level = points.map { p -> p.copy(y = START_Y) }
            if (moves(play(points)) < moves(play(level))) lost++
        }
        assertTrue("lost $lost", lost <= RANDOM_SWIPES * 5 / 100)
    }

    private fun moves(out: List<Input>) = out.count { it == MoveLeftPressed || it == MoveRightPressed }

    /**
     * A drag of 2 to 5 columns that drifts down by up to 20 degrees, dips 10 to 20 dp at the turn
     * and comes back 1 to 3 columns, climbing part of the dip again.
     */
    private fun dipAtTurn(random: Random, sampleMs: Int): List<Point> {
        val cell = 102f
        val side = if (random.nextBoolean()) 1f else -1f
        val out = (0.4f + random.nextInt(1, 5) * 0.75f + random.between(0f, 0.7f)) * cell
        val drift = out * tan(Math.toRadians(random.between(0f, 20f).toDouble())).toFloat()
        val dip = random.between(10f, 20f) * TRACE_DENSITY
        val back = random.between(1f, 3f) * 0.75f * cell
        val sideDuringDip = random.between(-4f, 4f) * TRACE_DENSITY
        val climb = random.between(0f, 1f) * dip
        val outMs = random.nextInt(150, 450)
        val dipMs = random.nextInt(80, 200)
        val backMs = random.nextInt(150, 400)
        val dipStart = outMs - (random.between(0f, 0.4f) * dipMs).toInt()
        val backStart = dipStart + dipMs - (random.between(0f, 0.4f) * dipMs).toInt()
        val end = backStart + backMs
        fun minJerk(s: Float): Float = s.coerceIn(0f, 1f).let { it * it * it * (10f - 15f * it + 6f * it * it) }
        val points = mutableListOf(Point(START_X, START_Y, 0))
        var t = random.nextInt(0, sampleMs) + 1
        while (t <= end) {
            val a = minJerk(t.toFloat() / outMs)
            val b = minJerk((t - dipStart).toFloat() / dipMs)
            val c = minJerk((t - backStart).toFloat() / backMs)
            val jitter = JITTER_PX[points.size % JITTER_PX.size]
            val x = START_X + side * (out * a + sideDuringDip * b - back * c) + jitter
            val y = START_Y + drift * a + dip * b - climb * c - jitter
            points += Point(x, y, t.toLong())
            t += sampleMs
        }
        val lastX = START_X + side * (out + sideDuringDip - back)
        points += Point(lastX, START_Y + drift + dip - climb, (end + 1).toLong())
        return points
    }

    // A step taken while heading steeply down forbids the hard drop. Density 2: the heading is
    // judged over 20 px, and the steps are at 16 px and then every 30 px.

    /** One step at x = 100 + [side] * 20, then the given points, then a fast swipe down and lift. */
    private fun slideThenDown(side: Float, vararg points: Pair<Float, Float>): List<Input> {
        val c = controller()
        var out = c.onDown(100f, 500f, 0) + c.onMove(100f + side * 20f, 500f, 20)
        var time = 20L
        for ((dx, dy) in points) {
            time += 20
            out = out + c.onMove(100f + side * dx, 500f + dy, time)
        }
        val (dx, dy) = points.last()
        return out + c.onMove(100f + side * dx, 500f + dy + 60f, time + 16) +
            c.onUp(100f + side * dx, 500f + dy + 104f, time + 32)
    }

    private fun steps(side: Float, count: Int) = List(count) { if (side > 0f) RIGHT else LEFT }.flatten()

    private val softOnly = listOf<Input>(SoftDropPressed, SoftDropReleased)
    private val hardDropped = softOnly + HardDrop

    @Test
    fun aSecondStepAtExactlyFortyFiveDegreesStillHardDrops() {
        for (side in listOf(1f, -1f)) {
            assertEquals("side $side", steps(side, 2) + hardDropped, slideThenDown(side, 46f to 26f))
        }
    }

    @Test
    fun aSecondStepJustSteeperThanFortyFiveDegreesOnlySoftDrops() {
        for (side in listOf(1f, -1f)) {
            assertEquals("side $side", steps(side, 2) + softOnly, slideThenDown(side, 46f to 27f))
        }
    }

    // The guard covers the first step too (Spec amendment 4). It was exempt before, and a flick
    // that started off vertical and straightened shifted the piece and hard dropped it there.
    @Test
    fun aFirstStepHeadingSteeplyDownOnlySoftDrops() {
        for (side in listOf(1f, -1f)) {
            val c = controller()
            val out = c.onDown(100f, 500f, 0) +
                c.onMove(100f + side * 20f, 524f, 20) +
                c.onMove(100f + side * 20f, 580f, 36) +
                c.onUp(100f + side * 20f, 624f, 52)
            assertEquals("side $side", steps(side, 1) + softOnly, out)
        }
    }

    @Test
    fun aPlainFlickStartingOffVerticalRarelyHardDropsInAShiftedColumn() {
        val random = Random(SEED)
        val results = List(RANDOM_SWIPES) {
            play(
                arc(
                    dp = random.between(60f, 110f),
                    ms = random.nextInt(80, 180),
                    fromDeg = random.between(40f, 50f),
                    toDeg = 90f,
                    side = if (random.nextBoolean()) 1f else -1f,
                    up = false,
                ),
            )
        }
        val shifted = results.count { MoveLeftPressed in it || MoveRightPressed in it }
        val wrong = results.count { HardDrop in it && (MoveLeftPressed in it || MoveRightPressed in it) }
        println("off-vertical flick: shifted $shifted, hard dropped there $wrong of $RANDOM_SWIPES")
        assertTrue("shifted $shifted, wrong $wrong", wrong <= RANDOM_SWIPES * 2 / 100)
    }

    // Points while the axis is undecided count for the heading.

    @Test
    fun undecidedPointsCanShowThatTheHeadingIsFlat() {
        for (side in listOf(1f, -1f)) {
            val c = controller()
            var out = c.onDown(100f, 500f, 0)
            val points = listOf(14f to 28f, 20f to 30f, 40f to 32f, 48f to 50f)
            points.forEachIndexed { i, (dx, dy) -> out = out + c.onMove(100f + side * dx, 500f + dy, 20L * (i + 1)) }
            out = out + c.onMove(100f + side * 48f, 594f, 96) + c.onUp(100f + side * 48f, 654f, 112)
            // Judged from the touch-down the second step would look steep.
            assertEquals("side $side", steps(side, 2) + hardDropped, out)
        }
    }

    @Test
    fun undecidedPointsCanShowThatTheHeadingIsSteep() {
        for (side in listOf(1f, -1f)) {
            val c = controller()
            val out = c.onDown(100f, 500f, 0) +
                c.onMove(100f + side * 14f, 470f, 20) +
                c.onMove(100f + side * 40f, 510f, 40) +
                c.onMove(100f + side * 40f, 554f, 56) +
                c.onUp(100f + side * 40f, 614f, 72)
            // Judged from the touch-down the first step would look flat.
            assertEquals("side $side", steps(side, 1) + softOnly, out)
        }
    }

    @Test
    fun aStepHeadingSteeplyUpStillHardDrops() {
        for (side in listOf(1f, -1f)) {
            assertEquals("side $side", steps(side, 2) + hardDropped, slideThenDown(side, 46f to -30f))
        }
    }

    // A slide that drifts upward and then turns down never holds: the hold is measured from the
    // pivot.

    @Test
    fun aRisingSlideThenDownHardDropsAndNeverHolds() {
        val c = controller()
        val out = c.onDown(100f, 500f, 0) + c.onMove(160f, 480f, 40) + c.onMove(250f, 380f, 80) +
            c.onMove(250f, 436f, 120) + c.onUp(250f, 480f, 140)
        assertEquals(steps(1f, 5) + hardDropped, out)
    }

    @Test
    fun aRisingSlideThatSwitchesAtTheLiftDoesNotHold() {
        val c = controller()
        val out = c.onDown(100f, 500f, 0) + c.onMove(160f, 480f, 40) + c.onMove(250f, 380f, 80) +
            c.onMove(250f, 400f, 120) + c.onMove(250f, 415f, 160) + c.onMove(250f, 425f, 200) +
            c.onUp(250f, 436f, 240)
        assertEquals(steps(1f, 5) + softOnly, out)
    }

    @Test
    fun randomRisingSlidesThatTurnDownNeverHold() {
        val random = Random(SEED)
        val results = List(RANDOM_SWIPES) {
            play(
                slideThenFlick(
                    random,
                    cells = 1 + it % 5,
                    sampleMs = if (it % 2 == 0) 8 else 17,
                    rest = it % 4 < 2,
                    riseDeg = random.between(0f, 40f),
                ),
            )
        }
        val held = results.count { Hold in it }
        assertEquals(0, held)
        assertTrue(results.count { HardDrop in it } > RANDOM_SWIPES / 2)
    }

    @Test
    fun theHeadingIsJudgedFromAPointExactlyTenDpBack() {
        for (side in listOf(1f, -1f)) {
            // The last 20 px head steeply down; from the step before them the way is flat.
            val out = slideThenDown(side, 40f to 0f, 52f to 16f)
            assertEquals("side $side", steps(side, 2) + softOnly, out)
        }
    }

    @Test
    fun aPointJustUnderTenDpBackIsPassedOverForAnOlderOne() {
        for (side in listOf(1f, -1f)) {
            val out = slideThenDown(side, 40f to 0f, 52f to 15.9f)
            assertEquals("side $side", steps(side, 2) + hardDropped, out)
        }
    }

    @Test
    fun theSteepStepFlagDoesNotOutliveItsGesture() {
        val c = controller()
        c.onDown(100f, 500f, 0)
        c.onMove(120f, 500f, 20)
        c.onMove(146f, 527f, 40)
        c.onUp(146f, 527f, 60)
        val out = c.onDown(100f, 300f, 1000) + c.onMove(100f, 340f, 1016) + c.onUp(100f, 420f, 1032)
        assertEquals(hardDropped, out)
    }

    @Test
    fun randomSlantedFlicksAfterASlideRarelyHardDropInTheWrongColumn() {
        val random = Random(SEED)
        var right = 0
        var wrong = 0
        repeat(RANDOM_SWIPES) {
            val cells = 1 + it % 5
            val sampleMs = if (it % 2 == 0) 8 else 17
            val points = slideThenFlick(random, cells, sampleMs, rest = it % 4 < 2, maxSlantDeg = 30f)
            val out = play(points)
            val column = abs(out.count { i -> i == MoveRightPressed } - out.count { i -> i == MoveLeftPressed })
            if (HardDrop in out) if (column == cells) right++ else wrong++
        }
        assertTrue("right $right, wrong $wrong", wrong <= RANDOM_SWIPES / 200)
        assertTrue("right $right, wrong $wrong", right >= RANDOM_SWIPES * 70 / 100)
    }

    /**
     * A slide of [cells] columns that turns down into a flick: two minimum-jerk movements, the
     * second starting [overlapMs] before the first ends (a rounded corner), or, when negative,
     * after a rest there. With [riseDeg] the slide drifts upward by that angle.
     */
    private fun slideThenFlick(
        random: Random,
        cells: Int,
        sampleMs: Int,
        rest: Boolean,
        maxSlantDeg: Float = 0f,
        riseDeg: Float = 0f,
    ): List<Point> {
        val cell = 102f
        val side = if (random.nextBoolean()) 1f else -1f
        val dx = (0.4f + (cells - 1) * 0.75f + random.between(0.2f, 0.55f)) * cell
        val dy = random.between(50f, 90f) * TRACE_DENSITY
        val slant = if (maxSlantDeg == 0f) 0f else random.between(-maxSlantDeg, maxSlantDeg)
        val drift = dy * tan(Math.toRadians(slant.toDouble())).toFloat()
        val rise = dx * tan(Math.toRadians(riseDeg.toDouble())).toFloat()
        val slideMs = random.nextInt(100, 300)
        val flickMs = random.nextInt(80, 180)
        val overlapMs = if (rest) -random.nextInt(60, 180) else random.nextInt(0, minOf(slideMs, flickMs) / 2)
        val silent = random.nextBoolean()
        val end = slideMs - overlapMs + flickMs
        val phase = random.nextInt(0, sampleMs)
        fun minJerk(s: Float): Float = s.coerceIn(0f, 1f).let { it * it * it * (10f - 15f * it + 6f * it * it) }
        val points = mutableListOf(Point(START_X, START_Y, 0))
        var t = phase + 1
        while (t <= end) {
            val resting = t > slideMs && t <= slideMs - overlapMs
            if (!(resting && silent)) {
                val jitter = JITTER_PX[points.size % JITTER_PX.size]
                val down = minJerk((t - slideMs + overlapMs).toFloat() / flickMs)
                val x = START_X + side * (dx * minJerk(t.toFloat() / slideMs) + drift * down) + jitter
                val y = START_Y - rise * minJerk(t.toFloat() / slideMs) + dy * down - jitter
                points += Point(x, y, t.toLong())
            }
            t += sampleMs
        }
        points += Point(START_X + side * (dx + drift), START_Y - rise + dy, (end + 1).toLong())
        return points
    }

    @Test
    fun realisticSlideThenFlickHardDropsInTheRightColumn() {
        for (rest in listOf(false, true)) {
            for (sampleMs in listOf(8, 17)) {
                val shares = (1..5).map { cells ->
                    val random = Random(SEED + cells)
                    var good = 0
                    var dropped = 0
                    var column = 0
                    repeat(RANDOM_SWIPES) {
                        val out = play(slideThenFlick(random, cells, sampleMs, rest))
                        val net = abs(out.count { it == MoveRightPressed } - out.count { it == MoveLeftPressed })
                        if (HardDrop in out) dropped++
                        if (net == cells) column++
                        if (HardDrop in out && net == cells) good++
                    }
                    println("probe rest=$rest ms=$sampleMs cells=$cells good=$good hard=$dropped column=$column")
                    good
                }
                assertTrue("rest $rest, $sampleMs ms: $shares", shares.all { it >= RANDOM_SWIPES * 90 / 100 })
            }
        }
    }

    // Horizontal drag. Cell width 80 px here: first step 32 px, later steps 60 px.

    private fun wideCells() = GestureController(widthPx = 800f, cellWidthPx = 80f, density = 2f)

    @Test
    fun firstStepRightIsAtExactlyFourTenthsOfACell() {
        val c = wideCells()
        assertEquals(emptyList<Input>(), c.onDown(100f, 500f, 0) + c.onMove(131f, 500f, 10))
        assertEquals(RIGHT, c.onMove(132f, 500f, 20))
        assertEquals(emptyList<Input>(), c.onUp(132f, 500f, 30))
    }

    @Test
    fun firstStepLeftIsAtExactlyFourTenthsOfACell() {
        val c = wideCells()
        assertEquals(emptyList<Input>(), c.onDown(300f, 500f, 0) + c.onMove(269f, 500f, 10))
        assertEquals(LEFT, c.onMove(268f, 500f, 20))
    }

    @Test
    fun secondStepIsThreeQuartersOfACellAfterTheFirstThreshold() {
        val c = wideCells()
        assertEquals(RIGHT, c.onDown(100f, 500f, 0) + c.onMove(150f, 500f, 10))
        assertEquals(emptyList<Input>(), c.onMove(191f, 500f, 20))
        assertEquals(RIGHT, c.onMove(192f, 500f, 30))
    }

    @Test
    fun secondStepLeftIsThreeQuartersOfACellAfterTheFirstThreshold() {
        val c = wideCells()
        assertEquals(LEFT, c.onDown(300f, 500f, 0) + c.onMove(250f, 500f, 10))
        assertEquals(emptyList<Input>(), c.onMove(209f, 500f, 20))
        assertEquals(LEFT, c.onMove(208f, 500f, 30))
    }

    @Test
    fun reversingNeedsAFullStepFromTheAnchor() {
        val c = wideCells()
        assertEquals(RIGHT, c.onDown(100f, 500f, 0) + c.onMove(140f, 500f, 10))
        assertEquals(emptyList<Input>(), c.onMove(73f, 500f, 20))
        assertEquals(LEFT, c.onMove(72f, 500f, 30))
        assertEquals(emptyList<Input>(), c.onMove(131f, 500f, 40))
        assertEquals(RIGHT, c.onMove(132f, 500f, 50))
    }

    @Test
    fun jitterAroundTheFirstThresholdEmitsExactlyOneStep() {
        val c = wideCells()
        var out = c.onDown(100f, 500f, 0)
        listOf(130f, 133f, 129f, 134f, 128f, 132f, 131f).forEachIndexed { i, x ->
            out = out + c.onMove(x, 500f, 8L * (i + 1))
        }
        assertEquals(RIGHT, out)
    }

    @Test
    fun jitterAroundTheSecondThresholdEmitsExactlyOneStep() {
        val c = wideCells()
        assertEquals(RIGHT, c.onDown(100f, 500f, 0) + c.onMove(132f, 500f, 8))
        var out = emptyList<Input>()
        listOf(190f, 193f, 189f, 194f, 188f, 192f, 191f).forEachIndexed { i, x ->
            out = out + c.onMove(x, 500f, 8L * (i + 2))
        }
        assertEquals(RIGHT, out)
    }

    @Test
    fun fastDragRightEmitsEveryStepInOneMove() {
        val c = wideCells()
        assertEquals(RIGHT + RIGHT, c.onDown(100f, 500f, 0) + c.onMove(251f, 500f, 20))
        assertEquals(RIGHT, c.onMove(252f, 500f, 30))
    }

    @Test
    fun fastDragLeftEmitsEveryStepInOneMove() {
        val c = wideCells()
        assertEquals(LEFT + LEFT + LEFT, c.onDown(400f, 500f, 0) + c.onMove(248f, 500f, 20))
    }

    @Test
    fun newGestureNeedsOnlyTheShortFirstStepAgain() {
        val c = wideCells()
        assertEquals(RIGHT, c.onDown(100f, 500f, 0) + c.onMove(132f, 500f, 10))
        c.onUp(132f, 500f, 20)
        assertEquals(LEFT, c.onDown(300f, 500f, 30) + c.onMove(268f, 500f, 40))
    }

    // Soft drop

    @Test
    fun slowSoftDrop() {
        val c = controller()
        assertEquals(emptyList<Input>(), c.onDown(200f, 300f, 0) + c.onMove(200f, 320f, 50))
        assertEquals(listOf<Input>(SoftDropPressed), c.onMove(200f, 360f, 100))
        assertEquals(listOf<Input>(SoftDropReleased), c.onUp(200f, 370f, 400))
    }

    @Test
    fun upwardDragNeverStartsSoftDrop() {
        val c = controller()
        val out = c.onDown(200f, 500f, 0) +
            c.onMove(200f, 480f, 10) +
            c.onMove(200f, 460f, 20) +
            c.onMove(200f, 440f, 30)
        assertEquals(emptyList<Input>(), out)
    }

    @Test
    fun softDropPressedOnlyOnce() {
        val c = controller()
        assertEquals(listOf<Input>(SoftDropPressed), c.onDown(200f, 300f, 0) + c.onMove(200f, 350f, 10))
        assertEquals(emptyList<Input>(), c.onMove(200f, 380f, 20))
    }

    @Test
    fun softDropStartsAtExactlyFortyPx() {
        val c = controller()
        assertEquals(emptyList<Input>(), c.onDown(200f, 300f, 0) + c.onMove(200f, 339f, 10))
        assertEquals(listOf<Input>(SoftDropPressed), c.onMove(200f, 340f, 20))
    }

    @Test
    fun softDropStaysHeldUntilTheLift() {
        val c = controller()
        assertEquals(listOf<Input>(SoftDropPressed), c.onDown(200f, 300f, 0) + c.onMove(200f, 350f, 100))
        assertEquals(emptyList<Input>(), c.onMove(200f, 350f, 2000) + c.onMove(200f, 200f, 4000))
        assertEquals(listOf<Input>(SoftDropReleased), c.onUp(200f, 200f, 5000))
    }

    // Hold

    @Test
    fun holdFiresOnTheMoveBeforeTheLift() {
        val c = controller()
        assertEquals(emptyList<Input>(), c.onDown(200f, 500f, 0) + c.onMove(200f, 437f, 100))
        assertEquals(listOf<Input>(Hold), c.onMove(200f, 436f, 108))
        assertEquals(emptyList<Input>(), c.onUp(200f, 436f, 120))
    }

    @Test
    fun liftExactlyAtHoldDistanceHolds() {
        val c = controller()
        assertEquals(emptyList<Input>(), c.onDown(200f, 500f, 0) + c.onMove(200f, 470f, 100))
        assertEquals(listOf<Input>(Hold), c.onUp(200f, 436f, 2000))
    }

    @Test
    fun liftJustUnderHoldDistanceDoesNotHold() {
        val c = controller()
        val out = c.onDown(200f, 500f, 0) + c.onMove(200f, 470f, 10) + c.onUp(200f, 437f, 20)
        assertEquals(emptyList<Input>(), out)
    }

    @Test
    fun slowFortyDpUpwardDragHolds() {
        val c = controller()
        var out = c.onDown(200f, 500f, 0)
        for (i in 1..50) out = out + c.onMove(200f, 500f - 80f * i / 50, 20L * i)
        out = out + c.onUp(200f, 420f, 1020)
        assertEquals(listOf<Input>(Hold), out)
    }

    @Test
    fun exactlyOneHoldPerGesture() {
        val c = controller()
        val out = c.onDown(200f, 500f, 0) +
            c.onMove(200f, 420f, 10) +
            c.onMove(200f, 300f, 20) +
            c.onMove(200f, 500f, 30) +
            c.onMove(200f, 300f, 40) +
            c.onUp(200f, 200f, 50)
        assertEquals(listOf<Input>(Hold), out)
    }

    @Test
    fun nothingElseIsEmittedInTheSameGestureAfterHold() {
        val c = controller()
        assertEquals(listOf<Input>(Hold), c.onDown(200f, 500f, 0) + c.onMove(200f, 420f, 10))
        val out = c.onMove(400f, 420f, 20) + c.onMove(200f, 600f, 30) + c.onUp(200f, 700f, 60) + c.onCancel()
        assertEquals(emptyList<Input>(), out)
    }

    @Test
    fun gestureAfterHoldStartsClean() {
        val c = controller()
        c.onDown(200f, 500f, 0)
        c.onMove(200f, 420f, 10)
        c.onUp(200f, 420f, 20)
        assertEquals(listOf<Input>(RotateCw), c.onDown(300f, 500f, 30) + c.onUp(300f, 500f, 60))
    }

    @Test
    fun gestureAfterCancelledHoldStartsClean() {
        val c = controller()
        c.onDown(200f, 500f, 0)
        c.onMove(200f, 420f, 10)
        assertEquals(emptyList<Input>(), c.onCancel())
        assertEquals(listOf<Input>(SoftDropPressed), c.onDown(200f, 300f, 20) + c.onMove(200f, 350f, 30))
    }

    @Test
    fun noHoldAfterSoftDropStarted() {
        val c = controller()
        assertEquals(listOf<Input>(SoftDropPressed), c.onDown(200f, 500f, 0) + c.onMove(200f, 550f, 10))
        assertEquals(emptyList<Input>(), c.onMove(200f, 400f, 20))
        assertEquals(listOf<Input>(SoftDropReleased), c.onUp(200f, 400f, 30))
    }

    @Test
    fun sidewaysLockedGestureCannotHold() {
        val c = controller()
        c.onDown(200f, 500f, 0)
        c.onMove(230f, 500f, 10)
        assertEquals(emptyList<Input>(), c.onMove(230f, 300f, 20) + c.onUp(230f, 300f, 30))
    }

    // Hard drop: distance, speed and the commit rule

    @Test
    fun flickDownHardDrops() {
        val c = controller()
        assertEquals(emptyList<Input>(), c.onDown(200f, 300f, 0) + c.onMove(200f, 330f, 10))
        assertEquals(listOf<Input>(SoftDropPressed), c.onMove(200f, 400f, 30))
        assertEquals(listOf<Input>(SoftDropReleased, HardDrop), c.onUp(200f, 500f, 50))
    }

    @Test
    fun flickDownAtExactlyTwentyEightDpHardDrops() {
        val c = controller()
        val out = c.onDown(200f, 300f, 1000) + c.onMove(200f, 320f, 1020) + c.onUp(200f, 356f, 1060)
        assertEquals(listOf<Input>(HardDrop), out)
    }

    @Test
    fun flickDownJustUnderTwentyEightDpDoesNotHardDrop() {
        val c = controller()
        val out = c.onDown(200f, 300f, 1000) + c.onMove(200f, 320f, 1020) + c.onUp(200f, 355f, 1060)
        assertEquals(emptyList<Input>(), out)
    }

    @Test
    fun peakOfExactlyThreeHundredDpPerSHardDrops() {
        val c = controller()
        val out = c.onDown(200f, 300f, 0) +
            c.onMove(200f, 310f, 40) +
            c.onMove(200f, 320f, 80) +
            c.onMove(200f, 338f, 110) +
            c.onUp(200f, 356f, 140)
        assertEquals(listOf<Input>(HardDrop), out)
    }

    @Test
    fun peakJustUnderThreeHundredDpPerSDoesNotHardDrop() {
        val c = controller()
        val out = c.onDown(200f, 300f, 0) +
            c.onMove(200f, 310f, 40) +
            c.onMove(200f, 320f, 80) +
            c.onMove(200f, 338f, 110) +
            c.onUp(200f, 356f, 141)
        assertEquals(emptyList<Input>(), out)
    }

    @Test
    fun hardDropIsAllowedWhenSoftDropWasPressedJustUnderTheCommitTimeAgo() {
        val c = controller()
        assertEquals(listOf<Input>(SoftDropPressed), c.onDown(200f, 300f, 0) + c.onMove(200f, 350f, 10))
        c.onMove(200f, 350f, 150)
        assertEquals(listOf<Input>(SoftDropReleased, HardDrop), c.onUp(200f, 450f, 209))
    }

    @Test
    fun noHardDropWhenSoftDropWasPressedExactlyTheCommitTimeAgo() {
        val c = controller()
        assertEquals(listOf<Input>(SoftDropPressed), c.onDown(200f, 300f, 0) + c.onMove(200f, 350f, 10))
        c.onMove(200f, 350f, 150)
        assertEquals(listOf<Input>(SoftDropReleased), c.onUp(200f, 450f, 210))
    }

    @Test
    fun commitTimeIsNotInheritedByTheNextGesture() {
        val c = controller()
        c.onDown(200f, 300f, 0)
        c.onMove(200f, 350f, 10)
        c.onUp(200f, 350f, 1000)
        val out = c.onDown(200f, 300f, 2000) + c.onMove(200f, 320f, 2020) + c.onUp(200f, 400f, 2060)
        assertEquals(listOf<Input>(HardDrop), out)
    }

    // Peak speed

    @Test
    fun peakSpeedIsKeptAfterTheFingerStops() {
        val c = controller()
        val out = c.onDown(200f, 300f, 0) +
            c.onMove(200f, 360f, 50) +
            c.onMove(200f, 362f, 100) +
            c.onMove(200f, 362f, 150) +
            c.onUp(200f, 362f, 190)
        assertEquals(listOf<Input>(SoftDropPressed, SoftDropReleased, HardDrop), out)
    }

    @Test
    fun stretchOfExactlyMinSpanCounts() {
        val c = controller()
        val out = c.onDown(200f, 300f, 0) +
            c.onMove(200f, 320f, 40) +
            c.onMove(200f, 332f, 80) +
            c.onUp(200f, 356f, 120)
        assertEquals(listOf<Input>(HardDrop), out)
    }

    @Test
    fun stretchShorterThanMinSpanDoesNotCount() {
        val c = controller()
        val out = c.onDown(200f, 300f, 0) +
            c.onMove(200f, 320f, 40) +
            c.onMove(200f, 332f, 80) +
            c.onUp(200f, 356f, 119)
        assertEquals(emptyList<Input>(), out)
    }

    @Test
    fun peakIsMeasuredFromTheNewestPointThatIsOldEnough() {
        val c = controller()
        val out = c.onDown(200f, 300f, 0) +
            c.onMove(200f, 300f, 200) +
            c.onMove(200f, 360f, 240) +
            c.onUp(200f, 360f, 241)
        assertEquals(listOf<Input>(SoftDropPressed, SoftDropReleased, HardDrop), out)
    }

    @Test
    fun downPointCountsTowardSpeed() {
        val c = controller()
        val out = c.onDown(200f, 300f, 0) + c.onMove(200f, 360f, 40) + c.onUp(200f, 360f, 45)
        assertEquals(listOf<Input>(SoftDropPressed, SoftDropReleased, HardDrop), out)
    }

    @Test
    fun upwardMovementDoesNotCountTowardTheSpeed() {
        val c = controller()
        val out = c.onDown(200f, 300f, 0) +
            c.onMove(200f, 270f, 40) +
            c.drag(fromY = 270f, toY = 360f, fromMs = 40, toMs = 400) +
            c.onUp(200f, 360f, 410)
        assertEquals(listOf<Input>(SoftDropPressed, SoftDropReleased), out)
    }

    @Test
    fun swipeShorterThanMinSpanUsesTheMeanFromTouchDownToLift() {
        val c = controller()
        val out = c.onDown(200f, 300f, 0) + c.onMove(200f, 320f, 16) + c.onUp(200f, 380f, 32)
        assertEquals(listOf<Input>(HardDrop), out)
    }

    @Test
    fun zeroElapsedTimeDoesNotFlick() {
        val c = controller()
        val out = c.onDown(200f, 300f, 1000) + c.onMove(200f, 400f, 1000) + c.onUp(200f, 500f, 1000)
        assertEquals(listOf<Input>(SoftDropPressed, SoftDropReleased), out)
    }

    @Test
    fun peakSpeedIsNotInheritedByTheNextGesture() {
        val c = controller()
        c.onDown(200f, 300f, 0)
        c.onMove(200f, 360f, 40)
        c.onUp(200f, 360f, 50)
        val out = c.onDown(200f, 300f, 1000) +
            c.drag(fromY = 300f, toY = 360f, fromMs = 1000, toMs = 1400) +
            c.onUp(200f, 360f, 1420)
        assertEquals(listOf<Input>(SoftDropPressed, SoftDropReleased), out)
    }

    @Test
    fun samplesAndPeakAreNotInheritedFromACancelledGesture() {
        val c = controller()
        c.onDown(200f, 100f, 1000)
        assertEquals(listOf<Input>(SoftDropPressed), c.onMove(200f, 200f, 1040))
        assertEquals(listOf<Input>(SoftDropReleased), c.onCancel())
        val out = c.onDown(200f, 500f, 1050) +
            c.drag(fromY = 500f, toY = 560f, fromMs = 1050, toMs = 1450) +
            c.onUp(200f, 560f, 1470)
        assertEquals(listOf<Input>(SoftDropPressed, SoftDropReleased), out)
    }

    /** A steady downward drag from [fromMs] to [toMs] with a point every 40 ms or less. */
    private fun GestureController.drag(fromY: Float, toY: Float, fromMs: Long, toMs: Long): List<Input> {
        val steps = ((toMs - fromMs + 39) / 40).toInt()
        return (1..steps).flatMap { onMove(200f, fromY + (toY - fromY) * it / steps, fromMs + (toMs - fromMs) * it / steps) }
    }

    // Realistic traces: minimum-jerk swipes (how a thumb accelerates and brakes), a point every
    // 8 ms with up to 2 px of jitter, density 3. The same on every run.

    @Test
    fun realisticSwipesHardDrop() {
        val swipes = mapOf(
            "60 dp in 100 ms" to trace { swipe(dp = 60f, ms = 100) },
            "60 dp in 200 ms, ending at rest" to trace { swipe(dp = 60f, ms = 200) },
            "60 dp in 200 ms, lifting while still moving" to trace { swipe(dp = 60f, ms = 200, cutAt = 0.65f) },
            "35 dp in 100 ms" to trace { swipe(dp = 35f, ms = 100) },
            "60 dp in 150 ms after a 200 ms rest" to trace {
                silentRest(ms = 200)
                swipe(dp = 60f, ms = 150)
            },
        )
        for ((name, points) in swipes) {
            assertEquals(name, listOf<Input>(SoftDropPressed, SoftDropReleased, HardDrop), play(points))
        }
    }

    @Test
    fun realisticSlowDropsNeverHardDrop() {
        val drops = mutableMapOf(
            "60 dp over 700 ms" to trace { swipe(dp = 60f, ms = 700) },
            "35 dp over 500 ms" to trace { swipe(dp = 35f, ms = 500) },
            "60 dp, held 1 s, then a fast downward flick" to trace {
                swipe(dp = 60f, ms = 200)
                hold(ms = 1000)
                swipe(dp = 40f, ms = 60)
            },
        )
        for (heldMs in listOf(200, 400, 1000)) {
            drops["60 dp in 200 ms, then held $heldMs ms"] = trace {
                swipe(dp = 60f, ms = 200)
                hold(ms = heldMs)
            }
        }
        for ((name, points) in drops) {
            assertEquals(name, listOf<Input>(SoftDropPressed, SoftDropReleased), play(points))
        }
    }

    // Curved and slanted swipes: a thumb moves in arcs. Density 3, cell 34 dp.

    @Test
    fun sidewaysSwipeStartingSteeplyUpMovesAndNeverHolds() {
        for (side in listOf(1f, -1f)) {
            for (dp in listOf(60f, 90f)) {
                val out = play(arc(dp, ms = 200, fromDeg = 60f, toDeg = 0f, side = side, up = true))
                assertMovesOnly("$dp dp, side $side", side, out)
            }
        }
    }

    @Test
    fun sidewaysSwipeArcingDownNeverDrops() {
        for (side in listOf(1f, -1f)) {
            for (dp in listOf(60f, 90f)) {
                val out = play(arc(dp, ms = 200, fromDeg = 60f, toDeg = 0f, side = side, up = false))
                assertMovesOnly("$dp dp, side $side", side, out)
            }
        }
    }

    @Test
    fun holdSlantedByTwentyFiveDegreesStillHolds() {
        for (side in listOf(1f, -1f)) {
            val out = play(arc(60f, ms = 200, fromDeg = 65f, toDeg = 65f, side = side, up = true))
            assertEquals("side $side", listOf<Input>(Hold), out)
        }
    }

    @Test
    fun hardDropSlantedByTwentyFiveDegreesStillDrops() {
        for (side in listOf(1f, -1f)) {
            val out = play(arc(60f, ms = 100, fromDeg = 65f, toDeg = 65f, side = side, up = false))
            assertEquals("side $side", listOf<Input>(SoftDropPressed, SoftDropReleased, HardDrop), out)
        }
    }

    @Test
    fun randomCurvedSidewaysSwipesRarelyHold() {
        val random = Random(SEED)
        val results = List(RANDOM_SWIPES) {
            play(
                arc(
                    dp = random.between(50f, 110f),
                    ms = random.nextInt(100, 300),
                    fromDeg = random.between(0f, 65f),
                    toDeg = random.between(-10f, 10f),
                    side = if (random.nextBoolean()) 1f else -1f,
                    up = true,
                ),
            )
        }
        val held = results.count { Hold in it }
        val moved = results.count { MoveLeftPressed in it || MoveRightPressed in it }
        assertTrue("held $held, moved $moved", held <= 1)
        assertTrue("held $held, moved $moved", moved >= RANDOM_SWIPES - 1)
    }

    @Test
    fun randomDeliberateHoldsRarelyMove() {
        val random = Random(SEED)
        val results = List(RANDOM_SWIPES) {
            val heading = random.between(65f, 115f)
            play(
                arc(
                    dp = random.between(45f, 90f),
                    ms = random.nextInt(100, 400),
                    fromDeg = heading + random.between(-5f, 5f),
                    toDeg = heading + random.between(-5f, 5f),
                    side = 1f,
                    up = true,
                ),
            )
        }
        val held = results.count { it == listOf<Input>(Hold) }
        assertTrue("held $held", held >= RANDOM_SWIPES * 98 / 100)
    }

    // A rest without events, then a flick.

    @Test
    fun aVeryShortFlickAfterASilentRestHardDrops() {
        val c = GestureController(widthPx = 1080f, cellWidthPx = 102f, density = 3f)
        val out = c.onDown(500f, 1200f, 0) +
            c.onMove(500f, 1230f, 508) +
            c.onMove(500f, 1290f, 516) +
            c.onMove(500f, 1350f, 524) +
            c.onMove(500f, 1380f, 532) +
            c.onUp(500f, 1380f, 540)
        assertEquals(listOf<Input>(SoftDropPressed, SoftDropReleased, HardDrop), out)
    }

    @Test
    fun afterASilenceTheOldPositionCountsAsHeldUntilFortyMsBefore() {
        val c = controller()
        val out = c.onDown(200f, 300f, 0) +
            c.onMove(200f, 324f, 500) +
            c.onMove(200f, 336f, 540) +
            c.onMove(200f, 348f, 580) +
            c.onUp(200f, 356f, 620)
        assertEquals(listOf<Input>(SoftDropPressed, SoftDropReleased, HardDrop), out)
    }

    @Test
    fun aSmallerJumpAfterASilenceIsNotAFlick() {
        val c = controller()
        val out = c.onDown(200f, 300f, 0) +
            c.onMove(200f, 323f, 500) +
            c.onMove(200f, 336f, 540) +
            c.onMove(200f, 348f, 580) +
            c.onUp(200f, 356f, 620)
        assertEquals(listOf<Input>(SoftDropPressed, SoftDropReleased), out)
    }

    @Test
    fun aFlickAfterARestThatIsThenHeldNeverHardDrops() {
        val out = play(
            trace {
                silentRest(ms = 500)
                swipe(dp = 60f, ms = 32)
                hold(ms = 200)
            },
        )
        assertEquals(listOf<Input>(SoftDropPressed, SoftDropReleased), out)
    }

    @Test
    fun aSlowDragAfterASilentRestNeverHardDrops() {
        val out = play(
            trace {
                silentRest(ms = 500)
                swipe(dp = 60f, ms = 700)
            },
        )
        assertEquals(listOf<Input>(SoftDropPressed, SoftDropReleased), out)
    }

    // A lift that ends mostly sideways does not hard drop.

    @Test
    fun aSidewaysSwipeStartingSteeplyDownOnlySoftDrops() {
        for (side in listOf(1f, -1f)) {
            for (dp in listOf(60f, 90f)) {
                val out = play(arc(dp, ms = 150, fromDeg = 75f, toDeg = 0f, side = side, up = false))
                assertEquals("$dp dp, side $side", listOf<Input>(SoftDropPressed, SoftDropReleased), out)
            }
        }
    }

    @Test
    fun aLiftSidewaysByExactlyTheDownRatioDoesNotHardDrop() {
        for (x in listOf(260f, 140f)) {
            val c = controller()
            val out = c.onDown(200f, 300f, 0) + c.onMove(200f, 340f, 10) + c.onUp(x, 380f, 50)
            assertEquals("x $x", listOf<Input>(SoftDropPressed, SoftDropReleased), out)
        }
    }

    @Test
    fun aLiftSidewaysByJustUnderTheDownRatioHardDrops() {
        for (x in listOf(259f, 141f)) {
            val c = controller()
            val out = c.onDown(200f, 300f, 0) + c.onMove(200f, 340f, 10) + c.onUp(x, 380f, 50)
            assertEquals("x $x", listOf<Input>(SoftDropPressed, SoftDropReleased, HardDrop), out)
        }
    }

    @Test
    fun randomCurvedDownwardSidewaysSwipesNeverHardDrop() {
        val random = Random(SEED)
        val results = List(RANDOM_SWIPES) {
            play(
                arc(
                    dp = random.between(50f, 110f),
                    ms = random.nextInt(100, 300),
                    fromDeg = random.between(0f, 75f),
                    toDeg = random.between(-10f, 10f),
                    side = if (random.nextBoolean()) 1f else -1f,
                    up = false,
                ),
            )
        }
        val dropped = results.count { HardDrop in it }
        assertEquals(0, dropped)
    }

    // Rests away from the start position. Density 1.

    @Test
    fun aTinyMoveAfterADragAndARestIsNotAFlick() {
        val c = GestureController(widthPx = 400f, cellWidthPx = 40f, density = 1f)
        val out = c.onDown(200f, 300f, 0) +
            c.onMove(200f, 310f, 40) +
            c.onMove(200f, 320f, 80) +
            c.onMove(200f, 329f, 120) +
            c.onMove(200f, 330f, 250) +
            c.onUp(200f, 330f, 260)
        assertEquals(listOf<Input>(SoftDropPressed, SoftDropReleased), out)
    }

    @Test
    fun aJumpAfterAFiftyMsSilenceIsMeasuredOverFortyMs() {
        val c = GestureController(widthPx = 400f, cellWidthPx = 40f, density = 1f)
        val out = c.onDown(200f, 300f, 0) +
            c.onMove(200f, 309f, 40) +
            c.onMove(200f, 318f, 80) +
            c.onMove(200f, 321f, 120) +
            c.onUp(200f, 334f, 170)
        assertEquals(listOf<Input>(SoftDropPressed, SoftDropReleased, HardDrop), out)
    }

    private fun assertMovesOnly(name: String, side: Float, out: List<Input>) {
        val expected = if (side > 0f) RIGHT else LEFT
        assertTrue("$name: $out", out.isNotEmpty() && out.chunked(2).all { it == expected })
    }

    private fun Random.between(from: Float, until: Float): Float = from + nextFloat() * (until - from)

    /**
     * A minimum-jerk swipe of path length [dp] whose heading turns evenly from [fromDeg] to [toDeg]
     * above (or, with [up] false, below) the horizontal. 90 degrees is straight up or down.
     */
    private fun arc(dp: Float, ms: Int, fromDeg: Float, toDeg: Float, side: Float, up: Boolean): List<Point> {
        val points = mutableListOf(Point(START_X, START_Y, 0))
        var x = START_X
        var y = START_Y
        var done = 0f
        var elapsed = 0
        while (elapsed < ms) {
            elapsed = minOf(elapsed + SAMPLE_MS, ms)
            val s = elapsed.toFloat() / ms
            val progress = s * s * s * (10f - 15f * s + 6f * s * s)
            val heading = Math.toRadians((fromDeg + (toDeg - fromDeg) * (done + progress) / 2f).toDouble())
            val step = (progress - done) * dp * TRACE_DENSITY
            x += side * step * cos(heading).toFloat()
            y += (if (up) -1f else 1f) * step * sin(heading).toFloat()
            done = progress
            val jitter = JITTER_PX[points.size % JITTER_PX.size]
            points += Point(x + jitter, y - jitter, elapsed.toLong())
        }
        return points
    }

    private data class Point(val x: Float, val y: Float, val timeMs: Long)

    private class TraceBuilder {
        val points = mutableListOf(Point(START_X, START_Y, 0))
        private var timeMs = 0L
        private var dp = 0f

        /** The finger rests and the screen reports nothing. */
        fun silentRest(ms: Int) {
            timeMs += ms
        }

        /** The finger stays down where it is, still reporting jittery points. */
        fun hold(ms: Int) = follow(ms) { 0f }

        /**
         * A minimum-jerk swipe of [dp] further down. With [cutAt] below 1 the finger lifts after
         * that fraction of the planned movement, while it is still moving.
         */
        fun swipe(dp: Float, ms: Int, cutAt: Float = 1f) = follow(ms) { dp * minJerk(it * cutAt) / minJerk(cutAt) }

        private fun follow(ms: Int, offsetDp: (Float) -> Float) {
            var elapsed = 0
            while (elapsed < ms) {
                elapsed = minOf(elapsed + SAMPLE_MS, ms)
                val jitter = JITTER_PX[points.size % JITTER_PX.size]
                val y = START_Y + TRACE_DENSITY * (dp + offsetDp(elapsed.toFloat() / ms)) + jitter
                points += Point(START_X - jitter, y, timeMs + elapsed)
            }
            timeMs += ms
            dp += offsetDp(1f)
        }

        private fun minJerk(s: Float): Float = s * s * s * (10f - 15f * s + 6f * s * s)
    }

    private fun trace(build: TraceBuilder.() -> Unit): List<Point> = TraceBuilder().apply(build).points

    /** Feeds [points] to a new controller: the first is the down, the last is the lift. */
    private fun play(points: List<Point>): List<Input> {
        val c = GestureController(widthPx = 1080f, cellWidthPx = 102f, density = TRACE_DENSITY)
        var out = c.onDown(points.first().x, points.first().y, points.first().timeMs)
        for (p in points.subList(1, points.size - 1)) out = out + c.onMove(p.x, p.y, p.timeMs)
        val lift = points.last()
        return out + c.onUp(lift.x, lift.y, lift.timeMs)
    }

    // Cancel, up and state reset

    @Test
    fun cancelWithoutSoftDropEmitsNothing() {
        val c = controller()
        assertEquals(emptyList<Input>(), c.onDown(200f, 300f, 0) + c.onCancel())
    }

    @Test
    fun cancelReleasesSoftDropOnce() {
        val c = controller()
        assertEquals(listOf<Input>(SoftDropPressed), c.onDown(200f, 300f, 0) + c.onMove(200f, 350f, 10))
        assertEquals(listOf<Input>(SoftDropReleased), c.onCancel())
        assertEquals(emptyList<Input>(), c.onCancel())
        assertEquals(emptyList<Input>(), c.onDown(200f, 300f, 1000) + c.onUp(200f, 300f, 2000))
    }

    @Test
    fun upEndsGestureSoCancelAfterUpEmitsNothing() {
        val c = controller()
        assertEquals(listOf<Input>(SoftDropPressed), c.onDown(200f, 300f, 0) + c.onMove(200f, 350f, 10))
        assertEquals(listOf<Input>(SoftDropReleased), c.onUp(200f, 350f, 500))
        assertEquals(emptyList<Input>(), c.onCancel())
    }

    @Test
    fun secondGestureStartsClean() {
        val c = controller()
        c.onDown(200f, 300f, 0)
        c.onMove(200f, 330f, 10)
        c.onMove(200f, 400f, 30)
        c.onUp(200f, 500f, 50)
        val out = c.onDown(300f, 500f, 100) + c.onUp(301f, 500f, 200)
        assertEquals(listOf<Input>(RotateCw), out)
    }

    @Test
    fun secondTapTimingUsesItsOwnStart() {
        val c = controller()
        assertEquals(listOf<Input>(RotateCw), c.onDown(200f, 300f, 0) + c.onUp(200f, 300f, 100))
        assertEquals(listOf<Input>(RotateCw), c.onDown(300f, 500f, 1000) + c.onUp(300f, 500f, 1100))
    }

    @Test
    fun downWithoutPriorUpStartsCleanGesture() {
        val c = controller()
        assertEquals(listOf<Input>(SoftDropPressed), c.onDown(200f, 300f, 0) + c.onMove(200f, 350f, 10))
        assertEquals(emptyList<Input>(), c.onDown(300f, 500f, 20))
        assertEquals(listOf<Input>(RotateCw), c.onUp(301f, 500f, 100))
    }

    private companion object {
        val RIGHT = listOf<Input>(MoveRightPressed, MoveRightReleased)
        val LEFT = listOf<Input>(MoveLeftPressed, MoveLeftReleased)
        const val START_X = 200f
        const val START_Y = 300f
        const val SAMPLE_MS = 8
        const val TRACE_DENSITY = 3f
        const val SEED = 174
        const val RANDOM_SWIPES = 2000
        val JITTER_PX = floatArrayOf(0f, 1f, -1f, 2f, -2f, 1f, 0f, -1f)
    }
}
