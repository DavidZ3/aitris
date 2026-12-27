package dev.stackfall.game

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.stackfall.PLAYFIELD_TAG
import dev.stackfall.awaitSystemBars
import dev.stackfall.engine.GameStatus
import dev.stackfall.engine.PieceType
import dev.stackfall.isPlayfieldShown
import dev.stackfall.nav.Routes
import dev.stackfall.nav.StackfallNavHost
import dev.stackfall.startGameFromMenu
import dev.stackfall.ui.theme.StackfallTheme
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
     * A plain activity hosting [StackfallNavHost] with a controller the test owns. The game's view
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
            StackfallTheme {
                val controller = rememberNavController()
                navController = controller
                StackfallNavHost(navController = controller)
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
        const val WELL_COLUMNS = 10
        const val DRAG_CELLS = 2f
        const val COLUMN_GAP_DP = 8f
        const val TAP_HOLD_MS = 50L
        const val INPUT_SETTLE_MS = 100L
        const val MAX_FRAMES = 120
        const val MAX_RESTARTS = 50
        const val SETTLE_FRAMES = 3
    }
}
