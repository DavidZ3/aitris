package dev.aitris.game

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.engine.Input
import dev.aitris.input.gameGestures
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tests [gameGestures] on its own, in a plain Box, so the cell size and the area size can be set
 * directly. Covers the measurement guard, the release of a cancelled gesture, and a
 * second finger that only rests. What a resize does is in GestureModifierTest, and what a second
 * finger does in SecondThumbTest. See APP.md section 8.
 */
@RunWith(AndroidJUnit4::class)
class GameGesturesModifierTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val recorded = mutableListOf<Input>()
    private val inputsBeforeEachTouch = mutableListOf<Int>()
    private val cellWidth = mutableFloatStateOf(0f)

    @Before
    fun manualClock() {
        composeRule.mainClock.autoAdvance = false
    }

    @Test
    fun dragIsIgnoredWhileCellWidthIsNotMeasured() {
        setHost(width = HOST_WIDTH)

        composeRule.onNodeWithTag(HOST_TAG).performTouchInput { dragRight(cells = 3.5f) }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        assertEquals(emptyList<Input>(), recorded)
    }

    @Test
    fun dragMovesThreeColumnsAfterCellWidthIsMeasured() {
        setHost(width = HOST_WIDTH)
        composeRule.runOnIdle { cellWidth.floatValue = CELL_PX }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        composeRule.onNodeWithTag(HOST_TAG).performTouchInput { dragRight(cells = THREE_STEP_CELLS) }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        assertEquals(rightMoves(count = 3), recorded)
    }

    @Test
    fun dragIsIgnoredWhenAreaIsNarrowerThan10Px() {
        setHost(width = NARROW_WIDTH)
        composeRule.runOnIdle { cellWidth.floatValue = CELL_PX }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        composeRule.onNodeWithTag(HOST_TAG).performTouchInput { dragRight(cells = 3.5f) }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        assertEquals(emptyList<Input>(), recorded)
    }

    @Test
    fun eachTouchIsReportedOnceAsSoonAsTheFingerIsDown() {
        setHost(width = HOST_WIDTH)
        composeRule.runOnIdle { cellWidth.floatValue = CELL_PX }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        composeRule.onNodeWithTag(HOST_TAG).performTouchInput { down(center) }
        composeRule.runOnIdle { assertEquals("at the first finger", listOf(0), inputsBeforeEachTouch) }

        composeRule.onNodeWithTag(HOST_TAG).performTouchInput {
            moveTo(center + Offset(CELL_PX * THREE_STEP_CELLS, 0f), delayMillis = 16)
            up()
            advanceEventTime(INPUT_SETTLE_MS)
            dragRight(cells = THREE_STEP_CELLS)
        }
        composeRule.runOnIdle {
            assertEquals(rightMoves(count = 6), recorded)
            assertEquals("after the second one", listOf(0, rightMoves(count = 3).size), inputsBeforeEachTouch)
        }
    }

    @Test
    fun cancelledTouchReleasesHeldSoftDrop() {
        setHost(width = HOST_WIDTH)
        composeRule.runOnIdle { cellWidth.floatValue = CELL_PX }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        composeRule.onNodeWithTag(HOST_TAG).performTouchInput {
            down(center)
            moveTo(center + Offset(0f, CELL_PX * 3f), delayMillis = 16)
            cancel()
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        assertEquals(listOf(Input.SoftDropPressed, Input.SoftDropReleased), recorded)
    }

    @Test
    fun touchAfterACancelIsANewGesture() {
        setHost(width = HOST_WIDTH)
        composeRule.runOnIdle { cellWidth.floatValue = CELL_PX }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        composeRule.onNodeWithTag(HOST_TAG).performTouchInput {
            down(center)
            moveTo(center + Offset(0f, CELL_PX * 3f), delayMillis = 16)
            cancel()
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)
        recorded.clear()

        composeRule.onNodeWithTag(HOST_TAG).performTouchInput { dragRight(cells = THREE_STEP_CELLS) }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        assertEquals(rightMoves(count = 3), recorded)
    }

    @Test
    fun secondPointerThatRestsDoesNotChangeTheFirstPointersGesture() {
        setHost(width = HOST_WIDTH)
        composeRule.runOnIdle { cellWidth.floatValue = CELL_PX }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        // Pointer 1 swipes. Pointer 0 is the intruder: it has the lower id, so it comes first in the
        // event's change list, and it moves by less than the slop.
        composeRule.onNodeWithTag(HOST_TAG).performTouchInput {
            down(1, center)
            down(0, center + Offset(0f, CELL_PX * 2f))
            move()
            moveTo(0, center + Offset(5f, CELL_PX * 2f + 5f))
            move()
            moveTo(1, center + Offset(CELL_PX * THREE_STEP_CELLS, 0f))
            move()
            up(0)
            move()
            up(1)
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        assertEquals(rightMoves(count = 3), recorded)
        assertEquals("both fingers are touches", listOf(0, 0), inputsBeforeEachTouch)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun historicalPointsAreForwardedOldestFirst() {
        setHost(width = HOST_WIDTH)
        composeRule.runOnIdle { cellWidth.floatValue = CELL_PX }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        // The swing right then left exists only in the batched points: the current point of the
        // move is back at the start, so dropping the history would record nothing.
        composeRule.onNodeWithTag(HOST_TAG).performTouchInput {
            down(center)
            moveWithHistory(
                relativeHistoricalTimes = listOf(-16L, -8L),
                historicalCoordinates = listOf(center + Offset(CELL_PX * 1.2f, 0f), center + Offset(-CELL_PX * 0.6f, 0f)),
                delayMillis = 24,
            )
            up()
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        assertEquals(rightMoves(count = 2) + leftMoves(count = 2), recorded)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun historicalPointsKeepTheirOwnTimes() {
        setHost(width = HOST_WIDTH, density = 1f)
        composeRule.runOnIdle { cellWidth.floatValue = CELL_PX }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        // A slow drag, 9 px every 40 ms (225 dp/s), mostly in batched points. Fed with the time of
        // the current point, or dropped, the same positions look like a flick after a rest.
        composeRule.onNodeWithTag(HOST_TAG).performTouchInput {
            down(center)
            updatePointerTo(0, center + Offset(0f, 45f))
            moveWithHistory(
                relativeHistoricalTimes = listOf(-160L, -120L, -80L, -40L),
                historicalCoordinates = listOf(9f, 18f, 27f, 36f).map { center + Offset(0f, it) },
                delayMillis = 200,
            )
            up()
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        assertEquals(listOf(Input.SoftDropPressed, Input.SoftDropReleased), recorded)
    }

    @Test
    fun sidewaysSwipeThatStartsSteeplyUpMovesAndDoesNotHold() {
        setHost(width = HOST_WIDTH, density = 1f)
        composeRule.runOnIdle { cellWidth.floatValue = CELL_PX }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        composeRule.onNodeWithTag(HOST_TAG).performTouchInput {
            down(center)
            for (offset in listOf(Offset(7f, -11f), Offset(16f, -22f), Offset(30f, -32f), Offset(50f, -40f), Offset(75f, -45f))) {
                moveTo(center + offset, delayMillis = 16)
            }
            up()
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        assertEquals(rightMoves(count = 2), recorded)
    }

    @Test
    fun dragUsesDensityForSlopAtDensity1() {
        setHost(width = HOST_WIDTH, density = 1f)
        composeRule.runOnIdle { cellWidth.floatValue = SLOP_CELL_PX }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        composeRule.onNodeWithTag(HOST_TAG).performTouchInput { dragRight(px = SLOP_DRAG_PX, durationMs = SLOW_DRAG_MS) }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        // 11 px is past the 10 dp slop at density 1, so the axis locks and one step is taken.
        // (The second step would need 11.5 px.)
        assertEquals(rightMoves(count = 1), recorded)
    }

    @Test
    fun dragUsesDensityForSlopAtDensity3() {
        setHost(width = HOST_WIDTH, density = 3f)
        composeRule.runOnIdle { cellWidth.floatValue = SLOP_CELL_PX }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        composeRule.onNodeWithTag(HOST_TAG).performTouchInput { dragRight(px = SLOP_DRAG_PX, durationMs = SLOW_DRAG_MS) }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        // The same 11 px is short of the 30 px slop at density 3, so the drag never commits.
        assertEquals(emptyList<Input>(), recorded)
    }

    @Test
    fun flickUsesDensityForVelocityAtDensity1() {
        setHost(width = HOST_WIDTH, density = 1f)
        composeRule.runOnIdle { cellWidth.floatValue = CELL_PX }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        composeRule.onNodeWithTag(HOST_TAG).performTouchInput { dragDown(px = FLICK_DRAG_PX, durationMs = FLICK_MS) }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        // 100 px in 125 ms is 100 dp at density 1: past the 28 dp distance and the 300 dp/s velocity (800 dp/s).
        assertEquals(listOf(Input.SoftDropPressed, Input.SoftDropReleased, Input.HardDrop), recorded)
    }

    @Test
    fun flickUsesDensityForVelocityAtDensity3() {
        setHost(width = HOST_WIDTH, density = 3f)
        composeRule.runOnIdle { cellWidth.floatValue = CELL_PX }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        composeRule.onNodeWithTag(HOST_TAG).performTouchInput { dragDown(px = FLICK_DRAG_PX, durationMs = FLICK_MS) }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        // The same swipe is 33 dp at density 3: past the distance, but only 267 dp/s, so no hard drop.
        assertEquals(listOf(Input.SoftDropPressed, Input.SoftDropReleased), recorded)
    }

    @Test
    fun slidingThenSwipingDownMovesAndThenHardDrops() {
        setHost(width = HOST_WIDTH, density = 1f)
        composeRule.runOnIdle { cellWidth.floatValue = CELL_PX }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        composeRule.onNodeWithTag(HOST_TAG).performTouchInput {
            down(center)
            for (offset in listOf(Offset(60f, 0f), Offset(60f, 25f), Offset(60f, 50f), Offset(60f, 75f))) {
                moveTo(center + offset, delayMillis = 16)
            }
            up()
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        assertEquals(
            rightMoves(count = 2) + listOf(Input.SoftDropPressed, Input.SoftDropReleased, Input.HardDrop),
            recorded,
        )
    }

    private fun setHost(width: Dp, density: Float? = null) {
        val host: @Composable () -> Unit = {
            Box(
                Modifier
                    .testTag(HOST_TAG)
                    .size(width = width, height = HOST_HEIGHT)
                    .gameGestures(
                        cellWidthPx = { cellWidth.floatValue },
                        onInput = { _, input -> recorded += input },
                        onTouchStart = { inputsBeforeEachTouch += recorded.size },
                    ),
            )
        }
        composeRule.setContent {
            if (density == null) {
                host()
            } else {
                CompositionLocalProvider(LocalDensity provides Density(density)) { host() }
            }
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)
    }

    private fun rightMoves(count: Int): List<Input> =
        List(count) { listOf(Input.MoveRightPressed, Input.MoveRightReleased) }.flatten()

    private fun leftMoves(count: Int): List<Input> =
        List(count) { listOf(Input.MoveLeftPressed, Input.MoveLeftReleased) }.flatten()

    private fun androidx.compose.ui.test.TouchInjectionScope.dragRight(cells: Float) {
        down(center)
        moveTo(center + Offset(CELL_PX * cells, 0f), delayMillis = 16)
        up()
    }

    private fun androidx.compose.ui.test.TouchInjectionScope.dragRight(px: Float, durationMs: Long) {
        down(center)
        moveTo(center + Offset(px, 0f), delayMillis = durationMs)
        up()
    }

    private fun androidx.compose.ui.test.TouchInjectionScope.dragDown(px: Float, durationMs: Long) {
        // Points every 25 ms: one long move would read as a rest followed by a flick.
        down(center)
        for (step in 1..DRAG_STEPS) {
            moveTo(center + Offset(0f, px * step / DRAG_STEPS), delayMillis = durationMs / DRAG_STEPS)
        }
        up()
    }

    private companion object {
        const val HOST_TAG = "gestureHost"
        const val CELL_PX = 50f
        const val THREE_STEP_CELLS = 2f
        const val SLOP_CELL_PX = 10f
        const val SLOP_DRAG_PX = 11f
        const val SLOW_DRAG_MS = 400L
        const val FLICK_DRAG_PX = 100f
        const val FLICK_MS = 125L
        const val DRAG_STEPS = 5
        const val INPUT_SETTLE_MS = 100L
        val HOST_WIDTH: Dp = 300.dp
        val NARROW_WIDTH: Dp = 2.dp
        val HOST_HEIGHT: Dp = 300.dp
    }
}
