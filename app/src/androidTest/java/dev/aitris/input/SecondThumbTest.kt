package dev.aitris.input

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.engine.Input
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Two real pointers on [gameGestures] (APP.md section 8, "Several fingers"). The rule itself is tested in
 * FingerGesturesTest; this is about what the modifier makes of the events of several fingers.
 *
 * The area is 600 px wide with cells of 50 px at density 1: a first step takes 20 px and a tap left of
 * 200 px turns counter-clockwise. It lies in a larger host, on which the fingers are put, so that they stay
 * where they are when the area moves.
 */
@RunWith(AndroidJUnit4::class)
class SecondThumbTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val recorded = mutableListOf<Input>()

    /** The finger of each touch start and of each input, in the order they came. */
    private val log = mutableListOf<Pair<Long, Input?>>()
    private val cellWidth = mutableFloatStateOf(CELL)
    private var areaTop by mutableIntStateOf(0)
    private var attached by mutableStateOf(true)

    @Before
    fun setHost() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.size(600.dp, 900.dp).testTag(HOST_TAG)) {
                    val gestures = Modifier.gameGestures(
                        cellWidthPx = { cellWidth.floatValue },
                        onInput = { finger, input ->
                            recorded += input
                            log += finger to input
                        },
                        onTouchStart = { log += it to null },
                    )
                    Box(
                        Modifier
                            .offset { IntOffset(0, areaTop) }
                            .size(600.dp, 600.dp)
                            .then(if (attached) gestures else Modifier),
                    )
                }
            }
        }
        settle()
    }

    @Test
    fun overlappingSwipesBothArriveWhenTheFirstFingerLiftsFirst() {
        touch {
            down(0, LEFT_THUMB)
            swipe(0, LEFT_THUMB, Offset(130f, 0f))
            down(1, RIGHT_THUMB)
            advanceEventTime(40)
            up(0)
            swipe(1, RIGHT_THUMB, Offset(-130f, 0f))
            up(1)
        }
        assertEquals(RIGHT + RIGHT + RIGHT + LEFT + LEFT + LEFT, recorded)
    }

    @Test
    fun overlappingSwipesBothArriveWhenTheFirstFingerLiftsLast() {
        touch {
            down(0, LEFT_THUMB)
            swipe(0, LEFT_THUMB, Offset(130f, 0f))
            down(1, RIGHT_THUMB)
            swipe(1, RIGHT_THUMB, Offset(-130f, 0f))
            moveBy(0, Offset(100f, 0f))
            up(1)
            moveBy(0, Offset(0f, 200f))
            up(0)
        }
        assertEquals(RIGHT + RIGHT + RIGHT + LEFT + LEFT + LEFT, recorded)
    }

    @Test
    fun everyGestureArrivesNextToARestingFinger() {
        touch {
            down(0, LEFT_THUMB)
            advanceEventTime(400)
            down(1, RIGHT_THUMB)
            swipe(1, RIGHT_THUMB, Offset(-60f, 0f))
            up(1)
            advanceEventTime(100)
            down(1, RIGHT_THUMB)
            advanceEventTime(60)
            up(1)
            advanceEventTime(100)
            down(1, RIGHT_THUMB)
            swipe(1, RIGHT_THUMB, Offset(0f, 120f))
            up(1)
            advanceEventTime(100)
            down(1, RIGHT_THUMB)
            swipe(1, RIGHT_THUMB, Offset(0f, -80f))
            up(1)
            up(0)
        }
        assertEquals(
            LEFT + LEFT + Input.RotateCw + Input.SoftDropPressed + Input.SoftDropReleased + Input.HardDrop + Input.Hold,
            recorded,
        )
    }

    @Test
    fun aTapDuringADragRotatesAndTheDragGoesOn() {
        touch {
            down(1, RIGHT_THUMB)
            swipe(1, RIGHT_THUMB, Offset(-30f, 0f))
            down(0, LEFT_THUMB)
            advanceEventTime(60)
            up(0)
            moveBy(1, Offset(-30f, 0f))
            up(1)
        }
        assertEquals(LEFT + Input.RotateCcw + LEFT, recorded)
    }

    @Test
    fun aSlowDropEndsBeforeTheStepOfTheSecondFinger() {
        touch {
            down(0, LEFT_THUMB)
            swipe(0, LEFT_THUMB, Offset(0f, 60f))
            advanceEventTime(300)
            down(1, RIGHT_THUMB)
            swipe(1, RIGHT_THUMB, Offset(-30f, 0f))
            up(0)
            up(1)
        }
        assertEquals(listOf(Input.SoftDropPressed, Input.SoftDropReleased) + LEFT, recorded)
    }

    @Test
    fun eachFingerIsReportedWhenItGoesDownAndNamedWithItsInputs() {
        touch {
            down(0, LEFT_THUMB)
            swipe(0, LEFT_THUMB, Offset(30f, 0f))
            down(1, RIGHT_THUMB)
            advanceEventTime(60)
            up(1)
            up(0)
        }
        val (first, second) = log.filter { it.second == null }.map { it.first }
        assertEquals(
            listOf(first to null) + RIGHT.map { first to it } + listOf(second to null, second to Input.RotateCw),
            log,
        )
        assertEquals("two names", 2, setOf(first, second).size)
    }

    /** Android gives the number of a lifted finger to the next one, also while another one stays down. */
    @Test
    fun aFingerThatWasEndedCountsAgainAfterALift() {
        touch {
            down(0, LEFT_THUMB)
            advanceEventTime(400)
            down(1, RIGHT_THUMB)
            swipe(1, RIGHT_THUMB, Offset(-30f, 0f))
            moveBy(0, Offset(100f, 0f))
            up(0)
            advanceEventTime(100)
            down(0, LEFT_THUMB)
            swipe(0, LEFT_THUMB, Offset(30f, 0f))
            up(0)
            up(1)
        }
        assertEquals(LEFT + RIGHT, recorded)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theBatchedPointsOfTheSecondFingerCount() {
        touch {
            down(0, LEFT_THUMB)
            advanceEventTime(400)
            down(1, RIGHT_THUMB)
            // The swing left then right exists only in the batched points.
            moveWithHistoryMultiPointer(
                relativeHistoricalTimes = listOf(-16L, -8L),
                historicalCoordinates = listOf(
                    listOf(LEFT_THUMB, LEFT_THUMB),
                    listOf(RIGHT_THUMB + Offset(-30f, 0f), RIGHT_THUMB + Offset(20f, 0f)),
                ),
                delayMillis = 24,
            )
            up(1)
            up(0)
        }
        assertEquals(LEFT + RIGHT, recorded)
    }

    /** Each finger counts from where the area was when that finger went down. */
    @Test
    fun aMoveOfTheAreaBetweenTwoFingersIsNoMovementOfEither() {
        touch {
            down(0, LEFT_THUMB)
            advanceEventTime(400)
        }
        composeRule.runOnIdle { areaTop = 100 }
        settle()
        touch {
            down(1, RIGHT_THUMB)
            advanceEventTime(400)
            moveBy(1, Offset(1f, 0f))
            moveBy(0, Offset(1f, 0f))
        }
        assertEquals(emptyList<Input>(), recorded)

        touch {
            swipe(1, RIGHT_THUMB, Offset(-30f, 0f))
            up(1)
            up(0)
        }
        assertEquals(LEFT, recorded)
    }

    /** The first finger went down before the well was measured. It is ignored and blocks nothing. */
    @Test
    fun anIgnoredFingerDoesNotBlockTheNextOne() {
        composeRule.runOnIdle { cellWidth.floatValue = 0f }
        settle()
        touch { down(0, LEFT_THUMB) }
        composeRule.runOnIdle { cellWidth.floatValue = CELL }
        settle()
        touch {
            moveBy(0, Offset(100f, 0f))
            down(1, RIGHT_THUMB)
            swipe(1, RIGHT_THUMB, Offset(-30f, 0f))
            up(1)
            up(0)
        }
        assertEquals(LEFT, recorded)
    }

    @Test
    fun aCancelEndsBothFingersAndTheNextTouchCounts() {
        touch {
            down(0, LEFT_THUMB)
            swipe(0, LEFT_THUMB, Offset(0f, 60f))
            down(1, RIGHT_THUMB)
            cancel()
        }
        assertEquals(listOf(Input.SoftDropPressed, Input.SoftDropReleased), recorded)
        recorded.clear()

        touch {
            down(0, LEFT_THUMB)
            swipe(0, LEFT_THUMB, Offset(30f, 0f))
            up(0)
        }
        assertEquals(RIGHT, recorded)
    }

    @Test
    fun removingTheModifierEndsBothFingers() {
        touch {
            down(0, LEFT_THUMB)
            swipe(0, LEFT_THUMB, Offset(0f, 60f))
            down(1, RIGHT_THUMB)
        }
        composeRule.runOnIdle { attached = false }
        settle()
        touch {
            swipe(1, RIGHT_THUMB, Offset(-60f, 0f))
            up(1)
            up(0)
        }
        assertEquals(listOf(Input.SoftDropPressed, Input.SoftDropReleased), recorded)
    }

    private fun touch(block: TouchInjectionScope.() -> Unit) {
        composeRule.onNodeWithTag(HOST_TAG).performTouchInput(block)
        settle()
    }

    private fun settle() = composeRule.mainClock.advanceTimeBy(SETTLE_MS)

    /** Moves the pointer [id] by [distance] in five points of 16 ms. */
    private fun TouchInjectionScope.swipe(id: Int, from: Offset, distance: Offset) {
        for (i in 1..5) moveTo(id, from + distance * (i / 5f), delayMillis = 16)
    }

    private companion object {
        const val HOST_TAG = "host"
        const val CELL = 50f
        const val SETTLE_MS = 100L
        val LEFT_THUMB = Offset(150f, 350f)
        val RIGHT_THUMB = Offset(450f, 350f)
        val LEFT = listOf(Input.MoveLeftPressed, Input.MoveLeftReleased)
        val RIGHT = listOf(Input.MoveRightPressed, Input.MoveRightReleased)
    }
}
