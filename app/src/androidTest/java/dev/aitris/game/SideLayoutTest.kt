package dev.aitris.game

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.aitris.data.GameSettings
import dev.aitris.data.NextPieces
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Where the parts of the game screen stand with the pieces beside the board, and how large they are.
 * Nothing here depends on what surrounds them or on how the numbers under the column are drawn.
 */
@RunWith(AndroidJUnit4::class)
class SideLayoutTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var viewModel by mutableStateOf(newViewModel(GameMode.MARATHON))
    private var place by mutableStateOf(NextPieces.RIGHT)
    private var size by mutableStateOf(OWNER)
    private var fontScale by mutableStateOf(1f)

    private fun show() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(DENSITY, fontScale)) {
                Box(
                    Modifier
                        .requiredSize(size.width, size.height)
                        .consumeWindowInsets(WindowInsets.safeDrawing)
                        .testTag("screen"),
                ) {
                    GameScreen(onQuit = {}, viewModel = viewModel, settings = GameSettings(nextPieces = place))
                }
            }
        }
        advance()
    }

    private fun advance() {
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeRule.waitForIdle()
    }

    /** The node [tag] in dp from the top left corner of the screen. */
    private fun bounds(tag: String): Rect {
        val origin = composeRule.onNodeWithTag("screen").fetchSemanticsNode().positionInRoot
        val node = composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
        val at = node.positionInRoot - origin
        return Rect(Offset(at.x, at.y) / DENSITY, Size(node.size.width / DENSITY, node.size.height / DENSITY))
    }

    private fun allBounds() = PARTS.associateWith(::bounds)

    @Test
    fun theDefaultIsTheColumnOnTheRightOfTheBoard() {
        assertEquals(NextPieces.RIGHT, GameSettings().nextPieces)
        show()

        val board = bounds(PLAYFIELD)
        for (tag in COLUMN) assertTrue("$tag is not right of the board", bounds(tag).left >= board.right)
        assertTrue(bounds(PAUSE).left >= board.right)
    }

    @Test
    fun onTheOwnersPhoneTheBoardAndColumnHaveTheDesignsSizes() {
        show()

        assertEquals(282f, bounds(PLAYFIELD).width, TOLERANCE)
        assertEquals(564f, bounds(PLAYFIELD).height, TOLERANCE)
        for (tag in COLUMN) assertEquals(tag, 79f, bounds(tag).width, TOLERANCE)
        assertEquals(376f, bounds(HOLD).right, TOLERANCE)
        // Header, then board and column level with each other.
        assertEquals(bounds(TOP).bottom + 9f, bounds(PLAYFIELD).top, TOLERANCE)
        assertEquals(bounds(TOP).bottom + 8f, bounds(HOLD).top, TOLERANCE)
        assertEquals(bounds(PLAYFIELD).bottom, bounds(SIDE_NUMBERS_TAG).bottom, 2f)
    }

    @Test
    fun holdIsOverNextAndTheNumbersAreUnderBoth() {
        show()

        assertTrue(bounds(HOLD).bottom < bounds(NEXT_COLUMN_TAG).top)
        assertTrue(bounds(NEXT_COLUMN_TAG).bottom < bounds(SIDE_NUMBERS_TAG).top)
    }

    @Test
    fun leftIsRightMirrored() {
        show()
        val right = allBounds()
        place = NextPieces.LEFT
        advance()
        val left = allBounds()

        for (tag in COLUMN + PLAYFIELD + PAUSE) {
            val a = right.getValue(tag)
            val b = left.getValue(tag)
            assertEquals(tag, OWNER.width.value - a.right, b.left, TOLERANCE)
            assertEquals(tag, a.top, b.top, TOLERANCE)
            assertEquals(tag, a.width, b.width, TOLERANCE)
        }
        val board = left.getValue(PLAYFIELD)
        for (tag in COLUMN) assertTrue("$tag is not left of the board", left.getValue(tag).right <= board.left)
    }

    @Test
    fun everythingFitsEveryScreenInEveryModeAndPlace() {
        show()
        for (screen in listOf(DpSize(320.dp, 640.dp), DpSize(320.dp, 800.dp), DpSize(360.dp, 740.dp), OWNER, DpSize(412.dp, 892.dp))) {
            for (side in listOf(NextPieces.LEFT, NextPieces.RIGHT)) {
                for (mode in GameMode.entries) {
                    size = screen
                    place = side
                    viewModel = newViewModel(mode)
                    advance()
                    val name = "$screen $side $mode"
                    val all = allBounds()
                    for ((tag, it) in all) {
                        assertTrue("$name: $tag $it", it.left >= 0f && it.right <= screen.width.value + TOLERANCE)
                        assertTrue("$name: $tag $it", it.top >= 0f && it.bottom <= screen.height.value + TOLERANCE)
                    }
                    val apart = COLUMN + PLAYFIELD + TOP
                    for (a in apart) {
                        for (b in apart) {
                            if (a != b) assertTrue("$name: $a over $b", !all.getValue(a).overlaps(all.getValue(b)))
                        }
                    }
                    val board = all.getValue(PLAYFIELD)
                    assertEquals(name, 2 * board.width, board.height, TOLERANCE * 2)
                    // 282 of 384 dp, unless the height sets the size.
                    val share = minOf(screen.width.value / 384f, screen.height.value / 666f)
                    assertEquals(name, 282f * share, board.width, TOLERANCE * 2)
                    val pause = all.getValue(PAUSE)
                    assertTrue("$name: pause $pause", pause.width >= 48f && pause.height >= 48f)
                }
            }
        }
    }

    @Test
    fun largeFontsMoveNothing() {
        show()
        val normal = allBounds()
        fontScale = 2f
        advance()

        assertEquals(normal, allBounds())
    }

    @Test
    fun theHeaderNamesTheScoreOrTheTimeAndTheNumbersTheRest() {
        show()
        for (label in listOf("HOLD", "NEXT", "SCORE", "LEVEL", "LINES")) {
            composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode()
        }

        viewModel = newViewModel(GameMode.SPRINT)
        advance()

        val top = bounds(TOP)
        assertTrue(top.contains(bounds(HUD_TIME_TAG).center))
        for (label in listOf("TIME", "SCORE", "LEFT")) {
            composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode()
        }
    }

    @Test
    fun theCountdownLiesOverTheSmallerBoard() {
        show()
        composeRule.onNodeWithTag(PAUSE).performClick()
        advance()
        composeRule.onNodeWithText("Resume").performClick()
        advance()

        val number = composeRule.onNodeWithText("3").fetchSemanticsNode().boundsInRoot.center
        val board = composeRule.onNodeWithTag(PLAYFIELD).fetchSemanticsNode().boundsInRoot
        assertEquals(board.center.x, number.x, DENSITY)
        assertEquals(board.center.y, number.y, DENSITY)
    }

    /** The column belongs to the gesture area: a swipe up on it holds, as one on the board does. */
    @Test
    fun aSwipeUpOnTheColumnHolds() {
        show()
        val column = bounds(NEXT_COLUMN_TAG)
        val area = bounds(GESTURE_AREA_TAG)
        assertTrue(area.contains(column.center))

        composeRule.onNodeWithTag(GESTURE_AREA_TAG).performTouchInput {
            val x = (column.center.x - area.left) * DENSITY
            val y = (column.center.y - area.top) * DENSITY
            down(Offset(x, y))
            repeat(8) { moveBy(Offset(0f, -40f), delayMillis = 16) }
            up()
        }
        advance()

        assertEquals(GameStatus.PLAYING, viewModel.state.value.status)
        assertTrue("nothing is held", viewModel.state.value.hold != null)
    }

    private fun newViewModel(mode: GameMode) = GameViewModel(configFactory = { GameConfig(seed = 7L, mode = mode) })

    private companion object {
        const val DENSITY = 2.5f
        const val SETTLE_MS = 500L
        const val TOLERANCE = 0.8f
        val OWNER = DpSize(384.dp, 774.dp)
        const val TOP = "topBar"
        const val PAUSE = "pauseButton"
        const val HOLD = "holdPreview"
        const val PLAYFIELD = "playfield"
        val COLUMN = listOf(HOLD, NEXT_COLUMN_TAG, SIDE_NUMBERS_TAG)
        val PARTS = COLUMN + listOf(TOP, PAUSE, PLAYFIELD)
    }
}
