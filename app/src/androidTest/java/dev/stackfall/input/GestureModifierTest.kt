package dev.stackfall.input

import android.app.Dialog
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.stackfall.PLAYFIELD_TAG
import dev.stackfall.advanceFramesUntil
import dev.stackfall.awaitFullScreen
import dev.stackfall.awaitSystemBars
import dev.stackfall.data.GameSettings
import dev.stackfall.engine.Board
import dev.stackfall.engine.GameConfig
import dev.stackfall.engine.GameEvent
import dev.stackfall.engine.GameSnapshot
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.Input
import dev.stackfall.feedback.GameFeedback
import dev.stackfall.game.GESTURE_AREA_TAG
import dev.stackfall.game.GameScreen
import dev.stackfall.game.GameViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What [gameGestures] does when the area or the cell width changes while a finger is down, and what
 * still ends a gesture. See APP.md section 8.
 *
 * The area is a box whose size and place the test sets, at density 1 so that every dp distance of
 * the controller is that many pixels. Fingers are injected on the root, so their positions are
 * fixed on the screen: a finger that is not told to move stays where it is while the box moves.
 */
@RunWith(AndroidJUnit4::class)
class GestureModifierTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var area by mutableStateOf(AREA)
    private var attached by mutableStateOf(true)
    private var parentOffset by mutableStateOf(IntOffset.Zero)
    private var replaced by mutableStateOf(false)
    private var sensitivity by mutableStateOf(SwipeSensitivity.NORMAL)
    private val cellWidth = mutableFloatStateOf(CELL)
    private val recorded = mutableListOf<Input>()
    private val recordedByReplacement = mutableListOf<Input>()

    @Before
    fun manualClock() {
        composeRule.mainClock.autoAdvance = false
    }

    @Test
    fun sidewaysDragContinuesOverAResizeWithTheOldCellWidth() {
        setBox()
        finger {
            down(START)
            moveTo(START + Offset(60f, 0f))
        }
        assertEquals(rights(2), recorded)

        change(MOVED_UP, cell = CELL * 2)
        finger { rest() }
        assertEquals("no input from the change itself", rights(2), recorded)

        finger {
            moveTo(START + Offset(135f, 0f))
            up()
        }
        // Steps at 20, 57.5, 95 and 132.5 px. With the new cell width there would be only three.
        assertEquals(rights(4), recorded)
    }

    @Test
    fun heldSoftDropContinuesOverAResizeAndIsReleasedOnceAtTheLift() {
        setBox()
        finger {
            down(START)
            moveTo(START + Offset(0f, 100f))
        }

        change(MOVED_UP, cell = CELL * 2)
        finger {
            rest()
            moveTo(START + Offset(0f, 130f))
        }
        assertEquals(listOf(Input.SoftDropPressed), recorded)

        finger {
            advanceEventTime(HELD_MS)
            up()
        }
        assertEquals(listOf(Input.SoftDropPressed, Input.SoftDropReleased), recorded)
    }

    @Test
    fun fingerAtRestDoesNothingWhenTheAreaMovesUpAndGrows() {
        assertFingerAtRestDoesNothing { change(MOVED_UP) }
    }

    @Test
    fun fingerAtRestDoesNothingWhenTheAreaMovesDownAndShrinks() {
        assertFingerAtRestDoesNothing { change(MOVED_DOWN) }
    }

    @Test
    fun fingerAtRestDoesNothingWhenTheAreaMovesWithoutAResize() {
        assertFingerAtRestDoesNothing { change(MOVED_ONLY) }
    }

    /** As when an inset goes: the padding around the area moves, the area in it does not. */
    @Test
    fun fingerAtRestDoesNothingWhenAnAncestorMovesTheArea() {
        assertFingerAtRestDoesNothing { moveParent(IntOffset(-100, -200)) }
    }

    @Test
    fun fingerLiftedRightAfterTheAreaMovedUpDoesNotHardDrop() {
        setBox()
        finger { down(START) }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)

        change(MOVED_UP)
        finger {
            advanceEventTime(HELD_MS)
            up()
        }

        assertEquals(emptyList<Input>(), recorded)
    }

    @Test
    fun tapOverAMoveOfTheAreaRotatesForTheSideItStartedOn() {
        setBox()
        // 100 px into the 600 px area: the left third.
        finger { down(Offset(AREA.left + 100f, START.y)) }

        change(MOVED_UP)
        finger { up() }

        assertEquals(listOf(Input.RotateCcw), recorded)
    }

    @Test
    fun flickOverAResizeAndAMoveDownIsOneHardDrop() {
        assertFlickIsOneHardDrop(MOVED_DOWN)
    }

    @Test
    fun flickOverAResizeAndAMoveUpIsOneHardDrop() {
        assertFlickIsOneHardDrop(MOVED_UP)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun historicalPointsAtRestAfterAMoveDoNothing() {
        setBox()
        finger { down(START) }

        change(MOVED_UP)
        finger {
            moveWithHistory(
                relativeHistoricalTimes = listOf(-16L, -8L),
                historicalCoordinates = listOf(START, START),
                delayMillis = 24,
            )
        }

        assertEquals(emptyList<Input>(), recorded)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun historicalPointsAfterAMoveAreReadWhereTheFingerWas() {
        setBox()
        finger { down(START) }

        change(MOVED_UP)
        // The swing right then left exists only in the batched points.
        finger {
            moveWithHistory(
                relativeHistoricalTimes = listOf(-16L, -8L),
                historicalCoordinates = listOf(START + Offset(60f, 0f), START + Offset(-30f, 0f)),
                delayMillis = 24,
            )
        }

        assertEquals(rights(2) + lefts(2), recorded)
    }

    @Test
    fun nextGestureUsesTheNewCellWidth() {
        setBox()
        swipeRight()
        assertEquals(rights(3), recorded)
        recorded.clear()

        change(AREA, cell = CELL * 2)
        swipeRight()

        assertEquals(rights(2), recorded)
    }

    @Test
    fun aChangeOfSensitivityAppliesFromTheNextGesture() {
        setBox()
        finger {
            down(START)
            moveTo(START + Offset(30f, 0f))
        }
        choose(SwipeSensitivity.HIGH)
        // NORMAL steps at 20 and 57.5 px, then 95. HIGH would have stepped a third time at 71.25.
        finger {
            moveTo(START + Offset(75f, 0f))
            up()
        }
        assertEquals(rights(2), recorded)
        recorded.clear()

        // HIGH steps at 15 px and then every 28.125 px.
        swipeRight()
        assertEquals(rights(5), recorded)
    }

    /** How a user changes it: on the Settings screen, with no finger on the board. */
    @Test
    fun aChangeWithNoFingerDownAppliesToTheVeryNextSwipe() {
        setBox()
        swipeRight()
        assertEquals(rights(3), recorded)
        recorded.clear()

        choose(SwipeSensitivity.HIGH)
        swipeRight()

        assertEquals(rights(5), recorded)
    }

    @Test
    fun theSensitivityTheModifierStartsWithIsUsed() {
        sensitivity = SwipeSensitivity.HIGH
        setBox()
        swipeRight()
        assertEquals(rights(5), recorded)
    }

    @Test
    fun aChangeOfSensitivityDoesNotEndAHeldSoftDrop() {
        setBox()
        finger {
            down(START)
            moveTo(START + Offset(0f, 100f))
        }
        choose(SwipeSensitivity.LOW)
        finger { rest() }
        assertEquals(listOf(Input.SoftDropPressed), recorded)

        finger {
            advanceEventTime(HELD_MS)
            up()
        }
        assertEquals(listOf(Input.SoftDropPressed, Input.SoftDropReleased), recorded)
    }

    @Test
    fun cancelAfterAResizeReleasesTheSoftDropOnce() {
        holdASoftDropOverAResize()

        finger { cancel() }

        assertEquals(listOf(Input.SoftDropPressed, Input.SoftDropReleased), recorded)
    }

    @Test
    fun removingTheModifierReleasesTheSoftDropOnce() {
        holdASoftDropOverAResize()

        composeRule.runOnIdle { attached = false }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        assertEquals(listOf(Input.SoftDropPressed, Input.SoftDropReleased), recorded)

        finger {
            moveBy(Offset(100f, 0f))
            up()
        }
        assertEquals(listOf(Input.SoftDropPressed, Input.SoftDropReleased), recorded)
    }

    @Test
    fun replacedOnInputTakesOverAlsoWithinAGesture() {
        setBox()
        finger {
            down(START)
            moveTo(START + Offset(30f, 0f))
        }

        composeRule.runOnIdle { replaced = true }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        finger {
            moveTo(START + Offset(60f, 0f))
            up()
        }
        swipeRight()

        assertEquals(rights(1), recorded)
        assertEquals(rights(1 + 3), recordedByReplacement)
    }

    /** The system bars hide once the window has focus, so a dialog keeps them until it is gone. */
    @Test
    fun swipeThatStartsBeforeTheBarsAreHiddenStillMovesThePiece() {
        val activity = composeRule.activity
        val viewModel = GameViewModel(configFactory = { GameConfig(seed = 1L) })
        val dialog = composeRule.runOnUiThread { Dialog(activity).apply { show() } }
        composeRule.waitUntil(TIMEOUT_MS) { composeRule.runOnUiThread { !activity.hasWindowFocus() } }
        composeRule.setContent { GameScreen(onQuit = {}, viewModel = viewModel, createFeedback = { SilentFeedback }) }
        composeRule.advanceFramesUntil("a game") { state(viewModel).status == GameStatus.PLAYING }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.awaitSystemBars(activity, visible = true)
        val cell = composeRule.onNodeWithTag(PLAYFIELD_TAG).fetchSemanticsNode().size.width / 10f
        val areaBefore = gestureArea()
        val startX = checkNotNull(state(viewModel).active).x
        val start = areaBefore.center

        finger {
            down(start)
            moveTo(start + Offset(cell * 0.6f, 0f))
        }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        assertEquals(startX + 1, checkNotNull(state(viewModel).active).x)

        composeRule.runOnUiThread { dialog.dismiss() }
        composeRule.awaitFullScreen(activity, settled = gestureAreaHasStopped())
        assertNotEquals("the area must have changed for this test to mean anything", areaBefore, gestureArea())
        finger { rest() }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        assertEquals("no input from the change itself", startX + 1, checkNotNull(state(viewModel).active).x)
        assertEquals(0L, state(viewModel).score)
        assertNull(state(viewModel).hold)

        finger {
            moveTo(start + Offset(cell * 2f, 0f))
            up()
        }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)

        assertEquals(startX + 3, checkNotNull(state(viewModel).active).x)
        assertEquals("nothing may drop", 0L, state(viewModel).score)
        assertEquals(Board.empty(), state(viewModel).board)
    }

    private fun choose(level: SwipeSensitivity) {
        composeRule.runOnIdle { sensitivity = level }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
    }

    private fun assertFingerAtRestDoesNothing(moveTheArea: () -> Unit) {
        setBox()
        finger {
            down(START)
            rest()
        }

        moveTheArea()
        finger {
            rest()
            rest()
            advanceEventTime(HELD_MS)
            rest()
            up()
        }

        assertEquals(emptyList<Input>(), recorded)
    }

    private fun assertFlickIsOneHardDrop(changed: IntRect) {
        setBox()
        finger {
            down(START)
            moveTo(START + Offset(0f, 30f))
        }

        change(changed, cell = CELL * 2)
        finger {
            moveTo(START + Offset(0f, 70f))
            moveTo(START + Offset(0f, 120f))
            up()
        }

        assertEquals(listOf(Input.SoftDropPressed, Input.SoftDropReleased, Input.HardDrop), recorded)
    }

    private fun holdASoftDropOverAResize() {
        setBox()
        finger {
            down(START)
            moveTo(START + Offset(0f, 100f))
        }
        change(MOVED_UP, cell = CELL * 2)
        finger { rest() }
        assertEquals(listOf(Input.SoftDropPressed), recorded)
    }

    private fun setBox() {
        val first: (Input) -> Unit = { recorded += it }
        val second: (Input) -> Unit = { recordedByReplacement += it }
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.offset { parentOffset }.fillMaxSize()) {
                    val gestures =
                        Modifier.gameGestures({ cellWidth.floatValue }, if (replaced) second else first, sensitivity)
                    Box(
                        Modifier
                            .offset { IntOffset(area.left, area.top) }
                            .size(area.width.dp, area.height.dp)
                            .testTag(BOX_TAG)
                            .then(if (attached) gestures else Modifier),
                    )
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        assertBoxIsAt(AREA)
    }

    /** Moves and resizes the box and sets the cell width, and lets the layout follow. */
    private fun change(changed: IntRect, cell: Float = CELL) {
        composeRule.runOnIdle {
            area = changed
            cellWidth.floatValue = cell
        }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        assertBoxIsAt(changed)
    }

    /** Moves the parent of the box, which moves the box on the screen but not in its parent. */
    private fun moveParent(offset: IntOffset) {
        composeRule.runOnIdle { parentOffset = offset }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        assertBoxIsAt(AREA.translate(offset))
    }

    private fun assertBoxIsAt(expected: IntRect) {
        val node = composeRule.onNodeWithTag(BOX_TAG).fetchSemanticsNode()
        val bounds = Rect(node.positionInRoot, Size(node.size.width.toFloat(), node.size.height.toFloat()))
        assertEquals(
            Rect(expected.left.toFloat(), expected.top.toFloat(), expected.right.toFloat(), expected.bottom.toFloat()),
            bounds,
        )
    }

    private fun finger(block: TouchInjectionScope.() -> Unit) {
        composeRule.onRoot().performTouchInput(block)
    }

    /** A still finger as a touch screen reports it: a pixel of jitter and back. */
    private fun TouchInjectionScope.rest() {
        moveBy(Offset(1f, 0f))
        moveBy(Offset(-1f, 0f))
    }

    private fun swipeRight() {
        finger {
            down(START)
            moveTo(START + Offset(130f, 0f))
            up()
        }
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
    }

    private fun gestureArea(): Rect =
        composeRule.onNodeWithTag(GESTURE_AREA_TAG).fetchSemanticsNode().boundsInRoot

    /** True once the gesture area has not changed for a while. */
    private fun gestureAreaHasStopped(): () -> Boolean {
        var last: Rect? = null
        var since = 0L
        return {
            val now = gestureArea()
            if (now != last) {
                last = now
                since = SystemClock.uptimeMillis()
            }
            SystemClock.uptimeMillis() - since >= STABLE_MS
        }
    }

    private fun state(viewModel: GameViewModel): GameSnapshot = composeRule.runOnUiThread { viewModel.state.value }

    private fun rights(count: Int): List<Input> =
        List(count) { listOf(Input.MoveRightPressed, Input.MoveRightReleased) }.flatten()

    private fun lefts(count: Int): List<Input> =
        List(count) { listOf(Input.MoveLeftPressed, Input.MoveLeftReleased) }.flatten()

    private object SilentFeedback : GameFeedback {
        override fun apply(settings: GameSettings) = Unit

        override fun onEvent(event: GameEvent) = Unit

        override fun update(status: GameStatus, resumed: Boolean) = Unit

        override fun release() = Unit
    }

    private companion object {
        const val BOX_TAG = "gestureBox"
        const val CELL = 50f
        const val SETTLE_MS = 100L
        const val STABLE_MS = 500L
        const val TIMEOUT_MS = 10_000L

        /** Longer than a tap, and than the time a soft drop takes to commit. */
        const val HELD_MS = 300L

        val AREA = IntRect(left = 200, top = 800, right = 800, bottom = 1400)

        /** 200 px higher, 100 px further left, and larger. */
        val MOVED_UP = IntRect(left = 100, top = 600, right = 900, bottom = 1450)

        /** 200 px lower, 100 px further right, and smaller. */
        val MOVED_DOWN = IntRect(left = 300, top = 1000, right = 750, bottom = 1450)

        /** 200 px higher and 100 px further left, at the same size. */
        val MOVED_ONLY = IntRect(left = 100, top = 600, right = 700, bottom = 1200)

        /** Inside all four areas. */
        val START = Offset(500f, 1150f)
    }
}
