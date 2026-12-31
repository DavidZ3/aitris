package dev.aitris.input

import dev.aitris.engine.Input
import dev.aitris.engine.Input.HardDrop
import dev.aitris.engine.Input.Hold
import dev.aitris.engine.Input.MoveLeftPressed
import dev.aitris.engine.Input.MoveLeftReleased
import dev.aitris.engine.Input.MoveRightPressed
import dev.aitris.engine.Input.MoveRightReleased
import dev.aitris.engine.Input.RotateCcw
import dev.aitris.engine.Input.RotateCw
import dev.aitris.engine.Input.SoftDropPressed
import dev.aitris.engine.Input.SoftDropReleased
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Which finger counts when several are down (APP.md section 8, "Several fingers"). At width 400 px, cell
 * width 40 px and density 1, so a first step takes 16 px, a slow drop 20 px and a hold 32 px. [A] goes down
 * first, on the left third of the area, [B] and [C] on the right.
 */
class FingerGesturesTest {
    private val recorded = mutableListOf<Pair<Long, Input>>()
    private val gestures = FingerGestures { finger, input -> recorded += finger to input }
    private val starts = mapOf(A to 100f, B to 200f, C to 300f)

    private fun down(finger: Long, timeMs: Long) =
        gestures.onDown(finger, controller(), starts.getValue(finger), START_Y, timeMs)

    /** Moves [finger] to ([dx], [dy]) from where it went down. */
    private fun move(finger: Long, dx: Float, dy: Float, timeMs: Long) =
        gestures.onMove(finger, starts.getValue(finger) + dx, START_Y + dy, timeMs)

    private fun up(finger: Long, dx: Float, dy: Float, timeMs: Long) =
        gestures.onUp(finger, starts.getValue(finger) + dx, START_Y + dy, timeMs)

    private fun assertRecorded(vararg expected: List<Pair<Long, Input>>) =
        assertEquals(expected.toList().flatten(), recorded)

    private infix fun Long.gives(inputs: List<Input>) = inputs.map { this to it }

    // Thumbs in turns

    @Test
    fun aSwipeThatStartsBeforeTheOtherThumbLiftsCountsAndSoDoesTheOtherOne() {
        down(A, 0)
        move(A, 20f, 0f, 60)
        down(B, 80)
        move(A, 50f, 0f, 90)
        up(A, 80f, 0f, 100)
        move(B, -20f, 0f, 130)
        up(B, -50f, 0f, 160)
        assertRecorded(A gives RIGHT + RIGHT + RIGHT, B gives LEFT + LEFT)
    }

    @Test
    fun aFlickThatIsLiftedBeforeTheOtherThumbDoesAnythingStillHardDrops() {
        down(A, 0)
        move(A, 0f, 40f, 40)
        down(B, 50)
        move(B, -5f, 0f, 70)
        up(A, 0f, 80f, 80)
        move(B, -20f, 0f, 100)
        assertRecorded(A gives listOf(SoftDropPressed, SoftDropReleased, HardDrop), B gives LEFT)
    }

    @Test
    fun twoTapsInTurnsThatOverlapAreTwoRotations() {
        down(A, 0)
        down(B, 60)
        up(A, 0f, 0f, 80)
        up(B, 0f, 0f, 140)
        assertRecorded(A gives listOf(RotateCcw), B gives listOf(RotateCw))
    }

    // The newer finger takes over

    @Test
    fun theFirstStepOfTheNewerFingerEndsTheOlderOneUntilItIsLifted() {
        down(A, 0)
        move(A, 20f, 0f, 60)
        down(B, 80)
        move(B, -20f, 0f, 120)
        move(A, 90f, 0f, 130)
        move(A, 90f, 100f, 160)
        up(A, 200f, 100f, 170)
        move(B, -50f, 0f, 180)
        assertRecorded(A gives RIGHT, B gives LEFT + LEFT)

        recorded.clear()
        down(A, 300)
        move(A, 20f, 0f, 340)
        assertRecorded(A gives RIGHT)
    }

    @Test
    fun anOlderFingerThatWasEndedDoesNotTap() {
        down(A, 0)
        down(B, 50)
        move(B, -20f, 0f, 90)
        up(A, 0f, 0f, 100)
        assertRecorded(B gives LEFT)
    }

    @Test
    fun aSlowDropIsReleasedOnceAndBeforeTheStepThatEndsIt() {
        slowDropOfA()
        move(B, -20f, 0f, 440)
        move(A, 0f, 90f, 450)
        up(A, 0f, 120f, 470)
        assertRecorded(A gives listOf(SoftDropPressed, SoftDropReleased), B gives LEFT)
    }

    @Test
    fun aSlowDropIsReleasedBeforeTheSlowDropThatEndsIt() {
        slowDropOfA()
        move(B, 0f, 25f, 440)
        up(A, 0f, 40f, 500)
        up(B, 0f, 25f, 800)
        val slowDrop = listOf(SoftDropPressed, SoftDropReleased)
        assertRecorded(A gives slowDrop, B gives slowDrop)
    }

    @Test
    fun aHoldEndsTheSlowDropOfTheOlderFinger() {
        slowDropOfA()
        move(B, 0f, -40f, 440)
        assertRecorded(A gives listOf(SoftDropPressed, SoftDropReleased), B gives listOf(Hold))
    }

    @Test
    fun aHardDropWithoutAnEarlierInputEndsTheOlderFingerToo() {
        slowDropOfA()
        up(B, 0f, 60f, 430)
        assertRecorded(A gives listOf(SoftDropPressed, SoftDropReleased), B gives listOf(HardDrop))
    }

    @Test
    fun aFlickThatTheOtherThumbCutsShortDoesNotHardDrop() {
        down(A, 0)
        move(A, 0f, 40f, 50)
        down(B, 60)
        move(B, -20f, 0f, 90)
        up(A, 0f, 100f, 100)
        assertRecorded(A gives listOf(SoftDropPressed, SoftDropReleased), B gives LEFT)
    }

    // A tap leaves the other finger alone

    @Test
    fun aTapDuringADragRotatesAndTheDragGoesOn() {
        down(A, 0)
        move(A, 20f, 0f, 60)
        down(B, 100)
        up(B, 0f, 0f, 160)
        up(A, 50f, 0f, 200)
        assertRecorded(A gives RIGHT, B gives listOf(RotateCw), A gives RIGHT)
    }

    @Test
    fun aCounterClockwiseTapLeavesTheOtherFingerAloneToo() {
        down(C, 0)
        move(C, 0f, 40f, 60)
        down(A, 300)
        up(A, 0f, 0f, 350)
        up(C, 0f, 40f, 400)
        assertRecorded(C gives listOf(SoftDropPressed), A gives listOf(RotateCcw), C gives listOf(SoftDropReleased))
    }

    // Resting fingers and palms

    @Test
    fun aRestingFingerBlocksNothingAndDoesNothing() {
        down(A, 0)
        move(A, 3f, 3f, 400)
        down(B, 500)
        move(B, -20f, 0f, 540)
        up(B, -20f, 0f, 560)
        move(A, 6f, -4f, 600)
        down(B, 700)
        up(B, 0f, 0f, 760)
        down(B, 900)
        up(B, 0f, 60f, 930)
        down(B, 1100)
        up(B, 0f, -60f, 1130)
        up(A, 0f, 0f, 1200)
        assertRecorded(B gives LEFT + RotateCw + HardDrop + Hold)
    }

    @Test
    fun aFingerThatLandsAndRestsDoesNotEndASwipe() {
        down(A, 0)
        move(A, 20f, 0f, 60)
        down(B, 80)
        move(B, 6f, 6f, 90)
        move(A, 50f, 0f, 100)
        up(A, 80f, 0f, 140)
        up(B, 6f, 6f, 600)
        assertRecorded(A gives RIGHT + RIGHT + RIGHT)
    }

    // Fingers that go down together

    @Test
    fun twoFingersThatTapTogetherRotateOnce() {
        assertEquals(1, rotationsOfTwoTaps(apartMs = 0))
        assertEquals(1, rotationsOfTwoTaps(apartMs = 39))
        assertEquals(2, rotationsOfTwoTaps(apartMs = 40))
        assertEquals(2, rotationsOfTwoTaps(apartMs = 41))
    }

    private fun rotationsOfTwoTaps(apartMs: Long): Int {
        recorded.clear()
        down(A, 1000)
        down(B, 1000 + apartMs)
        up(A, 0f, 0f, 1080)
        up(B, 0f, 0f, 1090)
        return recorded.size
    }

    @Test
    fun theNewerOfTwoTapsTogetherCountsIfItIsLiftedFirst() {
        down(A, 0)
        down(B, 39)
        up(B, 0f, 0f, 80)
        up(A, 0f, 0f, 90)
        assertRecorded(B gives listOf(RotateCw))
    }

    @Test
    fun aSwipeWithTwoFingersCountsOnce() {
        down(A, 0)
        down(B, 20)
        for (i in 1..5) {
            move(A, 20f * i, 0f, 30L + 16 * i)
            move(B, 20f * i, 0f, 31L + 16 * i)
        }
        up(A, 100f, 0f, 130)
        up(B, 100f, 0f, 131)
        assertRecorded(A gives RIGHT + RIGHT + RIGHT)
    }

    @Test
    fun aFlickWithTwoFingersIsOneHardDrop() {
        down(A, 0)
        down(B, 20)
        for (i in 1..4) {
            move(B, 0f, 25f * i, 30L + 16 * i)
            move(A, 0f, 25f * i, 31L + 16 * i)
        }
        up(A, 0f, 100f, 100)
        up(B, 0f, 100f, 101)
        assertRecorded(B gives listOf(SoftDropPressed, SoftDropReleased, HardDrop))
    }

    @Test
    fun aRestingFingerThatLandedTogetherWithASwipeDoesNotBlockIt() {
        down(A, 0)
        down(B, 10)
        move(B, -20f, 0f, 60)
        up(B, -50f, 0f, 90)
        up(A, 0f, 0f, 120)
        assertRecorded(B gives LEFT + LEFT)
    }

    // Three fingers

    @Test
    fun aThirdFingerEndsBothOlderOnes() {
        slowDropOfA()
        move(B, -4f, 0f, 420)
        down(C, 500)
        move(C, -20f, 0f, 540)
        move(B, -40f, 0f, 560)
        up(A, 0f, 100f, 570)
        assertRecorded(A gives listOf(SoftDropPressed, SoftDropReleased), C gives LEFT)
    }

    @Test
    fun aFingerDoesNotEndANewerOne() {
        down(A, 0)
        down(B, 100)
        down(C, 200)
        move(B, -20f, 0f, 240)
        move(A, 20f, 0f, 250)
        move(C, -20f, 0f, 260)
        move(B, -90f, 0f, 270)
        assertRecorded(B gives LEFT, C gives LEFT)
    }

    // Cancels

    @Test
    fun aCancelEndsOnlyItsFinger() {
        slowDropOfA()
        gestures.onCancel(A)
        assertRecorded(A gives listOf(SoftDropPressed, SoftDropReleased))
        up(A, 0f, 200f, 420)
        move(B, -20f, 0f, 440)
        assertRecorded(A gives listOf(SoftDropPressed, SoftDropReleased), B gives LEFT)
    }

    @Test
    fun theCancelOfARestingFingerLeavesTheSlowDropAlone() {
        slowDropOfA()
        gestures.onCancel(B)
        assertRecorded(A gives listOf(SoftDropPressed))
    }

    @Test
    fun cancellingAllReleasesTheSlowDropOnceAndEndsEveryFinger() {
        slowDropOfA()
        gestures.cancelAll()
        move(B, -40f, 0f, 450)
        up(B, -40f, 0f, 460)
        up(A, 0f, 100f, 470)
        assertRecorded(A gives listOf(SoftDropPressed, SoftDropReleased))
    }

    @Test
    fun aFingerThatIsNotDownDoesNothing() {
        move(A, 100f, 0f, 10)
        up(A, 100f, 0f, 20)
        gestures.onCancel(A)
        assertRecorded()
    }

    // For any touches

    @Test
    fun oneFingerAtATimeGivesWhatItsControllerGives() {
        val random = Random(242)
        var timeMs = 0L
        repeat(2000) {
            recorded.clear()
            val alone = controller()
            val points = randomGesture(random, timeMs)
            val expected = points.flatMapIndexed { i, p ->
                when (i) {
                    0 -> alone.onDown(p.x, p.y, p.timeMs)
                    points.lastIndex -> alone.onUp(p.x, p.y, p.timeMs)
                    else -> alone.onMove(p.x, p.y, p.timeMs)
                }
            }
            feed(points.map { A to it })
            assertRecorded(A gives expected)
            timeMs = points.last().timeMs + random.nextLong(0, 30)
        }
    }

    /** The engine knows one slow drop: a press has to be released, by its own finger, before the next one. */
    @Test
    fun atMostOneFingerIsInASlowDrop() {
        val random = Random(243)
        var handovers = 0
        repeat(2000) {
            recorded.clear()
            val fingers = listOf(A, B, C).flatMap { id -> randomGesture(random, random.nextLong(0, 300)).map { id to it } }
            feed(fingers.sortedBy { it.second.timeMs })
            val drops = recorded.filter { it.second == SoftDropPressed || it.second == SoftDropReleased }
            for (pair in drops.chunked(2)) {
                assertEquals(pair[0].first gives listOf(SoftDropPressed, SoftDropReleased), pair)
            }
            if (drops.size > 2) handovers++
        }
        assertTrue(handovers > 200, "only $handovers runs with more than one slow drop")
    }

    /** Points of a finger in the order of their times: its first one is the down, its last one the lift. */
    private fun feed(points: List<Pair<Long, Point>>) {
        val left = points.groupingBy { it.first }.eachCount().toMutableMap()
        val seen = mutableSetOf<Long>()
        for ((finger, p) in points) {
            left[finger] = left.getValue(finger) - 1
            when {
                seen.add(finger) -> gestures.onDown(finger, controller(), p.x, p.y, p.timeMs)
                left[finger] == 0 -> gestures.onUp(finger, p.x, p.y, p.timeMs)
                else -> gestures.onMove(finger, p.x, p.y, p.timeMs)
            }
        }
    }

    private fun randomGesture(random: Random, startMs: Long): List<Point> {
        var point = Point(random.nextFloat() * WIDTH, START_Y, startMs)
        val dx = random.nextFloat() * 24f - 12f
        val dy = random.nextFloat() * 30f - 10f
        return List(random.nextInt(2, 25)) {
            point.also { point = Point(it.x + dx, it.y + dy, it.timeMs + random.nextLong(4, 20)) }
        }
    }

    private class Point(val x: Float, val y: Float, val timeMs: Long)

    /** A is 300 ms into a slow drop when B goes down at 400 ms. */
    private fun slowDropOfA() {
        down(A, 0)
        move(A, 0f, 40f, 100)
        down(B, 400)
    }

    private fun controller() = GestureController(widthPx = WIDTH, cellWidthPx = 40f, density = 1f)

    private companion object {
        const val A = 11L
        const val B = 12L
        const val C = 13L
        const val WIDTH = 400f
        const val START_Y = 300f
        val RIGHT = listOf(MoveRightPressed, MoveRightReleased)
        val LEFT = listOf(MoveLeftPressed, MoveLeftReleased)
    }
}
