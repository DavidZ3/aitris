package dev.aitris.game

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.PLAYFIELD_TAG
import dev.aitris.awaitSystemBars
import dev.aitris.engine.GameStatus
import dev.aitris.engine.PieceType
import dev.aitris.isPlayfieldShown
import dev.aitris.nav.Routes
import dev.aitris.nav.AiTrisNavHost
import dev.aitris.startGameFromMenu
import dev.aitris.ui.theme.AiTrisTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Drives the game screen with touch input and checks the resulting game state, so the wiring of
 * `gameGestures` into `GameScreen` is covered without a manual run. See APP.md sections 8 and 12.
 *
 * The frame clock is driven by hand. Touches are placed relative to the gesture area (everything
 * under the top bar, tagged [GESTURE_AREA_TAG]) or the playfield. The gesture area is as wide as the
 * screen inside its padding, so its left third starts at the area's left edge. Its cell width is one
 * tenth of the playfield width.
 */
@RunWith(AndroidJUnit4::class)
class GameGesturesTest {
    /**
     * A plain activity hosting [AiTrisNavHost] with a controller the test owns. The game's view
     * model is scoped to its back-stack entry, so the test needs that entry to read the game state.
     */
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navController: NavHostController
    private lateinit var viewModel: GameViewModel

    @Before
    fun startGameFromMenuAndMeasureLayout() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AiTrisTheme {
                val controller = rememberNavController()
                navController = controller
                AiTrisNavHost(navController = controller)
            }
        }
        composeRule.startGameFromMenu()
        viewModel = ViewModelProvider(navController.getBackStackEntry(Routes.GAME))[GameViewModel::class.java]
        check(composeRule.isPlayfieldShown())
        composeRule.awaitSystemBars(composeRule.activity, visible = false)
        advanceFramesUntil { viewModel.state.value.status == GameStatus.PLAYING }
        // One frame to measure the playfield (sets the cell size), one to apply the change.
        repeat(SETTLE_FRAMES) { composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS) }
        ensureRotatablePiece()
    }

    @Test
    fun tapOnWellRightOfThirdRotatesClockwise() {
        val before = checkNotNull(viewModel.state.value.active)

        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput {
            down(center)
            advanceEventTime(TAP_HOLD_MS)
            up()
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        assertEquals(before.rotation.cw(), checkNotNull(viewModel.state.value.active).rotation)
    }

    @Test
    fun tapRightOfTheWellRotatesClockwise() {
        val before = checkNotNull(viewModel.state.value.active)
        val target = besideTheWell(rightSide = true)

        composeRule.onNodeWithTag(GESTURE_AREA_TAG).performTouchInput {
            down(target)
            advanceEventTime(TAP_HOLD_MS)
            up()
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        assertEquals(before.rotation.cw(), checkNotNull(viewModel.state.value.active).rotation)
    }

    @Test
    fun tapLeftOfTheWellRotatesCounterClockwise() {
        val before = checkNotNull(viewModel.state.value.active)
        val target = besideTheWell(rightSide = false)

        composeRule.onNodeWithTag(GESTURE_AREA_TAG).performTouchInput {
            down(target)
            advanceEventTime(TAP_HOLD_MS)
            up()
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        assertEquals(before.rotation.ccw(), checkNotNull(viewModel.state.value.active).rotation)
    }

    @Test
    fun dragStartingBesideTheWellMovesTheActivePiece() {
        val cell = cellWidthPx()
        val before = checkNotNull(viewModel.state.value.active)
        val start = besideTheWell(rightSide = false)

        composeRule.onNodeWithTag(GESTURE_AREA_TAG).performTouchInput {
            down(start)
            moveTo(start + Offset(cell * DRAG_CELLS, 0f), delayMillis = 16)
            up()
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        assertTrue(checkNotNull(viewModel.state.value.active).x > before.x)
    }

    @Test
    fun tapOnTopBarIsIgnored() {
        val before = checkNotNull(viewModel.state.value.active)

        composeRule.onNodeWithText("NEXT").performTouchInput {
            down(center)
            advanceEventTime(TAP_HOLD_MS)
            up()
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        assertEquals(before.rotation, checkNotNull(viewModel.state.value.active).rotation)
    }

    @Test
    fun tapInLeftThirdOfWellRotatesCounterClockwise() {
        // 20% of the way across the gesture area is in the left third (before 1/3), inside the well.
        val before = checkNotNull(viewModel.state.value.active)
        val area = composeRule.onNodeWithTag(GESTURE_AREA_TAG).fetchSemanticsNode().size

        composeRule.onNodeWithTag(GESTURE_AREA_TAG).performTouchInput {
            down(Offset(area.width * 0.2f, area.height / 2f))
            advanceEventTime(TAP_HOLD_MS)
            up()
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        assertEquals(before.rotation.ccw(), checkNotNull(viewModel.state.value.active).rotation)
    }

    @Test
    fun tapInGapAboveGestureAreaIsIgnored() {
        // The gap between the HUD and the Row belongs to the outer Column, not to the gesture area.
        val before = checkNotNull(viewModel.state.value.active)
        val area = composeRule.onNodeWithTag(GESTURE_AREA_TAG).fetchSemanticsNode().size
        val gapY = -COLUMN_GAP_DP * composeRule.activity.resources.displayMetrics.density / 2f

        composeRule.onNodeWithTag(GESTURE_AREA_TAG).performTouchInput {
            down(Offset(area.width / 2f, gapY))
            advanceEventTime(TAP_HOLD_MS)
            up()
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        assertEquals(before.rotation, checkNotNull(viewModel.state.value.active).rotation)
    }

    @Test
    fun horizontalDragOfTwoCellsMovesActivePieceThreeColumns() {
        val cell = cellWidthPx()
        val before = checkNotNull(viewModel.state.value.active)

        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput {
            down(center)
            moveTo(center + Offset(cell * DRAG_CELLS, 0f), delayMillis = 16)
            up()
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        assertEquals(before.x + 3, checkNotNull(viewModel.state.value.active).x)
    }

    @Test
    fun fastDownFlickHardDropsActivePiece() {
        val cell = cellWidthPx()
        val before = viewModel.state.value
        assertNotNull(before.active)

        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput {
            down(center)
            moveTo(center + Offset(0f, cell * 2f), delayMillis = 20)
            moveTo(center + Offset(0f, cell * 4f), delayMillis = 20)
            moveTo(center + Offset(0f, cell * 6f), delayMillis = 20)
            up()
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        val after = viewModel.state.value
        assertTrue("hard drop should award points", after.score > before.score)
        assertTrue("the piece should lock into the board", after.board != before.board)
        assertNotNull("a new piece should spawn", after.active)
    }

    @Test
    fun upwardDragHoldsActivePiece() {
        val cell = cellWidthPx()
        val before = checkNotNull(viewModel.state.value.active)

        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput {
            down(center)
            moveTo(center + Offset(0f, -cell * 2f), delayMillis = 200)
            moveTo(center + Offset(0f, -cell * 4f), delayMillis = 200)
            up()
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        val after = viewModel.state.value
        assertEquals(before.type, after.hold)
        assertNotNull(after.active)
    }

    /** One finger goes down once and stays: it drops one piece, and the next one falls by itself (#232). */
    @Test
    fun aSlowDropEndsWithItsPieceAndTheNextTouchStartsAnother() {
        slowDropUntilThePieceLocks()
        val locked = viewModel.state.value
        val spawned = checkNotNull(locked.active)

        composeRule.mainClock.advanceTimeBy(UNDER_ONE_ROW_MS)
        val waiting = viewModel.state.value
        assertEquals("the next piece must not fall fast", spawned.y, checkNotNull(waiting.active).y)
        assertEquals("no points for it", locked.score, waiting.score)

        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput { up() }
        startSlowDrop()
        composeRule.mainClock.advanceTimeBy(UNDER_ONE_ROW_MS)
        assertTrue("a new touch drops it", checkNotNull(viewModel.state.value.active).y < spawned.y - 5)
        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput { up() }
    }

    /** The flick was meant for the piece that has just locked. A little later the same flick counts (#232). */
    @Test
    fun aFlickRightAfterAnAutomaticLockDoesNotDropTheNextPiece() {
        slowDropUntilThePieceLocks()
        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput { up() }

        flickDown()
        composeRule.mainClock.advanceTimeBy(GUARD_MS)
        assertEquals("right after the lock", 1, viewModel.state.value.stats.pieces)

        flickDown()
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)
        assertEquals("later", 2, viewModel.state.value.stats.pieces)
    }

    /** The finger is down at the lock and pulls right after it: that was for the piece that locked (#232). */
    @Test
    fun aRestingFingerThatPullsRightAfterTheLockDropsNothing() {
        lockUnderARestingFinger()
        val spawned = checkNotNull(viewModel.state.value.active)

        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput { flickPoints() }
        composeRule.mainClock.advanceTimeBy(UNDER_ONE_ROW_MS)
        assertEquals(spawned.y, checkNotNull(viewModel.state.value.active).y)

        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput { up() }
        flickDown()
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)
        assertEquals("a new touch", 2, viewModel.state.value.stats.pieces)
    }

    /** A little later its pull is for the new piece, but its flick still slams nothing down (#232). */
    @Test
    fun aRestingFingerSlowDropsTheNewPieceLaterButDoesNotHardDropIt() {
        lockUnderARestingFinger()
        val spawned = checkNotNull(viewModel.state.value.active)
        composeRule.mainClock.advanceTimeBy(GUARD_MS)

        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput { flickPoints() }
        composeRule.mainClock.advanceTimeBy(SHORT_PULL_MS)
        val pulled = checkNotNull(viewModel.state.value.active)
        assertTrue("the pull drops it", pulled.y < spawned.y)

        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput { up() }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)
        assertEquals("the lift does not lock it", 1, viewModel.state.value.stats.pieces)

        flickDown()
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)
        assertEquals("a new touch", 2, viewModel.state.value.stats.pieces)
    }

    /** Leaves the finger down, less than 200 ms after the lock. */
    private fun lockUnderARestingFinger() {
        startSlowDrop()
        composeRule.mainClock.advanceTimeBy(TO_THE_FLOOR_MS)
        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput { up() }
        assertEquals("still in play", 0, viewModel.state.value.stats.pieces)
        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput { down(center) }
        advanceFramesUntil { viewModel.state.value.stats.pieces == 1 }
    }

    /** Slide, lock, slide on with the same finger, pull down: the new piece was meant (#232). */
    @Test
    fun aSlideAcrossALockDropsTheNewPieceOnceItHasMovedIt() {
        startSlowDrop()
        composeRule.mainClock.advanceTimeBy(TO_THE_FLOOR_MS)
        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput { up() }

        val cell = cellWidthPx()
        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput {
            down(center)
            moveTo(center + Offset(cell, 0f), delayMillis = 16)
        }
        advanceFramesUntil { viewModel.state.value.stats.pieces == 1 }
        val spawned = checkNotNull(viewModel.state.value.active)

        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput {
            moveTo(center + Offset(cell * 2f, 0f), delayMillis = 16)
        }
        // Two frames: the pull has to come within the 200 ms, or the step would make no difference.
        repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
        assertTrue("the slide goes on", checkNotNull(viewModel.state.value.active).x > spawned.x)

        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput {
            moveTo(center + Offset(cell * 2f, cell * 2f), delayMillis = 16)
        }
        composeRule.mainClock.advanceTimeBy(UNDER_ONE_ROW_MS)
        assertTrue("the pull drops it", checkNotNull(viewModel.state.value.active).y < spawned.y - 5)
        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput { up() }
    }

    /** The second thumb goes down before the first one lifts, and both swipes move the piece (#242). */
    @Test
    fun twoOverlappingSwipesBothMoveThePiece() {
        val cell = cellWidthPx()
        val before = checkNotNull(viewModel.state.value.active)

        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput {
            val second = secondThumb()
            down(0, center)
            moveTo(0, center + Offset(cell * DRAG_CELLS, 0f), delayMillis = 60)
            down(1, second)
            advanceEventTime(40)
            up(0)
            moveTo(1, second + Offset(-cell * 0.6f, 0f), delayMillis = 60)
            up(1)
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)

        assertEquals(before.x + 3 - 1, checkNotNull(viewModel.state.value.active).x)
    }

    /** Of two fingers, only the one that was down at the lock is held back (ADR 0022, #242). */
    @Test
    fun aFingerFromBeforeTheLockHardDropsNothingAndTheOneAfterItDoes() {
        lockUnderARestingFinger()
        composeRule.mainClock.advanceTimeBy(GUARD_MS)

        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput {
            down(1, secondThumb())
            advanceEventTime(100)
            flickPoints()
            up(0)
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)
        assertEquals("the one from before", 1, viewModel.state.value.stats.pieces)

        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput {
            for (step in 1..3) moveTo(1, secondThumb() + Offset(0f, height * 0.1f * step), delayMillis = 20)
            up(1)
        }
        composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)
        assertEquals("the one after it", 2, viewModel.state.value.stats.pieces)
    }

    private fun TouchInjectionScope.secondThumb(): Offset = center + Offset(width * 0.3f, 0f)

    /** Puts a finger down and pulls it into a slow drop. The finger stays down. */
    private fun startSlowDrop() {
        val pull = cellWidthPx() * DRAG_CELLS
        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput {
            down(center)
            moveTo(center + Offset(0f, pull), delayMillis = 16)
        }
    }

    private fun slowDropUntilThePieceLocks() {
        startSlowDrop()
        advanceFramesUntil { viewModel.state.value.stats.pieces == 1 }
    }

    private fun flickDown() {
        composeRule.onNodeWithTag(PLAYFIELD_TAG).performTouchInput {
            down(center)
            flickPoints()
            up()
        }
    }

    private fun TouchInjectionScope.flickPoints() {
        for (step in 1..3) moveTo(center + Offset(0f, height * 0.1f * step), delayMillis = 20)
    }

    /**
     * An O piece never rotates (ENGINE.md), and the first piece of a game is random. The rotation
     * tests therefore start new games until the active piece can rotate. Each restart uses a new seed.
     */
    private fun ensureRotatablePiece() {
        repeat(MAX_RESTARTS) {
            if (checkNotNull(viewModel.state.value.active).type != PieceType.O) return
            composeRule.runOnIdle { viewModel.restart() }
            composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)
        }
        throw AssertionError("no rotatable active piece after $MAX_RESTARTS restarts")
    }

    private fun advanceFramesUntil(condition: () -> Boolean) {
        repeat(MAX_FRAMES) {
            if (condition()) return
            composeRule.mainClock.advanceTimeBy(INPUT_SETTLE_MS)
        }
        assertTrue("condition not met within $MAX_FRAMES frames", condition())
    }

    /** A point of the gesture area that is outside the well, in the middle of the margin on one side. */
    private fun besideTheWell(rightSide: Boolean): Offset {
        val area: Rect = composeRule.onNodeWithTag(GESTURE_AREA_TAG).fetchSemanticsNode().boundsInRoot
        val well: Rect = composeRule.onNodeWithTag(PLAYFIELD_TAG).fetchSemanticsNode().boundsInRoot
        val x = if (rightSide) (well.right + area.right) / 2f else (area.left + well.left) / 2f
        check(x < well.left || x > well.right) { "no margin beside the well: $well in $area" }
        return Offset(x, well.center.y) - area.topLeft
    }

    private fun cellWidthPx(): Float =
        composeRule.onNodeWithTag(PLAYFIELD_TAG).fetchSemanticsNode().size.width / WELL_COLUMNS.toFloat()

    private companion object {
        /** Some rows of slow drop, and still short enough for the lift to be a flick. */
        const val SHORT_PULL_MS = 100L
        const val WELL_COLUMNS = 10
        const val DRAG_CELLS = 2f
        const val COLUMN_GAP_DP = 8f
        const val TAP_HOLD_MS = 50L

        /** At level 1 a piece falls a row in 1000 ms. */
        const val UNDER_ONE_ROW_MS = 800L

        /** A slow drop from the spawn to the empty floor takes 950 ms, and the lock 500 ms more. */
        const val TO_THE_FLOOR_MS = 1100L

        /** Longer than the time for which a hard drop is ignored after an automatic lock. */
        const val GUARD_MS = 300L
        const val INPUT_SETTLE_MS = 100L
        const val MAX_FRAMES = 120
        const val MAX_RESTARTS = 50
        const val SETTLE_FRAMES = 3
    }
}
